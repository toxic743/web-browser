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
import ua.kpi.browser.resource.ImageCreator;
import ua.kpi.browser.resource.ImageResource;
import ua.kpi.browser.resource.Resource;
import ua.kpi.browser.resource.ResourceCreator;
import ua.kpi.browser.resource.ResourceReference;
import ua.kpi.browser.resource.ResourceType;
import ua.kpi.browser.resource.ScriptCreator;
import ua.kpi.browser.resource.ScriptResource;
import ua.kpi.browser.resource.StylesheetCreator;
import ua.kpi.browser.resource.StylesheetResource;
import ua.kpi.browser.storage.InMemoryStorage;
import ua.kpi.browser.storage.Storage;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** Перевірка патерну Factory Method: творці ресурсів сторінки та їхні продукти. */
public class Lab6Test {

    /** Підставний сервер: адреса → готова відповідь; запам'ятовує всі запити. */
    private static final class FakeServer implements ResourceLoader {
        final Map<String, HttpResponseData> answers = new HashMap<>();
        final List<String> requested = new CopyOnWriteArrayList<>();

        FakeServer answer(String url, int status, String contentType, byte[] body) {
            answers.put(url, new HttpResponseData(url, status, Map.of("content-type", contentType), body,
                    Source.NETWORK));
            return this;
        }

        FakeServer redirect(String url, int status, String location) {
            answers.put(url, new HttpResponseData(url, status, Map.of("location", location), new byte[0],
                    Source.NETWORK));
            return this;
        }

        @Override
        public HttpResponseData load(String url) throws IOException {
            requested.add(url);
            HttpResponseData answer = answers.get(url);
            if (answer == null) {
                throw new IOException("немає з'єднання з " + url);
            }
            return answer;
        }
    }

    private static ResourceReference ref(ResourceType type, String url) {
        return new ResourceReference(type, url, null, url);
    }

