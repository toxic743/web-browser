package ua.kpi.browser.core;

import ua.kpi.browser.chain.FallbackHandler;
import ua.kpi.browser.chain.GatewayErrorHandler;
import ua.kpi.browser.chain.HandlingResult;
import ua.kpi.browser.chain.NavigationContext;
import ua.kpi.browser.chain.NotFoundHandler;
import ua.kpi.browser.chain.RedirectHandler;
import ua.kpi.browser.chain.ResponseHandler;
import ua.kpi.browser.chain.SuccessHandler;
import ua.kpi.browser.net.HttpResponseData;
import ua.kpi.browser.net.ResourceLoader;
import ua.kpi.browser.net.Source;
import ua.kpi.browser.storage.ResourceRecord;
import ua.kpi.browser.storage.Storage;
import ua.kpi.browser.util.HttpStatus;
import ua.kpi.browser.util.UrlUtils;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Ядро браузера: за адресою завантажує сторінку та її ресурси
 * і записує відвідування в сховище. Від графічного інтерфейсу не залежить.
 * Клієнт патерну Proxy: працює лише з інтерфейсом {@link ResourceLoader}
 * і не знає, реальний це завантажувач чи замісник із кешем.
 * Клієнт патерну Chain of Responsibility: кожну відповідь сервера передає
 * першій ланці ланцюжка {@link ResponseHandler} і не знає, яка ланка її обробить.
 */
public class BrowserEngine {

    public static final String HOME_URL = "about:home";
    /** Обмеження на кількість ресурсів однієї сторінки. */
    private static final int MAX_RESOURCES = 50;
    /** Скільки перенаправлень поспіль дозволено одному ресурсу сторінки. */
    private static final int MAX_RESOURCE_REDIRECTS = 5;

