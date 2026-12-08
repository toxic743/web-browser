package ua.kpi.browser.net;

/** Звідки фактично отримано вміст. */
public enum Source {
    NETWORK("мережа"),
    INTERNAL("браузер");

    private final String title;

    Source(String title) {
        this.title = title;
    }

    public String title() {
        return title;
    }
}