    private static byte[] png(int width, int height) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "png", out);
        return out.toByteArray();
    }

    private static byte[] text(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    public void everyResourceTypeHasItsOwnCreatorAndProduct() throws IOException {
        BrowserEngine engine = new BrowserEngine(new FakeServer(), new InMemoryStorage());
        assertTrue(engine.creatorFor(ResourceType.STYLESHEET) instanceof StylesheetCreator);
        assertTrue(engine.creatorFor(ResourceType.SCRIPT) instanceof ScriptCreator);
        assertTrue(engine.creatorFor(ResourceType.IMAGE) instanceof ImageCreator);

        FakeServer server = new FakeServer()
                .answer("http://s.test/a.css", 200, "text/css", text("body{}"))
                .answer("http://s.test/a.js", 200, "application/javascript", text("var a;"))
                .answer("http://s.test/a.png", 200, "image/png", png(4, 3));
        Map<ResourceType, Class<? extends Resource>> expected = Map.of(
                ResourceType.STYLESHEET, StylesheetResource.class,
                ResourceType.SCRIPT, ScriptResource.class,
                ResourceType.IMAGE, ImageResource.class);
        Map<ResourceType, String> urls = Map.of(
                ResourceType.STYLESHEET, "http://s.test/a.css",
                ResourceType.SCRIPT, "http://s.test/a.js",
                ResourceType.IMAGE, "http://s.test/a.png");

        for (ResourceType type : ResourceType.values()) {
            Resource resource = engine.creatorFor(type).load(ref(type, urls.get(type)), server);
            assertSame(type.name(), expected.get(type), resource.getClass());
            assertEquals(type, resource.getType());
            assertTrue(resource.isOk());
        }
    }

    @Test
    public void imageResourceDecodesPngAndGivesDimensions() throws IOException {
        FakeServer server = new FakeServer().answer("http://s.test/logo.png", 200, "image/png", png(240, 90));
        Resource resource = new ImageCreator().load(ref(ResourceType.IMAGE, "http://s.test/logo.png"), server);

        ImageResource image = (ImageResource) resource;
        assertNotNull(image.getImage());
        assertEquals(240, image.getImage().getWidth());
        assertEquals(90, image.getImage().getHeight());
        assertEquals("240×90", image.dimensions());
    }

    @Test
    public void unsupportedImageFormatDoesNotBreakLoading() {
        byte[] svg = text("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"10\" height=\"10\"/>");
        FakeServer server = new FakeServer().answer("http://s.test/icon.svg", 200, "image/svg+xml", svg);
        ImageResource image = (ImageResource) new ImageCreator()
                .load(ref(ResourceType.IMAGE, "http://s.test/icon.svg"), server);

        assertTrue(image.isOk());                    // байти отримано
        assertEquals(svg.length, image.getSize());
        assertNull(image.getImage());                // але декодувати нічим
        assertEquals("—", image.dimensions());
    }

    @Test
    public void resourceWith404IsNotOk() {
        FakeServer server = new FakeServer().answer("http://s.test/missing.css", 404, "text/html", text("нема"));
        Resource resource = new StylesheetCreator().load(ref(ResourceType.STYLESHEET, "http://s.test/missing.css"),
                server);
        assertFalse(resource.isOk());
        assertEquals(404, resource.getStatusCode());
        assertEquals("", resource.getError());
    }

    @Test
    public void networkErrorIsReportedThroughFail() {
        Resource resource = new ScriptCreator().load(ref(ResourceType.SCRIPT, "http://down.test/app.js"),
                new FakeServer());
        assertFalse(resource.isOk());
        assertEquals(0, resource.getStatusCode());
        assertEquals("немає з'єднання з http://down.test/app.js", resource.getError());
        assertTrue(resource instanceof ScriptResource);  // об'єкт створено ще до запиту
    }

    @Test
    public void resourceWith301IsLoadedFromNewAddressStepByStep() throws IOException {
        FakeServer server = new FakeServer()
                .redirect("http://site.test/old.png", 301, "img/new.png")
                .answer("http://site.test/img/new.png", 200, "image/png", png(2, 2));
        Resource image = new ImageCreator().load(ref(ResourceType.IMAGE, "http://site.test/old.png"), server);

        assertEquals("http://site.test/old.png", image.getUrl());   // у таблиці — адреса з документа
        assertEquals(200, image.getStatusCode());
        assertEquals("2×2", ((ImageResource) image).dimensions());
        assertEquals(List.of("http://site.test/old.png", "http://site.test/img/new.png"), server.requested);
    }

    @Test
    public void endlessResourceRedirectStopsAfterLimit() {
        FakeServer server = new FakeServer().redirect("http://s.test/loop.css", 302, "/loop.css");
        Resource resource = new StylesheetCreator().load(ref(ResourceType.STYLESHEET, "http://s.test/loop.css"),
                server);
        assertEquals(302, resource.getStatusCode());
        assertFalse(resource.isOk());
        assertEquals(6, server.requested.size());    // перший запит + MAX_REDIRECTS = 5
    }

    // ---- новий вид продукту без змін ResourceCreator ----

    /** Новий конкретний продукт: таблиця стилів, яка після завантаження рахує правила CSS. */
    static final class CountedStylesheet extends Resource {
        int rules = -1;

        CountedStylesheet(ResourceReference reference) {
            super(reference);
        }

        @Override
        public ResourceType getType() {
            return ResourceType.STYLESHEET;
        }

        @Override
        protected void onLoaded() {
            rules = (int) getText().chars().filter(c -> c == '{').count();
        }
    }

    /** Новий конкретний творець: перевизначає лише фабричний метод. */
    static final class CountedStylesheetCreator extends ResourceCreator {
        @Override
        protected Resource createResource(ResourceReference reference) {
            return new CountedStylesheet(reference);
        }
    }

    @Test
    public void newProductIsAddedByNewCreatorWithoutChangingResourceCreator() {
        FakeServer server = new FakeServer()
                .redirect("http://s.test/old.css", 301, "/site.css")
                .answer("http://s.test/site.css", 200, "text/css", text("body{} h1{} a{}"));
        Resource resource = new CountedStylesheetCreator().load(ref(ResourceType.STYLESHEET, "http://s.test/old.css"),
                server);

        assertTrue(resource instanceof CountedStylesheet);
        assertEquals(3, ((CountedStylesheet) resource).rules);   // перехоплювач onLoaded спрацював
        assertTrue(resource.isOk());                              // спільний алгоритм (і 301) — успадкований
    }

    // ---- разом із замісником із ЛР4 ----

    @Test
    public void repeatedResourceLoadComesFromCacheThroughProxy() throws IOException {
        FakeServer server = new FakeServer().answer("http://s.test/logo.png", 200, "image/png", png(8, 8));
        ResourceLoader proxy = new CachingResourceLoaderProxy(server, new InMemoryStorage());
        ImageCreator creator = new ImageCreator();

        ImageResource first = (ImageResource) creator.load(ref(ResourceType.IMAGE, "http://s.test/logo.png"), proxy);
        ImageResource second = (ImageResource) creator.load(ref(ResourceType.IMAGE, "http://s.test/logo.png"), proxy);

        assertEquals(Source.NETWORK, first.getSource());
        assertEquals(Source.CACHE, second.getSource());
        assertEquals("8×8", second.dimensions());                 // з кешу — та сама картинка
        assertEquals(1, server.requested.size());                 // у мережу — лише один раз
    }

    // ---- клієнт BrowserEngine на сторінці демо-сервера ----

    @Test
    public void demoPageResourcesAreCreatedByTheirCreators() throws IOException {
        DemoServer server = new DemoServer();
        server.start(0);
        String base = "http://localhost:" + server.getPort();
        Storage storage = new InMemoryStorage();
        BrowserEngine engine = new BrowserEngine(
                new CachingResourceLoaderProxy(new HttpResourceLoader(), storage), storage);
        try {
            PageResult page = engine.navigate(base + "/");
            Map<String, Resource> byUrl = new HashMap<>();
            for (Resource r : page.resources()) {
                byUrl.put(r.getUrl(), r);
            }
            // з ЛР8 відвідувач знаходить ще вбудовані <style> і <script> без src
            assertEquals(2, page.resources().stream().filter(Resource::isInline).count());

            assertTrue(byUrl.get(base + "/style.css") instanceof StylesheetResource);
            assertTrue(byUrl.get(base + "/app.js") instanceof ScriptResource);
            assertEquals("240×90", ((ImageResource) byUrl.get(base + "/logo.png")).dimensions());
            assertEquals("320×160", ((ImageResource) byUrl.get(base + "/photo.png")).dimensions());

            // 301: адреса в таблиці — з документа, а картинка — з нової адреси
            ImageResource moved = (ImageResource) byUrl.get(base + "/old-logo.png");
            assertEquals(200, moved.getStatusCode());
            assertEquals("200×80", moved.dimensions());

            ImageResource svg = (ImageResource) byUrl.get(base + "/icon.svg");
            assertTrue(svg.isOk());
            assertEquals("—", svg.dimensions());

            Resource missing = byUrl.get(base + "/no-such-image.png");
            assertTrue(missing instanceof ImageResource);
            assertFalse(missing.isOk());
            assertEquals(7, page.resources().stream().filter(r -> !r.isInline()).count());
        } finally {
            server.stop();
        }
    }
}
