package ua.kpi.browser;

import org.junit.Test;
import ua.kpi.browser.core.BrowserEngine;
import ua.kpi.browser.core.PageResult;
import ua.kpi.browser.demo.DemoServer;
import ua.kpi.browser.net.CachingResourceLoaderProxy;
import ua.kpi.browser.net.HttpResourceLoader;
import ua.kpi.browser.net.HttpResponseData;
import ua.kpi.browser.net.ResourceLoader;
import ua.kpi.browser.net.Source;
import ua.kpi.browser.resource.Resource;
import ua.kpi.browser.storage.InMemoryStorage;
import ua.kpi.browser.storage.Storage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Перевірка патерну Proxy: замісник із кешем перед реальним завантажувачем. */
public class Lab4Test {

    /** Підставний реальний суб'єкт: рахує звернення в «мережу» і вміє «вимикати» сервер. */
    private static class CountingLoader implements ResourceLoader {
        final AtomicInteger calls = new AtomicInteger();
        volatile boolean offline;

        @Override
        public HttpResponseData load(String url) throws IOException {
            calls.incrementAndGet();
            if (offline) {
                throw new IOException("offline");
            }
            return new HttpResponseData(url, 200, Map.of("content-type", "text/plain"),
                    "data".getBytes(StandardCharsets.UTF_8), Source.NETWORK);
        }
    }

    @Test
    public void proxyServesRepeatedRequestsFromCache() throws IOException {
        CountingLoader real = new CountingLoader();
        ResourceLoader proxy = new CachingResourceLoaderProxy(real, new InMemoryStorage());

        assertEquals(Source.NETWORK, proxy.load("http://site.test/x").source());   // перший запит — у мережу
        assertEquals(Source.CACHE, proxy.load("http://site.test/x").source());     // повторний — з кешу
        assertEquals(Source.CACHE, proxy.load("http://site.test/x#part").source());
        assertEquals(1, real.calls.get());

        proxy.invalidate("http://site.test/x");                                     // F5: в обхід кешу
        assertEquals(Source.NETWORK, proxy.load("http://site.test/x").source());
        assertEquals(2, real.calls.get());
    }

    @Test
    public void proxyFallsBackToStaleCacheWhenServerIsDown() throws IOException {
        CountingLoader real = new CountingLoader();
        ResourceLoader proxy = new CachingResourceLoaderProxy(real, new InMemoryStorage());

        proxy.load("http://site.test/x");
        real.offline = true;
        proxy.invalidate("http://site.test/x");
        HttpResponseData stale = proxy.load("http://site.test/x");                  // застаріла копія
        assertEquals(Source.CACHE, stale.source());
        assertEquals("http://site.test/x", stale.url());
        assertEquals("data", stale.text());
        try {
            proxy.load("http://site.test/nowhere");                                 // копії немає — помилка мережі
            throw new AssertionError("очікувалася помилка мережі");
        } catch (IOException expected) {
            assertEquals("offline", expected.getMessage());
        }
    }

    @Test
    public void engineUsesCacheForPageAndResourcesOfRealServer() throws IOException {
        DemoServer server = new DemoServer();
        server.start(0);
        String base = "http://localhost:" + server.getPort();
        Storage storage = new InMemoryStorage();
        BrowserEngine engine = new BrowserEngine(
                new CachingResourceLoaderProxy(new HttpResourceLoader(), storage), storage);
        try {
            PageResult first = engine.navigate(base + "/");
            assertEquals(Source.NETWORK, first.source());
            // вбудовані <style>/<script> (ЛР8) в мережу не ходять: їх джерело — сам браузер
            assertTrue(first.resources().stream().allMatch(r -> r.isInline() || r.getSource() == Source.NETWORK));

            PageResult second = engine.navigate(base + "/");
            assertEquals(Source.CACHE, second.source());
            assertEquals(first.html(), second.html());
            for (Resource r : second.resources().stream().filter(r -> !r.isInline()).toList()) {
                // успішні ресурси — з кешу; відповідь 404 у кеш не потрапляє
                assertEquals(r.getUrl(), r.getStatusCode() == 200 ? Source.CACHE : Source.NETWORK, r.getSource());
            }

            PageResult reloaded = engine.navigate(base + "/", true);                // F5
            assertEquals(Source.NETWORK, reloaded.source());

            server.stop();
            PageResult offline = engine.navigate(base + "/", true);                 // сервера немає, але є кеш
            assertEquals(Source.CACHE, offline.source());
            assertEquals(200, offline.statusCode());
            assertEquals(base + "/", offline.finalUrl());
        } finally {
            server.stop();
        }
    }

    @Test
    public void redirectedPageIsCachedUnderItsFinalAddress() throws IOException {
        DemoServer server = new DemoServer();
        server.start(0);
        String base = "http://localhost:" + server.getPort();
        Storage storage = new InMemoryStorage();
        BrowserEngine engine = new BrowserEngine(
                new CachingResourceLoaderProxy(new HttpResourceLoader(), storage), storage);
        try {
            PageResult viaRedirect = engine.navigate(base + "/old-page");            // 301 → /about
            assertEquals(Source.NETWORK, viaRedirect.source());
            assertEquals(base + "/about", viaRedirect.finalUrl());

            assertTrue(storage.getCache(base + "/about").isPresent());
            assertFalse(storage.getCache(base + "/old-page").isPresent());

            PageResult direct = engine.navigate(base + "/about");
            assertEquals(Source.CACHE, direct.source());
            assertEquals(base + "/about", direct.finalUrl());                       // та сама адреса, що й з мережі

            PageResult again = engine.navigate(base + "/old-page");
            assertEquals(base + "/about", again.finalUrl());                        // ніколи не показує /old-page
        } finally {
            server.stop();
        }
    }
}
