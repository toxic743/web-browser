package ua.kpi.browser.pages;

import java.util.List;

/** Сторінка для випадку, коли відповіді від сервера немає взагалі. */
public class NetworkErrorPage extends ErrorPageTemplate {

    private final String reason;

    public NetworkErrorPage(String reason) {
        this.reason = reason == null ? "" : reason;
    }

    @Override
    protected String title() {
        return "Сайт недоступний";
    }

    @Override
    protected String heading() {
        return "Не вдалося відкрити сторінку";
    }

    @Override
    protected String description(String url) {
        return "Браузер не отримав відповіді від сервера. Копії сторінки немає "
                + "ні в локальному кеші, ні у вузлів P2P-мережі.";
    }

    @Override
    protected List<String> hints() {
        return List.of(
                "Перевірте адресу та з'єднання з мережею.",
                "Підключіться до P2P-вузла, який уже відкривав цю сторінку (меню «P2P»).");
    }

    @Override
    protected String details() {
        return reason.isBlank() ? "" : "Причина: " + reason;
    }
}
