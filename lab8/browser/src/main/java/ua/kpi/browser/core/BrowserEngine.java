package ua.kpi.browser.core;

import ua.kpi.browser.chain.FallbackHandler;
import ua.kpi.browser.chain.GatewayErrorHandler;
import ua.kpi.browser.chain.HandlingResult;
import ua.kpi.browser.chain.NavigationContext;
import ua.kpi.browser.chain.NotFoundHandler;
import ua.kpi.browser.chain.RedirectHandler;
import ua.kpi.browser.chain.ResponseHandler;
import ua.kpi.browser.chain.SuccessHandler;
import ua.kpi.browser.dom.DocumentNode;
import ua.kpi.browser.net.HttpResponseData;
import ua.kpi.browser.net.ResourceLoader;
import ua.kpi.browser.net.Source;
import ua.kpi.browser.pages.NetworkErrorPage;
import ua.kpi.browser.parser.HtmlParser;
import ua.kpi.browser.resource.ImageCreator;
import ua.kpi.browser.resource.Resource;
import ua.kpi.browser.resource.ResourceCreator;
import ua.kpi.browser.resource.ResourceReference;
import ua.kpi.browser.resource.ResourceType;
import ua.kpi.browser.resource.ScriptCreator;
import ua.kpi.browser.resource.StylesheetCreator;
import ua.kpi.browser.storage.ResourceRecord;
import ua.kpi.browser.storage.Storage;
import ua.kpi.browser.util.UrlUtils;
import ua.kpi.browser.visitor.ResourceCollectorVisitor;
import ua.kpi.browser.visitor.StatisticsVisitor;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Ядро браузера: за адресою завантажує сторінку та її ресурси
 * і записує відвідування в сховище. Від графічного інтерфейсу не залежить.
 * Клієнт патерну Proxy: працює лише з інтерфейсом {@link ResourceLoader}
 * і не знає, реальний це завантажувач чи замісник із кешем.
 * Клієнт патерну Chain of Responsibility: кожну відповідь сервера передає
 * першій ланці ланцюжка {@link ResponseHandler} і не знає, яка ланка її обробить.
 * Клієнт патерну Factory Method: для кожного посилання на ресурс бере творця
 * {@link ResourceCreator} за типом і працює з результатом як із базовим {@link Resource}.
 * Клієнт патерну Template Method: сторінку помилки з'єднання будує
 * {@link NetworkErrorPage#render(String)} — шаблонний метод базового класу сторінок помилок.
 * Клієнт патерну Visitor: документ розбирає {@link HtmlParser} на дерево вузлів,
 * а потрібні дані дістають відвідувачі: {@link ResourceCollectorVisitor} — посилання на ресурси,
 * {@link StatisticsVisitor} — заголовок і статистику документа.
 */
public class BrowserEngine {

    public static final String HOME_URL = "about:home";
    /** Обмеження на кількість ресурсів однієї сторінки. */
    private static final int MAX_RESOURCES = 50;

    private final ResourceLoader loader;
    private final Storage storage;
    private final ResponseHandler chain;
    private final Map<ResourceType, ResourceCreator> creators = new EnumMap<>(ResourceType.class);

    public BrowserEngine(ResourceLoader loader, Storage storage) {
        this.loader = loader;
        this.storage = storage;

        // Порядок ланок: від найчастішого випадку до загального.
        chain = new SuccessHandler();
        chain.linkWith(new RedirectHandler())
                .linkWith(new NotFoundHandler())
                .linkWith(new GatewayErrorHandler())
                .linkWith(new FallbackHandler());

        creators.put(ResourceType.STYLESHEET, new StylesheetCreator());
        creators.put(ResourceType.SCRIPT, new ScriptCreator());
        creators.put(ResourceType.IMAGE, new ImageCreator());
    }

    /** Творець, який створює ресурси вказаного типу. */
    public ResourceCreator creatorFor(ResourceType type) {
        return creators.get(type);
    }

    /** Відкриває сторінку, дозволяючи взяти її з кешу. */
    public PageResult navigate(String input) {
        return navigate(input, false);
    }

    /**
     * Відкриває сторінку: запит, обробка коду відповіді ланцюжком обробників,
     * перенаправлення, розбір документа на дерево вузлів, обхід дерева відвідувачами,
     * завантаження ресурсів, запис у журнал відвідувань.
     *
     * @param forceReload true — не брати сторінку з кешу
     */
    public PageResult navigate(String input, boolean forceReload) {
        long started = System.currentTimeMillis();
        String requested = UrlUtils.normalize(input);
        if (requested.startsWith("about:")) {
            DocumentNode document = new HtmlParser().parse(HOME_PAGE, requested);
            StatisticsVisitor statistics = new StatisticsVisitor();
            document.accept(statistics);
            return new PageResult(requested, requested, 200, Source.INTERNAL, "Стартова сторінка", HOME_PAGE,
                    document, statistics, List.of(), "", "", List.of(), List.of(requested),
                    System.currentTimeMillis() - started);
        }

        NavigationContext context = new NavigationContext(requested);
        List<String> path = new ArrayList<>(List.of(requested));
        String finalUrl = requested;
        int status;
        Source source;
        String html;
        String handlerName = "";
        String pageName = "";
        while (true) {
            HttpResponseData response;
            try {
                if (forceReload) {
                    loader.invalidate(finalUrl);
                }
                response = loader.load(finalUrl);
            } catch (IOException e) {
                status = 0;
                source = Source.INTERNAL;
                NetworkErrorPage page = new NetworkErrorPage(e.getMessage());
                html = page.render(finalUrl);
                pageName = page.getClass().getSimpleName();
                break;
            }
            status = response.status();
            source = response.source();
            HandlingResult result = chain.handle(response, context);
            handlerName = result.getHandlerName();
            pageName = result.getPageName();
            if (result.isRedirect()) {
                finalUrl = result.getRedirectUrl();
                path.add(finalUrl);
                continue;
            }
            html = result.getHtml();
            break;
        }

        // Сторінка сайту, сторінка помилки чи стартова — однаково розбирається на дерево вузлів.
        DocumentNode document = new HtmlParser().parse(html, finalUrl);
        StatisticsVisitor statistics = new StatisticsVisitor();
        document.accept(statistics);

        List<Resource> resources = status == 0 ? List.of() : loadResources(document, finalUrl);
        String title = statistics.getTitle();
        if (title.isEmpty()) {
            title = status == 0 ? "Помилка з'єднання" : finalUrl;
        }

        List<ResourceRecord> records = resources.stream()
                .map(r -> new ResourceRecord(r.getType().name(), r.getLabel(), r.getStatusCode(), r.getSize()))
                .toList();
        try {
            storage.addVisit(finalUrl, title, status, records);
        } catch (RuntimeException e) {
            // Журнал відвідувань — допоміжна функція: без нього сторінка однаково показується.
            System.err.println("Запис в історію не вдався: " + e.getMessage());
        }
        return new PageResult(requested, finalUrl, status, source, title, html, document, statistics, resources,
                handlerName, pageName, context.getHops(), path, System.currentTimeMillis() - started);
    }

    /**
     * Знаходить у дереві документа CSS, JavaScript і зображення та завантажує їх по черзі.
     * Посилання збирає відвідувач {@link ResourceCollectorVisitor} (без повторів, у порядку документа);
     * конкретний клас ресурсу створює творець, обраний за типом посилання;
     * перенаправлення (3xx) ресурсу обробляє спільний алгоритм {@link ResourceCreator#load}.
     */
    private List<Resource> loadResources(DocumentNode document, String baseUrl) {
        ResourceCollectorVisitor collector = new ResourceCollectorVisitor(baseUrl);
        document.accept(collector);

        List<Resource> result = new ArrayList<>();
        for (ResourceReference reference : collector.getReferences()) {
            if (result.size() >= MAX_RESOURCES) {
                break;
            }
            ResourceCreator creator = creators.get(reference.type());
            result.add(creator.load(reference, loader));
        }
        return result;
    }

    private static final String HOME_PAGE = """
            <html><head><title>Стартова сторінка</title></head><body>
            <h1>KPI Browser</h1>
            <p>Введіть адресу в адресному рядку або запустіть демо-сервер
            (меню «Інструменти»).</p>
            <p>Історія відвідувань і закладки зберігаються в базі даних SQLite.</p>
            <h3>Сторінки помилок (демо-сервер на порту 8080)</h3>
            <ul>
            <li><a href="http://localhost:8080/missing">404 — сторінку не знайдено</a></li>
            <li><a href="http://localhost:8080/bad-gateway">502 — помилка шлюзу</a></li>
            <li><a href="http://localhost:8080/maintenance">503 — сервіс недоступний (Retry-After: 120)</a></li>
            <li><a href="http://localhost:8080/forbidden">403 — доступ заборонено</a></li>
            <li><a href="http://localhost:8080/loop">Зациклене перенаправлення</a></li>
            <li><a href="http://localhost:1/">Помилка з'єднання (недоступний порт)</a></li>
            </ul>
            </body></html>
            """;
}
