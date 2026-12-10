package ua.kpi.browser;

import org.junit.Test;
import ua.kpi.browser.chain.HandlingResult;
import ua.kpi.browser.chain.NavigationContext;
import ua.kpi.browser.core.BrowserEngine;
import ua.kpi.browser.core.PageResult;
import ua.kpi.browser.demo.DemoServer;
import ua.kpi.browser.net.CachingResourceLoaderProxy;
import ua.kpi.browser.net.HttpResourceLoader;
import ua.kpi.browser.net.HttpResponseData;
import ua.kpi.browser.net.ResourceLoader;
import ua.kpi.browser.net.Source;
import ua.kpi.browser.pages.BadGatewayPage;
import ua.kpi.browser.pages.ErrorPageTemplate;
import ua.kpi.browser.pages.GenericHttpErrorPage;
import ua.kpi.browser.pages.NetworkErrorPage;
import ua.kpi.browser.pages.NotFoundPage;
import ua.kpi.browser.pages.ServiceUnavailablePage;
import ua.kpi.browser.pages.TooManyRedirectsPage;
import ua.kpi.browser.storage.InMemoryStorage;
import ua.kpi.browser.storage.Storage;

import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.ServerSocket;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Перевірка патерну Template Method: сторінки помилок, побудовані шаблонним методом render. */
public class Lab7Test {

    private static final String URL = "http://site.test/a";

    /** Усі конкретні сторінки разом з очікуваним заголовком вкладки (крок title). */
    private static final Map<ErrorPageTemplate, String> PAGES = Map.of(
            new NotFoundPage(), "404 — сторінку не знайдено",
            new BadGatewayPage(), "502 — помилка шлюзу",
            new ServiceUnavailablePage("120"), "503 — сервіс недоступний",
            new GenericHttpErrorPage(403), "403 — помилка",
            new TooManyRedirectsPage(NavigationContext.MAX_REDIRECTS), "Забагато перенаправлень",
            new NetworkErrorPage("Connection refused"), "Сайт недоступний");

    /** Позиції частин документа мають іти в порядку, який задає шаблонний метод. */
    private static void assertOrder(String html, String... parts) {
        int previous = -1;
        for (String part : parts) {
            int at = html.indexOf(part, previous + 1);
            assertTrue("немає «" + part + "» після попередньої частини:\n" + html, at > previous);
            previous = at;
        }
    }

    // ------------------------------------------------------------ однаковий каркас, різні кроки

    @Test
    public void everyPageHasTheSameSkeletonInTheSameOrder() {
        for (Map.Entry<ErrorPageTemplate, String> entry : PAGES.entrySet()) {
            String html = entry.getKey().render(URL);
            // title → h1 → опис → поради → деталі (hook) → адреса
            assertOrder(html, "<title>" + entry.getValue() + "</title>", "<h1>", "<p>",
                    "<h3>Що можна зробити</h3>", "<li>", "<hr>", "<p><i>Адреса: " + URL + "</i></p>", "</html>");
        }
    }

    @Test
    public void eachConcretePageSuppliesItsOwnSteps() {
        String notFound = new NotFoundPage().render(URL);
        assertTrue(notFound.contains("<h1>404. Сторінку не знайдено</h1>"));
        assertTrue(notFound.contains("Код відповіді HTTP: 404 Not Found"));

        String badGateway = new BadGatewayPage().render(URL);
        assertTrue(badGateway.contains("<h1>502. Помилка шлюзу</h1>"));

        String busy = new ServiceUnavailablePage("120").render(URL);
        assertTrue(busy.contains("<h1>503. Сервіс тимчасово недоступний</h1>"));
        assertTrue(busy.contains("<li>Сервер просить повторити запит через 120 с.</li>"));
        assertTrue(busy.contains("Retry-After: 120"));
        String busyNoHeader = new ServiceUnavailablePage(null).render(URL);
        assertTrue(busyNoHeader.contains("<li>Оновіть сторінку трохи згодом.</li>"));
        assertFalse(busyNoHeader.contains("Retry-After"));

        String forbidden = new GenericHttpErrorPage(403).render(URL);
        assertTrue(forbidden.contains("<h1>403 Forbidden</h1>"));
        assertTrue(forbidden.contains("відмовив у доступі"));
        assertTrue(new GenericHttpErrorPage(500).render(URL).contains("<h1>500 Internal Server Error</h1>"));

        String loop = new TooManyRedirectsPage(10).render(URL);
        assertTrue(loop.contains("Перехід зупинено після 10 перенаправлень поспіль."));

        String offline = new NetworkErrorPage("Connection refused").render(URL);
        assertTrue(offline.contains("<h1>Не вдалося відкрити сторінку</h1>"));
        assertTrue(offline.contains("Причина: Connection refused"));
    }

