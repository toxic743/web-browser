package ua.kpi.browser;

import org.junit.Test;
import ua.kpi.browser.core.BrowserEngine;
import ua.kpi.browser.core.PageResult;
import ua.kpi.browser.demo.DemoServer;
import ua.kpi.browser.dom.CommentNode;
import ua.kpi.browser.dom.ContainerNode;
import ua.kpi.browser.dom.DocumentNode;
import ua.kpi.browser.dom.ElementNode;
import ua.kpi.browser.dom.Node;
import ua.kpi.browser.dom.NodeVisitor;
import ua.kpi.browser.dom.TextNode;
import ua.kpi.browser.net.CachingResourceLoaderProxy;
import ua.kpi.browser.net.HttpResourceLoader;
import ua.kpi.browser.net.Source;
import ua.kpi.browser.parser.HtmlParser;
import ua.kpi.browser.resource.ImageResource;
import ua.kpi.browser.resource.Resource;
import ua.kpi.browser.resource.ResourceReference;
import ua.kpi.browser.resource.ResourceType;
import ua.kpi.browser.resource.ScriptResource;
import ua.kpi.browser.resource.StylesheetResource;
import ua.kpi.browser.storage.InMemoryStorage;
import ua.kpi.browser.storage.Storage;
import ua.kpi.browser.util.UrlUtils;
import ua.kpi.browser.visitor.PageRenderVisitor;
import ua.kpi.browser.visitor.ResourceCollectorVisitor;
import ua.kpi.browser.visitor.StatisticsVisitor;
import ua.kpi.browser.visitor.TreeBuilderVisitor;

import javax.swing.tree.DefaultMutableTreeNode;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** Перевірка патерну Visitor: дерево документа та відвідувачі, що його обходять. */
public class Lab8Test {

    private static final String BASE = "http://site.test/docs/page.html";

    private static DocumentNode parse(String html) {
        return new HtmlParser().parse(html, BASE);
    }

    /** Тестовий відвідувач: записує кожен виклик, щоб перевірити подвійну диспетчеризацію й порядок обходу. */
    private static class RecordingVisitor implements NodeVisitor {
        final List<String> calls = new ArrayList<>();

        @Override
        public void visitDocument(DocumentNode document) {
            calls.add("document");
        }

        @Override
        public boolean enterElement(ElementNode element) {
            calls.add("enter " + element.getTagName());
            return true;
        }

        @Override
        public void leaveElement(ElementNode element) {
            calls.add("leave " + element.getTagName());
        }

        @Override
        public void visitText(TextNode text) {
            calls.add("text " + text.getText());
        }

        @Override
        public void visitComment(CommentNode comment) {
            calls.add("comment " + comment.getText());
        }
    }

    // ------------------------------------------------------------ подвійна диспетчеризація й обхід

    @Test
    public void everyNodeTypeCallsItsOwnVisitorMethodDepthFirst() {
        DocumentNode document = parse("<html><body><p>Привіт</p><!-- примітка --></body></html>");
        RecordingVisitor visitor = new RecordingVisitor();
        document.accept(visitor);

        assertEquals(List.of(
                "document",
                "enter html", "enter body",
                "enter p", "text Привіт", "leave p",
                "comment примітка",
                "leave body", "leave html"), visitor.calls);
    }

    @Test
    public void enterAndLeaveArePairedForEveryElement() {
        DocumentNode document = parse("<div><ul><li>1<li>2</ul><p>a<b>b</b></div><br>");
        RecordingVisitor visitor = new RecordingVisitor();
        document.accept(visitor);

        // Стек відкритих елементів: кожен leave закриває саме останній enter.
        List<String> open = new ArrayList<>();
        int pairs = 0;
        for (String call : visitor.calls) {
            if (call.startsWith("enter ")) {
                open.add(call.substring(6));
            } else if (call.startsWith("leave ")) {
                assertEquals(open.remove(open.size() - 1), call.substring(6));
                pairs++;
            }
        }
        assertTrue(open.isEmpty());
        assertEquals(7, pairs);   // div, ul, li, li, p, b, br
    }

    @Test
    public void enterElementFalseSkipsSubtreeButLeaveIsStillCalled() {
        DocumentNode document = parse("<body><script>var x = '<p>';</script><p>текст</p></body>");
        RecordingVisitor skipScripts = new RecordingVisitor() {
            @Override
            public boolean enterElement(ElementNode element) {
                super.enterElement(element);
                return !element.getTagName().equals("script");
            }
        };
        document.accept(skipScripts);

        assertEquals(List.of(
                "document",
                "enter body",
                "enter script", "leave script",          // вміст script не відвідано, але leave — є
                "enter p", "text текст", "leave p",
                "leave body"), skipScripts.calls);
    }

