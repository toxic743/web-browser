package ua.kpi.browser.chain;

import ua.kpi.browser.net.HttpResponseData;

/** Відповідь 404: сторінка «не знайдено». */
public class NotFoundHandler extends ResponseHandler {

    @Override
    protected boolean canHandle(HttpResponseData response) {
        return response.status() == 404;
    }

    @Override
    protected HandlingResult process(HttpResponseData response, NavigationContext context) {
        String html = "<html><head><title>404 — сторінку не знайдено</title></head><body>"
                + "<h1>404. Сторінку не знайдено</h1>"
                + "<p>Сервер відповів, але за цією адресою нічого немає.</p>"
                + "<p><i>Код відповіді HTTP: 404 Not Found</i></p></body></html>";
        return HandlingResult.page(html, name());
    }
}
