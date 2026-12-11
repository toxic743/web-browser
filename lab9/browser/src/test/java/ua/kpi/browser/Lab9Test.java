package ua.kpi.browser;

import org.junit.After;
import org.junit.Test;
import ua.kpi.browser.core.BrowserEngine;
import ua.kpi.browser.core.PageResult;
import ua.kpi.browser.demo.DemoServer;
import ua.kpi.browser.net.CachingResourceLoaderProxy;
import ua.kpi.browser.net.HttpResourceLoader;
import ua.kpi.browser.net.HttpResponseData;
import ua.kpi.browser.net.PeerLookup;
import ua.kpi.browser.net.ResourceLoader;
import ua.kpi.browser.net.Source;
import ua.kpi.browser.p2p.PeerNode;
import ua.kpi.browser.resource.ImageResource;
import ua.kpi.browser.resource.Resource;
import ua.kpi.browser.resource.ResourceType;
import ua.kpi.browser.resource.ScriptResource;
import ua.kpi.browser.resource.StylesheetResource;
import ua.kpi.browser.storage.CacheEntry;
import ua.kpi.browser.storage.InMemoryStorage;
import ua.kpi.browser.storage.PeerAddress;
import ua.kpi.browser.storage.Storage;

import java.io.IOException;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Перевірка однорангової (P2P) взаємодії браузерів і її роботи разом із патернами ЛР4–ЛР8. */
public class Lab9Test {

    private static final String PAGE = "http://site.test/page";
    private static final byte[] PAGE_BODY = "<p>копія</p>".getBytes(StandardCharsets.UTF_8);

    /** Усі вузли й сервери тесту закриваються після нього, навіть якщо перевірка не вдалася. */
    private final List<AutoCloseable> opened = new ArrayList<>();

    private PeerNode node(Storage storage) throws IOException {
        PeerNode node = new PeerNode(storage);
        opened.add(node);
        node.start(0);                                   // лише випадковий вільний порт
        return node;
    }

    private DemoServer demoServer() throws IOException {
        DemoServer server = new DemoServer();
        server.start(0);
        opened.add(server::stop);
        return server;
    }

    @After
    public void closeAll() throws Exception {
        for (AutoCloseable c : opened) {
            c.close();
        }
    }