    /** Нова операція — новий клас-відвідувач; класи вузлів для цього не змінюються. */
    private static final class LinkCounter implements NodeVisitor {
        int links;

        @Override
        public boolean enterElement(ElementNode element) {
            if (element.getTagName().equals("a")) {
                links++;
            }
            return true;
        }
    }

    @Test
    public void newOperationIsAddedByNewVisitorOnly() {
        DocumentNode document = parse("<p><a href=/1>1</a> і <a href=/2>2</a></p><div><a name=x>якір</a></div>");
        LinkCounter counter = new LinkCounter();
        document.accept(counter);
        assertEquals(3, counter.links);

        // Методи за замовчуванням: «порожній» відвідувач обходить дерево без жодної дії.
        document.accept(new NodeVisitor() {
        });
    }

    // ------------------------------------------------------------ ResourceCollectorVisitor

    @Test
    public void resourceCollectorResolvesRelativeUrlsAndSkipsDuplicates() {
        DocumentNode document = parse("""
                <head>
                  <link rel="stylesheet" href="css/site.css">
                  <link rel="icon" href="/favicon.png">
                  <style>p { color: red }</style>
                  <script src="../js/app.js"></script>
                </head>
                <body>
                  <!-- <img src="commented.png"> у коментарі не є ресурсом -->
                  <img src=img/a.png><img src="img/a.png">
                  <img src="http://cdn.test/b.png">
                  <script>var a = 1;</script>
                </body>""");
        ResourceCollectorVisitor collector = new ResourceCollectorVisitor(BASE);
        document.accept(collector);
        List<ResourceReference> refs = collector.getReferences();

        List<String> external = refs.stream().filter(r -> !r.isInline()).map(r -> r.type() + " " + r.url()).toList();
        assertEquals(List.of(
                "STYLESHEET http://site.test/docs/css/site.css",
                "IMAGE http://site.test/favicon.png",
                "SCRIPT http://site.test/js/app.js",
                "IMAGE http://site.test/docs/img/a.png",       // дублікат відкинуто
                "IMAGE http://cdn.test/b.png"), external);

        List<ResourceReference> inline = refs.stream().filter(ResourceReference::isInline).toList();
        assertEquals(2, inline.size());
        assertEquals(ResourceType.STYLESHEET, inline.get(0).type());
        assertEquals("p { color: red }", inline.get(0).inlineContent());
        assertEquals(ResourceType.SCRIPT, inline.get(1).type());
        assertNull(inline.get(1).url());
    }

