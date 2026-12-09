package ua.kpi.browser;

import org.junit.Test;
import ua.kpi.browser.chain.FallbackHandler;
import ua.kpi.browser.chain.GatewayErrorHandler;
import ua.kpi.browser.chain.HandlingResult;
import ua.kpi.browser.chain.NavigationContext;
import ua.kpi.browser.chain.NotFoundHandler;
import ua.kpi.browser.chain.RedirectHandler;
import ua.kpi.browser.chain.ResponseHandler;
import ua.kpi.browser.chain.SuccessHandler;
import ua.kpi.browser.core.BrowserEngine;
import ua.kpi.browser.core.PageResource;
import ua.kpi.browser.core.PageResult;
import ua.kpi.browser.demo.DemoServer;
import ua.kpi.browser.net.CachingResourceLoaderProxy;
import ua.kpi.browser.net.HttpResourceLoader;
import ua.kpi.browser.net.HttpResponseData;
import ua.kpi.browser.net.ResourceLoader;
import ua.kpi.browser.net.Source;
import ua.kpi.browser.storage.InMemoryStorage;
import ua.kpi.browser.storage.Storage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Перевірка патерну Chain of Responsibility: ланцюжок обробників відповіді сервера. */
public class Lab5Test {

    private static final String PAGE = "http://site.test/a/b";

    /** Той самий порядок ланок, що й у конструкторі BrowserEngine. */
    private static ResponseHandler chain() {
        ResponseHandler first = new SuccessHandler();
        first.linkWith(new RedirectHandler())
                .linkWith(new NotFoundHandler())
                .linkWith(new GatewayErrorHandler())
                .linkWith(new FallbackHandler());
        return first;
    }

    private static HttpResponseData response(int status, Map<String, String> headers, String body) {
        return new HttpResponseData(PAGE, status, headers, body.getBytes(StandardCharsets.UTF_8), Source.NETWORK);
    }

    private static HandlingResult handle(int status, Map<String, String> headers) {
        return chain().handle(response(status, headers, ""), new NavigationContext(PAGE));
    }

    // ------------------------------------------------------------ кожен код — своєму обробнику

    @Test
    public void eachStatusCodeReachesItsHandler() {
        HandlingResult ok = chain().handle(response(200, Map.of("content-type", "text/html"), "<p>hi</p>"),
                new NavigationContext(PAGE));
        assertEquals("SuccessHandler", ok.getHandlerName());
        assertFalse(ok.isRedirect());
        assertEquals("<p>hi</p>", ok.getHtml());

        for (int code : new int[]{301, 302, 303, 307, 308}) {
            HandlingResult moved = handle(code, Map.of("location", "http://site.test/new"));
            assertEquals("RedirectHandler", moved.getHandlerName());
            assertTrue(moved.isRedirect());
            assertEquals("http://site.test/new", moved.getRedirectUrl());
        }

        HandlingResult missing = handle(404, Map.of());
        assertEquals("NotFoundHandler", missing.getHandlerName());
        assertTrue(missing.getHtml().contains("404"));

        HandlingResult gateway = handle(502, Map.of());
        assertEquals("GatewayErrorHandler", gateway.getHandlerName());
        assertTrue(gateway.getHtml().contains("502"));

        HandlingResult busy = handle(503, Map.of("retry-after", "120"));
        assertEquals("GatewayErrorHandler", busy.getHandlerName());
        assertTrue(busy.getHtml().contains("503"));
        assertTrue(busy.getHtml().contains("120 с"));

        HandlingResult forbidden = handle(403, Map.of());
        assertEquals("FallbackHandler", forbidden.getHandlerName());
        assertTrue(forbidden.getHtml().contains("403 Forbidden"));

        assertEquals("FallbackHandler", handle(500, Map.of()).getHandlerName());
        assertEquals("FallbackHandler", handle(418, Map.of()).getHandlerName());
        // 3xx без заголовка Location перенаправленням не вважається
        assertEquals("FallbackHandler", handle(302, Map.of()).getHandlerName());
    }

