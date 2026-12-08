package ua.kpi.browser.core;

import ua.kpi.browser.net.HttpResponseData;
import ua.kpi.browser.net.ResourceLoader;
import ua.kpi.browser.net.Source;
import ua.kpi.browser.storage.ResourceRecord;
import ua.kpi.browser.storage.Storage;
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
 */
public class BrowserEngine {

    public static final String HOME_URL = "about:home";
    /** Обмеження на кількість ресурсів однієї сторінки. */
    private static final int MAX_RESOURCES = 50;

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

    public BrowserEngine(ResourceLoader loader, Storage storage) {
        this.loader = loader;
        this.storage = storage;
    }

    /** Відкриває сторінку, дозволяючи взяти її з кешу. */
    public PageResult navigate(String input) {
        return navigate(input, false);
    }

    /**
     * Відкриває сторінку: запит, пошук і завантаження ресурсів, запис у журнал відвідувань.
     *
     * @param forceReload true — не брати сторінку з кешу
     */
    public PageResult navigate(String input, boolean forceReload) {
        long started = System.currentTimeMillis();
        String requested = UrlUtils.normalize(input);
        if (requested.startsWith("about:")) {
            return new PageResult(requested, requested, 200, Source.INTERNAL, "Стартова сторінка", HOME_PAGE,
                    List.of(), System.currentTimeMillis() - started);
        }

        String finalUrl = requested;
        int status;
        Source source;
        String html;
        try {
            if (forceReload) {
                loader.invalidate(requested);
            }
            HttpResponseData response = loader.load(requested);
            finalUrl = response.url();
            status = response.status();
            source = response.source();
            html = response.text();
        } catch (IOException e) {
            status = 0;
            source = Source.INTERNAL;
            html = "<html><head><title>Помилка з'єднання</title></head><body><h1>Не вдалося відкрити сторінку</h1><p>"
                    + escape(e.getMessage()) + "</p></body></html>";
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
                System.currentTimeMillis() - started);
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
                HttpResponseData response = loader.load(url);
                result.add(new PageResource(type, url, response.status(), response.body().length,
                        response.source()));
            } catch (IOException e) {
                result.add(new PageResource(type, url, 0, 0, Source.NETWORK));
            }
        }
        return result;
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
