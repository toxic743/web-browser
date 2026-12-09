package ua.kpi.browser.chain;

import ua.kpi.browser.net.HttpResponseData;
import ua.kpi.browser.util.HttpStatus;
import ua.kpi.browser.util.UrlUtils;

/** Відповіді 301, 302, 303, 307, 308 із заголовком Location: перехід за новою адресою. */
public class RedirectHandler extends ResponseHandler {

    @Override
    protected boolean canHandle(HttpResponseData response) {
        return HttpStatus.isRedirect(response.status()) && target(response) != null;
    }

    @Override
    protected HandlingResult process(HttpResponseData response, NavigationContext context) {
        if (context.getRedirectCount() >= NavigationContext.MAX_REDIRECTS) {
            String html = "<html><head><title>Забагато перенаправлень</title></head><body>"
                    + "<h1>Забагато перенаправлень</h1>"
                    + "<p>Сайт перенаправляє запит знову і знову, тож відкрити сторінку неможливо.</p>"
                    + "<p><i>Перехід зупинено після " + NavigationContext.MAX_REDIRECTS
                    + " перенаправлень поспіль.</i></p></body></html>";
            return HandlingResult.page(html, name());
        }
        String target = target(response);
        context.addHop(response.status() + ": " + response.url() + " → " + target);
        return HandlingResult.redirect(target, name());
    }

    /** Location може бути відносним, тому розв'язуємо його відносно адреси запиту. */
    private static String target(HttpResponseData response) {
        return UrlUtils.resolve(response.url(), response.header("location"));
    }
}