    @Test
    public void relativeLocationIsResolvedAgainstRequestedAddress() {
        assertEquals("http://site.test/c", handle(301, Map.of("location", "../c")).getRedirectUrl());
        assertEquals("http://site.test/a/d", handle(302, Map.of("location", "d")).getRedirectUrl());
        assertEquals("http://site.test/root?x=1", handle(302, Map.of("location", "/root?x=1")).getRedirectUrl());
        assertEquals("https://other.test/", handle(301, Map.of("location", "https://other.test/")).getRedirectUrl());
    }

    @Test
    public void redirectHandlerCountsHopsAndStopsAtLimit() {
        NavigationContext context = new NavigationContext(PAGE);
        HttpResponseData loop = response(302, Map.of("location", PAGE), "");
        ResponseHandler chain = chain();
        for (int i = 0; i < NavigationContext.MAX_REDIRECTS; i++) {
            assertTrue(chain.handle(loop, context).isRedirect());
        }
        assertEquals(NavigationContext.MAX_REDIRECTS, context.getRedirectCount());

        HandlingResult stop = chain.handle(loop, context);
        assertFalse(stop.isRedirect());
        assertEquals("RedirectHandler", stop.getHandlerName());
        assertTrue(stop.getHtml().contains("Забагато перенаправлень"));
        assertEquals(NavigationContext.MAX_REDIRECTS, context.getRedirectCount());
    }

    // ------------------------------------------------------------ ядро разом із демо-сервером

    /** Обгортка над реальним завантажувачем: запам'ятовує, які адреси пішли в мережу. */
    private static final class RecordingLoader implements ResourceLoader {
        final List<String> requested = new CopyOnWriteArrayList<>();
        private final ResourceLoader real = new HttpResourceLoader();

        @Override
        public HttpResponseData load(String url) throws IOException {
            requested.add(url);
            return real.load(url);
        }

        long count(String url) {
            return requested.stream().filter(url::equals).count();
        }
    }

    @Test
    public void demoServerResponsesAreHandledByTheirHandlers() throws IOException {
        DemoServer server = new DemoServer();
        server.start(0);
        String base = "http://localhost:" + server.getPort();
        Storage storage = new InMemoryStorage();
        BrowserEngine engine = new BrowserEngine(new CachingResourceLoaderProxy(new HttpResourceLoader(), storage),
                storage);
        try {
            PageResult chained = engine.navigate(base + "/chain");                 // 302 → 301 → 200
            assertEquals("SuccessHandler", chained.handlerName());
            assertEquals(2, chained.redirects().size());
            assertEquals(base + "/about", chained.finalUrl());
            assertEquals(List.of(base + "/chain", base + "/old-page", base + "/about"), chained.path());
            assertEquals(200, chained.statusCode());

            PageResult moved = engine.navigate(base + "/old-page");                 // 301
            assertEquals(1, moved.redirects().size());
            assertEquals(base + "/about", moved.finalUrl());

            PageResult temp = engine.navigate(base + "/temp");                      // 302
            assertEquals(1, temp.redirects().size());
            assertEquals(base + "/", temp.finalUrl());

            PageResult loop = engine.navigate(base + "/loop");                      // зациклення
            assertEquals("RedirectHandler", loop.handlerName());
            assertEquals(NavigationContext.MAX_REDIRECTS, loop.redirects().size());
            assertEquals(302, loop.statusCode());
            assertTrue(loop.html().contains("Забагато перенаправлень"));

            assertHandled(engine, base + "/missing", 404, "NotFoundHandler");
            assertHandled(engine, base + "/bad-gateway", 502, "GatewayErrorHandler");
            assertHandled(engine, base + "/maintenance", 503, "GatewayErrorHandler");
            assertHandled(engine, base + "/forbidden", 403, "FallbackHandler");
            assertHandled(engine, base + "/about", 200, "SuccessHandler");
        } finally {
            server.stop();
        }
    }

