package ua.kpi.browser.resource;

import ua.kpi.browser.net.HttpResponseData;
import ua.kpi.browser.net.ResourceLoader;
import ua.kpi.browser.net.Source;
import ua.kpi.browser.util.HttpStatus;
import ua.kpi.browser.util.UrlUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Творець ресурсів (патерн Factory Method).
 * Алгоритм завантаження спільний, а який саме об'єкт створити —
 * вирішує підклас у фабричному методі {@link #createResource(ResourceReference)}.
 */
public abstract class ResourceCreator {

    private static final int MAX_REDIRECTS = 5;

    /** Фабричний метод. */
    protected abstract Resource createResource(ResourceReference reference);

    /** Створює ресурс потрібного типу й наповнює його даними. */
    public Resource load(ResourceReference reference, ResourceLoader loader) {
        Resource resource = createResource(reference);
        if (reference.isInline()) {
            byte[] bytes = reference.inlineContent().getBytes(StandardCharsets.UTF_8);
            resource.fill(200, "вбудований", bytes, Source.INTERNAL);
            return resource;
        }
        String url = reference.url();
        try {
            for (int hop = 0; ; hop++) {
                HttpResponseData response = loader.load(url);
                String location = UrlUtils.resolve(url, response.header("location"));
                boolean redirect = HttpStatus.isRedirect(response.status()) && location != null;
                if (redirect && hop < MAX_REDIRECTS) {
                    url = location;
                    continue;
                }
                resource.fill(response.status(), response.contentType(), response.body(), response.source());
                break;
            }
        } catch (IOException e) {
            resource.fail(e.getMessage());
        }
        return resource;
    }
}
