package ua.kpi.browser.chain;

import ua.kpi.browser.pages.ErrorPageTemplate;

/**
 * Рішення ланцюжка обробників: або перейти за новою адресою,
 * або показати готовий HTML-документ.
 */
public final class HandlingResult {

    private final String redirectUrl;
    private final String html;
    private final String handlerName;
    private final String pageName;

    private HandlingResult(String redirectUrl, String html, String handlerName, String pageName) {
        this.redirectUrl = redirectUrl;
        this.html = html;
        this.handlerName = handlerName;
        this.pageName = pageName;
    }

    public static HandlingResult redirect(String url, String handlerName) {
        return new HandlingResult(url, null, handlerName, "");
    }

    /** Готовий документ, отриманий від сервера (сторінку не будував шаблон). */
    public static HandlingResult page(String html, String handlerName) {
        return new HandlingResult(null, html, handlerName, "");
    }

    /** Службова сторінка помилки: її будує шаблонний метод {@link ErrorPageTemplate#render(String)}. */
    public static HandlingResult page(ErrorPageTemplate page, String url, String handlerName) {
        return new HandlingResult(null, page.render(url), handlerName, page.getClass().getSimpleName());
    }

    public boolean isRedirect() {
        return redirectUrl != null;
    }

    public String getRedirectUrl() {
        return redirectUrl;
    }

    public String getHtml() {
        return html;
    }

    /** Назва обробника, який ухвалив рішення (показується в рядку стану). */
    public String getHandlerName() {
        return handlerName;
    }

    /** Клас сторінки помилки, що побудував документ; порожній рядок, якщо документ прийшов від сервера. */
    public String getPageName() {
        return pageName;
    }
}
