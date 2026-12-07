package ua.kpi.browser.data;

import java.time.LocalDateTime;

/** Запис історії відвідувань: одна завантажена сторінка. */
public class HistoryEntry implements Identifiable {
    private Long id;
    private String url;
    private String title;
    private int statusCode;
    private LocalDateTime visitedAt;
    public HistoryEntry(Long id, String url, String title, int statusCode, LocalDateTime visitedAt) {
        this.id = id;
        this.url = url;
        this.title = title;
        this.statusCode = statusCode;
        this.visitedAt = visitedAt;
    }

    public HistoryEntry(String url, String title, int statusCode) {
        this(null, url, title, statusCode, LocalDateTime.now());
    }

    @Override public Long getId() { return id; }

    @Override public void setId(Long id) { this.id = id; }
    public String getUrl() { return url; }
    public String getTitle() { return title; }
    public int getStatusCode() { return statusCode; }
    public LocalDateTime getVisitedAt() { return visitedAt; }

    @Override
    public String toString() {
        return "HistoryEntry{id=" + id + ", url='" + url + "', status=" + statusCode + "}";
    }
}