    // ------------------------------------------------------------ перехоплювач details()

    /** Мінімальна сторінка: лише обов'язкові кроки, перехоплювач не перевизначено. */
    private static class PlainPage extends ErrorPageTemplate {
        @Override
        protected String title() {
            return "Проста";
        }

        @Override
        protected String heading() {
            return "Проста сторінка";
        }

        @Override
        protected String description(String url) {
            return "Опис для " + url;
        }

        @Override
        protected List<String> hints() {
            return List.of();
        }
    }

    @Test
    public void hookIsEmptyByDefaultAndAddsBlockWhenOverridden() {
        String plain = new PlainPage().render(URL);
        assertFalse("без перевизначення блоку деталей немає", plain.contains("<hr>"));
        assertFalse("порожній список порад не виводиться", plain.contains("Що можна зробити"));
        assertOrder(plain, "<title>Проста</title>", "<h1>Проста сторінка</h1>", "<p>Опис для " + URL + "</p>",
                "<p><i>Адреса: " + URL + "</i></p>");

        String detailed = new PlainPage() {
            @Override
            protected String details() {
                return "технічні подробиці";
            }
        }.render(URL);
        assertTrue(detailed.contains("<hr>\n<p><i>технічні подробиці</i></p>"));

        // NetworkErrorPage перевизначає hook умовно: без причини блоку немає
        assertFalse(new NetworkErrorPage(null).render(URL).contains("<hr>"));
        assertTrue(new NetworkErrorPage("timeout").render(URL).contains("<hr>"));
    }

    // ------------------------------------------------------------ екранування

    @Test
    public void addressAndTextsAreEscaped() {
        String evil = "http://site.test/<script>alert(\"x\")</script>&a=1";
        String html = new NotFoundPage().render(evil);
        assertFalse(html.contains("<script>"));
        assertTrue(html.contains("Адреса: http://site.test/&lt;script&gt;alert(&quot;x&quot;)&lt;/script&gt;&amp;a=1"));

        String reason = new NetworkErrorPage("<b>refused</b> & closed").render(URL);
        assertTrue(reason.contains("Причина: &lt;b&gt;refused&lt;/b&gt; &amp; closed"));
        assertFalse(reason.contains("<b>refused</b>"));

        String unsafeHeader = new ServiceUnavailablePage("<i>soon</i>").render(URL);
        assertTrue(unsafeHeader.contains("Retry-After: &lt;i&gt;soon&lt;/i&gt;"));
    }

    // ------------------------------------------------------------ скелет алгоритму не перевизначається

    @Test
    public void renderIsFinalAndStepsAreAbstractOrHooks() throws NoSuchMethodException {
        Method render = ErrorPageTemplate.class.getMethod("render", String.class);
        assertTrue("render — шаблонний метод, підклас не може його змінити", Modifier.isFinal(render.getModifiers()));
        assertTrue(Modifier.isPublic(render.getModifiers()));
        assertTrue(Modifier.isAbstract(ErrorPageTemplate.class.getModifiers()));

        for (String step : List.of("title", "heading", "hints")) {
            Method m = ErrorPageTemplate.class.getDeclaredMethod(step);
            assertTrue(step, Modifier.isAbstract(m.getModifiers()));
            assertTrue(step, Modifier.isProtected(m.getModifiers()));
        }
        assertTrue(Modifier.isAbstract(
                ErrorPageTemplate.class.getDeclaredMethod("description", String.class).getModifiers()));

        Method hook = ErrorPageTemplate.class.getDeclaredMethod("details");
        assertFalse("details — перехоплювач із реалізацією за замовчуванням", Modifier.isAbstract(hook.getModifiers()));
        assertTrue(Modifier.isProtected(hook.getModifiers()));

        for (ErrorPageTemplate page : PAGES.keySet()) {
            assertEquals(ErrorPageTemplate.class, page.getClass().getSuperclass());
        }
    }

    // ------------------------------------------------------------ нова сторінка без змін базового класу

    /** Сторінка, якої немає в програмі: досить підкласу, ErrorPageTemplate не змінюється. */
    private static final class OfflineModePage extends ErrorPageTemplate {
        @Override
        protected String title() {
            return "Автономний режим";
        }

        @Override
        protected String heading() {
            return "Браузер працює без мережі";
        }

        @Override
        protected String description(String url) {
            return "Сторінка " + url + " недоступна в автономному режимі.";
        }

        @Override
        protected List<String> hints() {
            return List.of("Вимкніть автономний режим.");
        }

        @Override
        protected String details() {
            return "Режим: offline";
        }
    }