    private static final Pattern TITLE = Pattern.compile("<title[^>]*>(.*?)</title>",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern STYLESHEET = Pattern.compile(
            "<link\\b[^>]*rel\\s*=\\s*[\"']?stylesheet[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern SCRIPT = Pattern.compile("<script\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern IMAGE = Pattern.compile("<img\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern HREF = Pattern.compile("href\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern SRC = Pattern.compile("src\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);

    private final ResourceLoader loader;
    private final Storage storage;
    private final ResponseHandler chain;

    public BrowserEngine(ResourceLoader loader, Storage storage) {
        this.loader = loader;
        this.storage = storage;

        // Порядок ланок: від найчастішого випадку до загального.
        chain = new SuccessHandler();
        chain.linkWith(new RedirectHandler())
                .linkWith(new NotFoundHandler())
                .linkWith(new GatewayErrorHandler())
                .linkWith(new FallbackHandler());
    }

    /** Відкриває сторінку, дозволяючи взяти її з кешу. */
    public PageResult navigate(String input) {
        return navigate(input, false);
    }

    /**
     * Відкриває сторінку: запит, обробка коду відповіді ланцюжком обробників,
     * перенаправлення, пошук і завантаження ресурсів, запис у журнал відвідувань.
     *
     * @param forceReload true — не брати сторінку з кешу
     */
    public PageResult navigate(String input, boolean forceReload) {
        long started = System.currentTimeMillis();
        String requested = UrlUtils.normalize(input);
        if (requested.startsWith("about:")) {
            return new PageResult(requested, requested, 200, Source.INTERNAL, "Стартова сторінка", HOME_PAGE,
                    List.of(), "", List.of(), List.of(requested), System.currentTimeMillis() - started);
        }

        NavigationContext context = new NavigationContext(requested);
        List<String> path = new ArrayList<>(List.of(requested));
        String finalUrl = requested;
        int status;
        Source source;
        String html;
        String handlerName = "";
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
                html = "<html><head><title>Помилка з'єднання</title></head><body><h1>Не вдалося відкрити сторінку</h1><p>"
                        + escape(e.getMessage()) + "</p></body></html>";
                break;
            }
            status = response.status();
            source = response.source();
            HandlingResult result = chain.handle(response, context);
            handlerName = result.getHandlerName();
            if (result.isRedirect()) {
                finalUrl = result.getRedirectUrl();
                path.add(finalUrl);
                continue;
            }
            html = result.getHtml();
            break;
        }

        List<PageResource> resources = status == 0 ? List.of() : loadResources(html, finalUrl);
        String title = findTitle(html);
        if (title.isEmpty()) {
            title = status == 0 ? "Помилка з'єднання" : finalUrl;
        }

        List<ResourceRecord> records = resources.stream()
                .map(r -> new ResourceRecord(r.type(), r.url(), r.statusCode(), r.sizeBytes()))
                .toList();
        try {
            storage.addVisit(finalUrl, title, status, records);
        } catch (RuntimeException e) {
            // Журнал відвідувань — допоміжна функція: без нього сторінка однаково показується.
            System.err.println("Запис в історію не вдався: " + e.getMessage());
        }
        return new PageResult(requested, finalUrl, status, source, title, html, resources,
                handlerName, context.getHops(), path, System.currentTimeMillis() - started);
    }

    /** Знаходить у документі CSS, JavaScript і зображення та завантажує їх по черзі. */
    private List<PageResource> loadResources(String html, String baseUrl) {
        Map<String, String> references = new LinkedHashMap<>(); // адреса → тип; повтори відкидаються
        collect(html, STYLESHEET, HREF, "STYLESHEET", baseUrl, references);
        collect(html, SCRIPT, SRC, "SCRIPT", baseUrl, references);
        collect(html, IMAGE, SRC, "IMAGE", baseUrl, references);

        List<PageResource> result = new ArrayList<>();
        for (Map.Entry<String, String> reference : references.entrySet()) {
            if (result.size() >= MAX_RESOURCES) {
                break;
            }
            String url = reference.getKey();
            String type = reference.getValue();
            try {
                HttpResponseData response = loadFollowingRedirects(url);
                result.add(new PageResource(type, url, response.status(), response.body().length,
                        response.source()));
            } catch (IOException e) {
                result.add(new PageResource(type, url, 0, 0, Source.NETWORK));
            }
        }
        return result;
    }

    /**
     * Ресурс сторінки теж може відповісти 3xx: завантажувач більше не переходить
     * за перенаправленнями сам, тому кожен крок — окремий запит через замісника.
     */
    private HttpResponseData loadFollowingRedirects(String url) throws IOException {
        HttpResponseData response = loader.load(url);
        for (int hop = 0; hop < MAX_RESOURCE_REDIRECTS; hop++) {
            String location = UrlUtils.resolve(response.url(), response.header("location"));
            if (!HttpStatus.isRedirect(response.status()) || location == null) {
                break;
            }
            response = loader.load(location);
        }
        return response;
    }

    private static void collect(String html, Pattern tag, Pattern attribute, String type, String baseUrl,
                                Map<String, String> out) {
        Matcher tags = tag.matcher(html);
        while (tags.find()) {
            Matcher value = attribute.matcher(tags.group());
            if (value.find()) {
                String url = UrlUtils.resolve(baseUrl, value.group(1));
                if (url != null) {
                    out.putIfAbsent(url, type);
                }
            }
        }
    }

    private static String findTitle(String html) {
        Matcher m = TITLE.matcher(html);
        return m.find() ? m.group(1).replaceAll("\\s+", " ").trim() : "";
    }

    private static String escape(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static final String HOME_PAGE = """
            <html><head><title>Стартова сторінка</title></head><body>
            <h1>KPI Browser</h1>
            <p>Введіть адресу в адресному рядку або запустіть демо-сервер
            (меню «Інструменти»).</p>
            <p>Історія відвідувань і закладки зберігаються в базі даних SQLite.</p>
            </body></html>
            """;
}
