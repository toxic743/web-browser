package ua.kpi.browser.chain;

import ua.kpi.browser.net.HttpResponseData;
import ua.kpi.browser.util.HttpStatus;

/**
 * Остання ланка: приймає все, що не обробили попередні
 * (інші 4xx і 5xx, 3xx без Location, нестандартні коди).
 */
public class FallbackHandler extends ResponseHandler {

    @Override
    protected boolean canHandle(HttpResponseData response) {
        return true;
    }

    @Override
    protected HandlingResult process(HttpResponseData response, NavigationContext context) {
        String code = HttpStatus.describe(response.status());
        String html = "<html><head><title>" + response.status() + " — помилка</title></head><body>"
                + "<h1>" + code + "</h1>"
                + "<p>Сервер не виконав запит.</p>"
                + "<p><i>Код відповіді HTTP: " + code + "</i></p></body></html>";
        return HandlingResult.page(html, name());
    }
}