    private static void assertHandled(BrowserEngine engine, String url, int status, String handler) {
        PageResult page = engine.navigate(url);
        assertEquals(url, status, page.statusCode());
        assertEquals(url, handler, page.handlerName());
        assertTrue(url, page.redirects().isEmpty());
        assertEquals(url, page.finalUrl());
    }

    // ------------------------------------------------------------ разом із замісником з ЛР4

    @Test
    public void proxyCachesFinalPageButNeverRedirects() throws IOException {
        DemoServer server = new DemoServer();
        server.start(0);
        String base = "http://localhost:" + server.getPort();
        Storage storage = new InMemoryStorage();
        RecordingLoader network = new RecordingLoader();
        BrowserEngine engine = new BrowserEngine(new CachingResourceLoaderProxy(network, storage), storage);
        try {
            PageResult first = engine.navigate(base + "/chain");
            assertEquals(Source.NETWORK, first.source());
            assertTrue(storage.getCache(base + "/about").isPresent());
            assertFalse(storage.getCache(base + "/chain").isPresent());            // 3xx у кеш не потрапляє
            assertFalse(storage.getCache(base + "/old-page").isPresent());

            PageResult second = engine.navigate(base + "/chain");
            assertEquals(Source.CACHE, second.source());                            // кінцева сторінка — з кешу
            assertEquals(2, second.redirects().size());                             // а перенаправлення — знову з мережі
            assertEquals(base + "/about", second.finalUrl());
            assertEquals(first.html(), second.html());
            assertEquals(2, network.count(base + "/chain"));
            assertEquals(2, network.count(base + "/old-page"));
            assertEquals(1, network.count(base + "/about"));

            PageResult reloaded = engine.navigate(base + "/chain", true);           // F5: кожен крок у мережу
            assertEquals(Source.NETWORK, reloaded.source());
            assertEquals(3, network.count(base + "/chain"));
            assertEquals(3, network.count(base + "/old-page"));
            assertEquals(2, network.count(base + "/about"));
        } finally {
            server.stop();
        }
    }

    // ------------------------------------------------------------ ресурси сторінки з відповіддю 3xx

    /** Підставний сервер: сторінка з картинкою, адреса якої перенаправляє на іншу. */
    private static final class SiteWithMovedImage implements ResourceLoader {
        final List<String> requested = new CopyOnWriteArrayList<>();

        @Override
        public HttpResponseData load(String url) throws IOException {
            requested.add(url);
            return switch (url) {
                case "http://site.test/" -> new HttpResponseData(url, 200, Map.of("content-type", "text/html"),
                        "<html><body><img src=\"/old.png\"></body></html>".getBytes(StandardCharsets.UTF_8),
                        Source.NETWORK);
                case "http://site.test/old.png" -> new HttpResponseData(url, 301, Map.of("location", "img/new.png"),
                        new byte[0], Source.NETWORK);
                case "http://site.test/img/new.png" -> new HttpResponseData(url, 200,
                        Map.of("content-type", "image/png"), new byte[]{1, 2, 3}, Source.NETWORK);
                default -> throw new IOException("немає такої адреси: " + url);
            };
        }
    }

    @Test
    public void pageResourceFollowsRedirectStepByStep() {
        SiteWithMovedImage site = new SiteWithMovedImage();
        Storage storage = new InMemoryStorage();
        BrowserEngine engine = new BrowserEngine(new CachingResourceLoaderProxy(site, storage), storage);

        PageResult page = engine.navigate("http://site.test/");
        assertEquals(1, page.resources().size());
        PageResource image = page.resources().get(0);
        assertEquals("http://site.test/old.png", image.url());
        assertEquals(200, image.statusCode());
        assertEquals(3, image.sizeBytes());
        assertEquals(List.of("http://site.test/", "http://site.test/old.png", "http://site.test/img/new.png"),
                site.requested);
    }
}