    /** Очікування з обмеженим часом: умова перевіряється, доки не стане істинною або не мине тайм-аут. */
    private static void await(String what, BooleanSupplier condition) {
        long deadline = System.nanoTime() + 3_000_000_000L;
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                fail("за 3 с не дочекалися: " + what);
            }
            Thread.onSpinWait();
            Thread.yield();
        }
    }

    private static PeerAddress local(PeerNode node) {
        return new PeerAddress("127.0.0.1", node.getPort());
    }

    private static int freePort() throws IOException {
        try (ServerSocket probe = new ServerSocket(0)) {
            return probe.getLocalPort();                 // після закриття порт ніхто не слухає
        }
    }

    // ------------------------------------------------------------ знайомство й обмін сусідами

    @Test
    public void helloIsAnsweredWithPeersAndBothSidesRememberEachOther() throws IOException {
        Storage storageA = new InMemoryStorage();
        Storage storageB = new InMemoryStorage();
        PeerNode a = node(storageA);
        PeerNode b = node(storageB);

        b.connect("127.0.0.1", a.getPort());             // HELLO → PEERS

        assertTrue(b.getPeers().contains(local(a)));     // B запам'ятав того, до кого звернувся
        await("A запам'ятає B після HELLO", () -> a.getPeers().contains(local(b)));
        assertTrue(storageA.peers().contains(local(b))); // адреси зберігаються у сховищі
        assertTrue(storageB.peers().contains(local(a)));
    }

    @Test
    public void neighboursArePassedFromHandToHand() throws IOException {
        Storage storageC = new InMemoryStorage();
        PeerNode a = node(new InMemoryStorage());
        PeerNode b = node(new InMemoryStorage());
        PeerNode c = node(storageC);

        b.connect("127.0.0.1", a.getPort());
        await("A знатиме B", () -> a.getPeers().contains(local(b)));

        c.connect("127.0.0.1", a.getPort());             // C знайомий лише з A …

        assertTrue(c.getPeers().contains(local(a)));
        assertTrue(c.getPeers().contains(local(b)));     // … але від A дізнається про B
        assertEquals(2, storageC.peers().size());
    }

    @Test
    public void nodeDoesNotAddItselfToNeighbours() throws IOException {
        PeerNode a = node(new InMemoryStorage());
        PeerNode b = node(new InMemoryStorage());

        b.connect("127.0.0.1", a.getPort());             // тепер A є серед сусідів B
        a.connect("127.0.0.1", b.getPort());             // B у відповідь надсилає A його ж адресу

        assertFalse(a.getPeers().contains(local(a)));
        assertEquals(List.of(local(b)), a.getPeers());
    }

    // ------------------------------------------------------------ копія сторінки з кешу сусіда

    @Test
    public void getReturnsFoundWithSameBodyAndTypeOrMissing() throws IOException {
        Storage storageA = new InMemoryStorage();
        storageA.putCache(new CacheEntry(PAGE, "text/html; charset=utf-8", PAGE_BODY, 1L));
        PeerNode a = node(storageA);
        PeerNode b = node(new InMemoryStorage());
        b.connect("127.0.0.1", a.getPort());

        Optional<HttpResponseData> copy = b.requestFromPeers(PAGE);           // GET → FOUND
        assertTrue(copy.isPresent());
        assertEquals(200, copy.get().status());
        assertEquals(Source.PEER, copy.get().source());
        assertEquals("text/html; charset=utf-8", copy.get().header("content-type"));
        assertArrayEquals(PAGE_BODY, copy.get().body());
        assertEquals("<p>копія</p>", copy.get().text());

        assertFalse(b.requestFromPeers("http://site.test/other").isPresent()); // GET → MISSING
    }

    @Test
    public void unreachablePeerIsSkippedQuicklyAndSearchGoesOn() throws IOException {
        Storage storageA = new InMemoryStorage();
        storageA.putCache(new CacheEntry(PAGE, "text/html", PAGE_BODY, 1L));
        PeerNode a = node(storageA);

        Storage storageB = new InMemoryStorage();
        storageB.savePeer(new PeerAddress("127.0.0.1", freePort()));          // «мертвий» сусід
        storageB.savePeer(local(a));
        PeerNode b = node(storageB);                                           // сусіди — зі сховища
        assertEquals(2, b.getPeers().size());

        long started = System.nanoTime();
        Optional<HttpResponseData> copy = b.requestFromPeers(PAGE);
        long millis = (System.nanoTime() - started) / 1_000_000;

        assertTrue(copy.isPresent());
        assertTrue("пошук тривав " + millis + " мс", millis < 3000);
    }

    // ------------------------------------------------------------ замісник ЛР4 і P2P

    /** «Сервер»: відповідає 200 або, коли offline, кидає помилку з'єднання. */
    private static final class SwitchableServer implements ResourceLoader {
        volatile boolean offline;
        final AtomicInteger calls = new AtomicInteger();

        @Override
        public HttpResponseData load(String url) throws IOException {
            calls.incrementAndGet();
            if (offline) {
                throw new IOException("Connection refused");
            }
            return new HttpResponseData(url, 200, Map.of("content-type", "text/html"),
                    ("<p>" + url + "</p>").getBytes(StandardCharsets.UTF_8), Source.NETWORK);
        }
    }

    /** Сусіди, які завжди мають копію, і лічильник звернень до них. */
    private static final class CountingPeers implements PeerLookup {
        final AtomicInteger calls = new AtomicInteger();

        @Override
        public Optional<HttpResponseData> requestFromPeers(String url) {
            calls.incrementAndGet();
            return Optional.of(new HttpResponseData(url, 200, Map.of("content-type", "text/html"),
                    PAGE_BODY, Source.PEER));
        }
    }

    @Test
    public void proxyAsksPeersOnlyWhenServerIsDownAndOwnCopyIsMissing() throws IOException {
        SwitchableServer server = new SwitchableServer();
        CountingPeers peers = new CountingPeers();
        Storage storage = new InMemoryStorage();
        ResourceLoader proxy = new CachingResourceLoaderProxy(server, storage, peers);

        assertEquals(Source.NETWORK, proxy.load("http://site.test/own").source());
        assertEquals(0, peers.calls.get());                                    // сервер доступний — сусідів не питає

        server.offline = true;
        proxy.invalidate("http://site.test/own");
        assertEquals(Source.CACHE, proxy.load("http://site.test/own").source()); // спершу своя застаріла копія
        assertEquals(0, peers.calls.get());

        HttpResponseData fromPeer = proxy.load(PAGE);                          // своєї копії немає
        assertEquals(Source.PEER, fromPeer.source());
        assertEquals(1, peers.calls.get());
        assertTrue(storage.getCache(PAGE).isPresent());                        // копію покладено у власний кеш
        assertArrayEquals(PAGE_BODY, storage.getCache(PAGE).get().body());

        assertEquals(Source.CACHE, proxy.load(PAGE).source());                 // далі — вже зі свого кешу
        assertEquals(1, peers.calls.get());
    }

    @Test
    public void twoParameterConstructorStillWorksWithoutPeers() throws IOException {
        SwitchableServer server = new SwitchableServer();
        ResourceLoader proxy = new CachingResourceLoaderProxy(server, new InMemoryStorage());
        server.offline = true;
        try {
            proxy.load(PAGE);
            fail("очікувалася помилка з'єднання");
        } catch (IOException expected) {
            assertEquals("Connection refused", expected.getMessage());
        }
    }

    // ------------------------------------------------------------ разом із ЛР5–ЛР8: два браузери

    @Test
    public void pageFromNeighbourPassesChainParserAndCreators() throws IOException {
        DemoServer server = demoServer();
        String base = "http://localhost:" + server.getPort();

        Storage storageA = new InMemoryStorage();
        PeerNode a = node(storageA);
        BrowserEngine browserA = new BrowserEngine(
                new CachingResourceLoaderProxy(new HttpResourceLoader(), storageA, a), storageA);
        Storage storageB = new InMemoryStorage();
        PeerNode b = node(storageB);
        BrowserEngine browserB = new BrowserEngine(
                new CachingResourceLoaderProxy(new HttpResourceLoader(), storageB, b), storageB);

        assertEquals(Source.NETWORK, browserA.navigate(base + "/").source()); // A відкрив сторінку з сервера
        b.connect("127.0.0.1", a.getPort());
        server.stop();                                                        // сервер недосяжний

        PageResult page = browserB.navigate(base + "/");
        assertEquals(200, page.statusCode());
        assertEquals(Source.PEER, page.source());                             // сторінку дав сусід
        assertEquals("SuccessHandler", page.handlerName());                   // ЛР5: ланцюжок обробників
        assertEquals("", page.pageName());                                    // ЛР7: не сторінка помилки
        assertEquals(page.title(), page.statistics().getTitle());             // ЛР8: розбір і відвідувачі
        assertTrue(page.statistics().getLinks() > 0);

        int fromPeer = 0;
        for (Resource r : page.resources()) {
            Class<?> expected = switch (r.getType()) {                        // ЛР6: продукт свого творця
                case STYLESHEET -> StylesheetResource.class;
                case SCRIPT -> ScriptResource.class;
                case IMAGE -> ImageResource.class;
            };
            assertSame(expected, r.getClass());
            if (!r.isInline() && r.isOk()) {
                assertEquals(r.getLabel(), Source.PEER, r.getSource());       // ресурси теж від сусіда
                fromPeer++;
            }
        }
        assertTrue(fromPeer >= 3);
        for (ResourceType type : ResourceType.values()) {
            assertTrue(type.name(), page.resources().stream().anyMatch(r -> r.getType() == type && r.isOk()));
        }
        assertTrue(storageB.getCache(base + "/").isPresent());               // копія тепер і в B
    }

    @Test
    public void withoutAnyCopyConnectionErrorGivesNetworkErrorPage() throws IOException {
        int closedPort = freePort();
        Storage storageA = new InMemoryStorage();                             // у сусіда копії теж немає
        PeerNode a = node(storageA);
        Storage storageB = new InMemoryStorage();
        PeerNode b = node(storageB);
        b.connect("127.0.0.1", a.getPort());
        BrowserEngine browserB = new BrowserEngine(
                new CachingResourceLoaderProxy(new HttpResourceLoader(), storageB, b), storageB);

        PageResult page = browserB.navigate("http://localhost:" + closedPort + "/");
        assertEquals(0, page.statusCode());
        assertEquals("", page.handlerName());                                 // ланцюжок не викликався
        assertEquals("NetworkErrorPage", page.pageName());                    // ЛР7
        assertTrue(page.html().contains("P2P"));
    }
}