    @Test
    public void newPageIsAddedBySubclassOnly() {
        String html = new OfflineModePage().render(URL);
        assertOrder(html, "<title>Автономний режим</title>", "<h1>Браузер працює без мережі</h1>",
                "<p>Сторінка " + URL + " недоступна в автономному режимі.</p>",
                "<li>Вимкніть автономний режим.</li>", "<hr>\n<p><i>Режим: offline</i></p>",
                "<p><i>Адреса: " + URL + "</i></p>");

        HandlingResult result = HandlingResult.page(new OfflineModePage(), URL, "TestHandler");
        assertEquals("OfflineModePage", result.getPageName());
        assertEquals(html, result.getHtml());
        assertFalse(result.isRedirect());
    }

    // ------------------------------------------------------------ разом із ланцюжком з ЛР5

    @Test
    public void chainHandlersBuildPagesOfTheRightClass() throws IOException {
        DemoServer server = new DemoServer();
        server.start(0);
        String base = "http://localhost:" + server.getPort();
        Storage storage = new InMemoryStorage();
        BrowserEngine engine = new BrowserEngine(new CachingResourceLoaderProxy(new HttpResourceLoader(), storage),
                storage);
        try {
            assertPage(engine.navigate(base + "/missing"), 404, "NotFoundHandler", "NotFoundPage");
            assertPage(engine.navigate(base + "/bad-gateway"), 502, "GatewayErrorHandler", "BadGatewayPage");
            PageResult busy = engine.navigate(base + "/maintenance");
            assertPage(busy, 503, "GatewayErrorHandler", "ServiceUnavailablePage");
            assertTrue(busy.html().contains("через 120 с."));
            assertEquals("503 — сервіс недоступний", busy.title());
            assertPage(engine.navigate(base + "/forbidden"), 403, "FallbackHandler", "GenericHttpErrorPage");
            PageResult loop = engine.navigate(base + "/loop");
            assertPage(loop, 302, "RedirectHandler", "TooManyRedirectsPage");
            assertTrue(loop.html().contains("після " + NavigationContext.MAX_REDIRECTS + " перенаправлень"));

            PageResult ok = engine.navigate(base + "/about");                       // сторінка сайту
            assertEquals("SuccessHandler", ok.handlerName());
            assertEquals("", ok.pageName());
            assertEquals("", engine.navigate(BrowserEngine.HOME_URL).pageName());  // стартова — не шаблон
        } finally {
            server.stop();
        }
    }

    private static void assertPage(PageResult page, int status, String handler, String pageClass) {
        assertEquals(page.finalUrl(), status, page.statusCode());
        assertEquals(page.finalUrl(), handler, page.handlerName());
        assertEquals(page.finalUrl(), pageClass, page.pageName());
        assertTrue(page.html().contains("<p><i>Адреса: " + page.finalUrl() + "</i></p>"));
    }

    @Test
    public void connectionErrorIsBuiltByNetworkErrorPage() throws IOException {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();       // порт вільний: після закриття ніхто не слухає
        }
        Storage storage = new InMemoryStorage();
        BrowserEngine engine = new BrowserEngine(new CachingResourceLoaderProxy(new HttpResourceLoader(), storage),
                storage);
        PageResult page = engine.navigate("http://localhost:" + closedPort + "/");
        assertEquals(0, page.statusCode());
        assertEquals(Source.INTERNAL, page.source());
        assertEquals("", page.handlerName());          // ланцюжок не викликався
        assertEquals("NetworkErrorPage", page.pageName());
        assertEquals("Сайт недоступний", page.title());
        assertTrue(page.html().contains("<h1>Не вдалося відкрити сторінку</h1>"));
        assertTrue(page.html().contains("Причина: "));
    }

    // ------------------------------------------------------------ разом із замісником з ЛР4

    /** Обгортка над реальним завантажувачем: рахує запити, що пішли в мережу. */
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
    public void errorPagesAreNotCached() throws IOException {
        DemoServer server = new DemoServer();
        server.start(0);
        String base = "http://localhost:" + server.getPort();
        Storage storage = new InMemoryStorage();
        RecordingLoader network = new RecordingLoader();
        BrowserEngine engine = new BrowserEngine(new CachingResourceLoaderProxy(network, storage), storage);
        try {
            for (String path : List.of("/missing", "/bad-gateway", "/maintenance", "/forbidden")) {
                String url = base + path;
                PageResult first = engine.navigate(url);
                PageResult second = engine.navigate(url);
                assertFalse(path, storage.getCache(url).isPresent());
                assertEquals(path, Source.NETWORK, second.source());   // повторний запит знову йде в мережу
                assertEquals(path, 2, network.count(url));
                assertEquals(path, first.pageName(), second.pageName());
            }
        } finally {
            server.stop();
        }
    }
}