    /**
     * Як посилання на ресурси шукалися регулярними виразами до ЛР8 (у BrowserEngine).
     * Тут лише як еталон: відвідувач має дати ті самі зовнішні посилання.
     */
    private static List<ResourceReference> regexReferences(String html, String baseUrl) {
        Pattern href = Pattern.compile("href\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
        Pattern src = Pattern.compile("src\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
        Object[][] rules = {
                {Pattern.compile("<link\\b[^>]*rel\\s*=\\s*[\"']?stylesheet[^>]*>", Pattern.CASE_INSENSITIVE), href,
                        ResourceType.STYLESHEET},
                {Pattern.compile("<script\\b[^>]*>", Pattern.CASE_INSENSITIVE), src, ResourceType.SCRIPT},
                {Pattern.compile("<img\\b[^>]*>", Pattern.CASE_INSENSITIVE), src, ResourceType.IMAGE}};
        Map<String, ResourceReference> out = new LinkedHashMap<>();
        for (Object[] rule : rules) {
            Matcher tags = ((Pattern) rule[0]).matcher(html);
            while (tags.find()) {
                Matcher value = ((Pattern) rule[1]).matcher(tags.group());
                if (value.find()) {
                    String url = UrlUtils.resolve(baseUrl, value.group(1));
                    if (url != null) {
                        out.putIfAbsent(url, new ResourceReference((ResourceType) rule[2], url, null, url));
                    }
                }
            }
        }
        return new ArrayList<>(out.values());
    }

    @Test
    public void demoPagesGiveTheSameExternalReferencesAsBefore() throws IOException {
        DemoServer server = new DemoServer();
        server.start(0);
        String base = "http://localhost:" + server.getPort();
        Storage storage = new InMemoryStorage();
        BrowserEngine engine = new BrowserEngine(new HttpResourceLoader(), storage);
        try {
            for (String path : List.of("/", "/about", "/chain", "/missing", "/maintenance")) {
                PageResult page = engine.navigate(base + path);
                ResourceCollectorVisitor collector = new ResourceCollectorVisitor(page.finalUrl());
                page.document().accept(collector);
                List<ResourceReference> external = collector.getReferences().stream()
                        .filter(r -> !r.isInline()).toList();
                // ті самі типи, ті самі абсолютні адреси, без дублікатів, у тому самому порядку
                assertEquals(path, regexReferences(page.html(), page.finalUrl()), external);
            }

            PageResult index = engine.navigate(base + "/");
            assertEquals(List.of(
                    "STYLESHEET " + base + "/style.css", "SCRIPT " + base + "/app.js",
                    "IMAGE " + base + "/logo.png", "IMAGE " + base + "/photo.png",
                    "IMAGE " + base + "/no-such-image.png", "IMAGE " + base + "/old-logo.png",
                    "IMAGE " + base + "/icon.svg"),
                    index.resources().stream().filter(r -> !r.isInline())
                            .map(r -> r.getType() + " " + r.getUrl()).toList());
        } finally {
            server.stop();
        }
    }

    // ------------------------------------------------------------ StatisticsVisitor

    @Test
    public void statisticsVisitorCountsNodesLinksDepthAndTitle() {
        DocumentNode document = parse("""
                <!DOCTYPE html>
                <html><head><title>  Демо   &amp; тест </title></head>
                <body>
                  <!-- перший --><!-- другий -->
                  <div><p>Текст <a href="/x">посилання</a> <a name="y">якір</a></p></div>
                </body></html>""");
        StatisticsVisitor statistics = new StatisticsVisitor();
        document.accept(statistics);

        assertEquals("Демо & тест", statistics.getTitle());
        assertEquals(8, statistics.getElements());          // html head title body div p a a
        assertEquals(2, statistics.getComments());
        assertEquals(1, statistics.getLinks());             // <a> без href — не посилання
        assertEquals(5, statistics.getMaxDepth());          // html > body > div > p > a
        assertEquals(4, statistics.getTextNodes());         // заголовок, «Текст », 2 тексти в a; пробіли не рахуються
        assertEquals(Integer.valueOf(2), statistics.getTagCounts().get("a"));
        assertTrue(statistics.summary().startsWith("елементів: 8, текстових вузлів: 4, коментарів: 2"));
    }

    // ------------------------------------------------------------ TreeBuilderVisitor

    private static void assertSameShape(Node node, DefaultMutableTreeNode treeNode) {
        assertSame(node, treeNode.getUserObject());
        List<Node> children = node instanceof ContainerNode container ? container.getChildren() : List.of();
        assertEquals(children.size(), treeNode.getChildCount());
        for (int i = 0; i < children.size(); i++) {
            assertSameShape(children.get(i), (DefaultMutableTreeNode) treeNode.getChildAt(i));
        }
    }

    @Test
    public void treeBuilderBuildsModelWithTheSameStructure() {
        DocumentNode document = parse("<html><body><ul><li>1<li>2</ul><!-- c --><p>x<br>y</body></html>");
        TreeBuilderVisitor builder = new TreeBuilderVisitor();
        document.accept(builder);
        assertSameShape(document, builder.getRoot());
    }

    // ------------------------------------------------------------ PageRenderVisitor

    @Test
    public void pageRenderVisitorDropsScriptsStylesAndHead() {
        DocumentNode document = parse("<html><head><title>T</title><style>p{}</style></head>"
                + "<body><h1>Заголовок</h1><script>alert(1)</script><p>Абзац <a href=next>далі</a></p>"
                + "<img src=none.png alt=Фото></body></html>");
        PageRenderVisitor renderer = new PageRenderVisitor(BASE, Map.of());
        document.accept(renderer);
        String html = renderer.getHtml();

        assertTrue(html.contains("<h1>Заголовок</h1>"));
        assertTrue(html.contains("<a href=\"http://site.test/docs/next\">далі</a>"));
        assertTrue(html.contains("[зображення: Фото]"));    // не завантажене зображення — підпис
        assertFalse(html.contains("alert"));
        assertFalse(html.contains("p{}"));
        assertFalse(html.contains("<title>"));
    }

    // ------------------------------------------------------------ HtmlParser

    private static ElementNode first(ContainerNode root, String tag) {
        for (Node child : root.getChildren()) {
            if (child instanceof ElementNode element) {
                if (element.getTagName().equals(tag)) {
                    return element;
                }
                ElementNode found = first(element, tag);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    @Test
    public void parserClosesUnclosedTagsAndKnowsVoidElements() {
        DocumentNode document = parse("<ul><li>один<li>два</ul><p>рядок<br>ще<img src=a.png>кінець<p>другий");
        ElementNode ul = first(document, "ul");
        assertEquals(2, ul.getChildren().size());                     // <li> закрив попередній <li>
        assertEquals("два", ((ElementNode) ul.getChildren().get(1)).textContent());

        ElementNode p = first(document, "p");
        assertEquals(5, p.getChildren().size());                      // текст, br, текст, img, текст
        assertTrue(first(p, "br").getChildren().isEmpty());
        assertTrue(first(p, "img").getChildren().isEmpty());
        assertEquals(3, document.getChildren().size());               // ul, p, p — другий <p> закрив перший
    }

    @Test
    public void parserReadsCommentsAttributesAndEntities() {
        DocumentNode document = parse("<!DOCTYPE html><!-- початок --><a href=/x title='a &amp; b' data-k=\"v\" hidden>"
                + "Том &amp; Джері &copy; &#8212; &#x41;</a>");
        assertEquals("DOCTYPE html", document.getDoctype());
        assertTrue(document.getChildren().get(0) instanceof CommentNode);
        assertEquals("початок", ((CommentNode) document.getChildren().get(0)).getText());

        ElementNode a = first(document, "a");
        assertEquals("/x", a.getAttribute("href"));                   // без лапок
        assertEquals("a & b", a.getAttribute("title"));               // в одинарних, із сутністю
        assertEquals("v", a.getAttribute("data-k"));
        assertTrue(a.hasAttribute("hidden"));                         // без значення
        assertEquals("Том & Джері © — A", a.textContent());
    }

    @Test
    public void scriptAndStyleContentIsNotParsedAsTags() {
        DocumentNode document = parse("<script>if (a < b) { s = '<p>не тег</p>'; }</script>"
                + "<style>a > b { }</style><p>справжній</p>");
        ElementNode script = first(document, "script");
        assertEquals(1, script.getChildren().size());
        assertEquals("if (a < b) { s = '<p>не тег</p>'; }", script.textContent());
        assertEquals("a > b { }", first(document, "style").textContent());

        StatisticsVisitor statistics = new StatisticsVisitor();
        document.accept(statistics);
        assertEquals(Integer.valueOf(1), statistics.getTagCounts().get("p"));   // лише справжній <p>
    }

    // ------------------------------------------------------------ разом із попередніми патернами

    @Test
    public void chainAndErrorPagesGiveParsedTree() throws IOException {
        DemoServer server = new DemoServer();
        server.start(0);
        String base = "http://localhost:" + server.getPort();
        Storage storage = new InMemoryStorage();
        BrowserEngine engine = new BrowserEngine(new CachingResourceLoaderProxy(new HttpResourceLoader(), storage),
                storage);
        try {
            PageResult missing = engine.navigate(base + "/missing");             // ЛР5 → ЛР7
            assertEquals("NotFoundHandler", missing.handlerName());
            assertEquals("NotFoundPage", missing.pageName());
            assertEquals("404 — сторінку не знайдено", missing.title());
            assertEquals(missing.title(), missing.statistics().getTitle());      // заголовок — від відвідувача
            assertEquals("404. Сторінку не знайдено", first(missing.document(), "h1").textContent());

            PageResult chained = engine.navigate(base + "/chain");               // 302 → 301 → /about
            assertEquals(base + "/about", chained.document().getUrl());
            assertEquals("Про демо-сайт", chained.title());

            PageResult home = engine.navigate(BrowserEngine.HOME_URL);
            assertEquals("Стартова сторінка", home.statistics().getTitle());
            assertEquals(6, home.statistics().getLinks());
        } finally {
            server.stop();
        }
    }

    @Test
    public void creatorsGetReferencesFromVisitorAndProxyStillCaches() throws IOException {
        DemoServer server = new DemoServer();
        server.start(0);
        String base = "http://localhost:" + server.getPort();
        Storage storage = new InMemoryStorage();
        BrowserEngine engine = new BrowserEngine(new CachingResourceLoaderProxy(new HttpResourceLoader(), storage),
                storage);
        try {
            PageResult first = engine.navigate(base + "/");
            assertEquals(9, first.resources().size());                           // 7 зовнішніх + 2 вбудовані
            for (Resource r : first.resources()) {
                Class<?> expected = switch (r.getType()) {                       // ЛР6: продукт свого творця
                    case STYLESHEET -> StylesheetResource.class;
                    case SCRIPT -> ScriptResource.class;
                    case IMAGE -> ImageResource.class;
                };
                assertSame(expected, r.getClass());
                if (r.isInline()) {
                    assertEquals(Source.INTERNAL, r.getSource());
                    assertTrue(r.isOk());
                }
            }

            PageResult second = engine.navigate(base + "/");                     // ЛР4: сторінка з кешу
            assertEquals(Source.CACHE, second.source());
            assertEquals(first.statistics().summary(), second.statistics().summary());
            assertTrue(second.resources().stream()
                    .filter(r -> !r.isInline() && r.getStatusCode() == 200)
                    .allMatch(r -> r.getSource() == Source.CACHE));
        } finally {
            server.stop();
        }
    }
}
