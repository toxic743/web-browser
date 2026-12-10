package ua.kpi.browser;

import org.junit.AfterClass;
import org.junit.Assume;
import org.junit.BeforeClass;
import org.junit.Test;
import ua.kpi.browser.core.BrowserEngine;
import ua.kpi.browser.core.PageResult;
import ua.kpi.browser.demo.DemoServer;
import ua.kpi.browser.net.HttpResourceLoader;
import ua.kpi.browser.storage.HistoryEntry;
import ua.kpi.browser.storage.InMemoryStorage;
import ua.kpi.browser.storage.ResourceRecord;
import ua.kpi.browser.storage.SqliteStorage;
import ua.kpi.browser.storage.Storage;

import java.io.File;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Перевірка повного циклу роботи з даними: сторінка → сховище → вибірка. */
public class Lab3Test {

    private static final int PORT = 18080;
    private static final DemoServer server = new DemoServer();

    @BeforeClass
    public static void startServer() throws Exception {
        server.start(PORT);
    }

    @AfterClass
    public static void stopServer() {
        server.stop();
    }

    @Test
    public void visitIsSavedWithResources() {
        Storage storage = new InMemoryStorage();
        BrowserEngine engine = new BrowserEngine(new HttpResourceLoader(), storage);

        PageResult page = engine.navigate("localhost:" + PORT + "/");

        assertEquals(200, page.statusCode());
        assertFalse(page.title().isEmpty());
        assertTrue("сторінка має CSS, JS і зображення", page.resources().size() >= 3);
        List<HistoryEntry> history = storage.history(10);
        assertEquals(1, history.size());
        assertEquals(page.resources().size(), history.get(0).resourceCount());
    }

    @Test
    public void redirectAndNotFoundAreRecorded() {
        Storage storage = new InMemoryStorage();
        BrowserEngine engine = new BrowserEngine(new HttpResourceLoader(), storage);

        PageResult redirected = engine.navigate("http://localhost:" + PORT + "/old-page");
        PageResult missing = engine.navigate("http://localhost:" + PORT + "/missing");

        assertTrue(redirected.finalUrl().endsWith("/about"));
        assertEquals(404, missing.statusCode());
        assertEquals(2, storage.history(10).size());
    }

    @Test
    public void bookmarksRoundTrip() {
        Storage storage = new InMemoryStorage();
        storage.addBookmark("http://localhost/", "Демо");
        storage.addBookmark("http://localhost/", "Демо ще раз");

        assertTrue(storage.isBookmarked("http://localhost/"));
        assertEquals(1, storage.bookmarks().size());
        storage.removeBookmark("http://localhost/");
        assertFalse(storage.isBookmarked("http://localhost/"));
    }

    @Test
    public void sqliteKeepsDataBetweenConnections() throws Exception {
        try {
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException e) {
            Assume.assumeTrue("драйвер SQLite відсутній", false);
        }
        File file = File.createTempFile("lab3-", ".db");
        file.deleteOnExit();
        try (SqliteStorage first = new SqliteStorage(file.getPath())) {
            first.addVisit("http://localhost/", "Демо", 200,
                    List.of(new ResourceRecord("IMAGE", "http://localhost/logo.png", 200, 1024)));
            first.addBookmark("http://localhost/", "Демо");
        }
        try (SqliteStorage second = new SqliteStorage(file.getPath())) {
            assertEquals(1, second.history(10).size());
            assertEquals(1, second.history(10).get(0).resourceCount());
            assertTrue(second.isBookmarked("http://localhost/"));
            second.clearHistory();
            assertTrue(second.history(10).isEmpty());
        }
    }
}
