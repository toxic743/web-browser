package ua.kpi.browser.chain;

import ua.kpi.browser.net.HttpResponseData;

/** Відповіді 502 і 503: сервер або шлюз тимчасово не може обслужити запит. */
public class GatewayErrorHandler extends ResponseHandler {

    @Override
    protected boolean canHandle(HttpResponseData response) {
        return response.status() == 502 || response.status() == 503;
    }

    @Override
    protected HandlingResult process(HttpResponseData response, NavigationContext context) {
        String html;
        if (response.status() == 502) {
            html = "<html><head><title>502 — помилка шлюзу</title></head><body>"
                    + "<h1>502. Помилка шлюзу</h1>"
                    + "<p>Проміжний сервер отримав некоректну відповідь від сервера сайту.</p>"
                    + "<p><i>Код відповіді HTTP: 502 Bad Gateway</i></p></body></html>";
        } else {
            String retryAfter = response.header("retry-after");
            String hint = retryAfter != null && retryAfter.matches("\\d+")
                    ? "Сервер просить повторити запит через " + retryAfter + " с."
                    : "Оновіть сторінку трохи згодом.";
            html = "<html><head><title>503 — сервіс недоступний</title></head><body>"
                    + "<h1>503. Сервіс тимчасово недоступний</h1>"
                    + "<p>" + hint + "</p>"
                    + "<p><i>Код відповіді HTTP: 503 Service Unavailable</i></p></body></html>";
        }
        return HandlingResult.page(html, name());
    }
}
