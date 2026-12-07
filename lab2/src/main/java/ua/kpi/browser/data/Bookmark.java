package ua.kpi.browser.data;

import java.time.LocalDateTime;

import java.time.LocalDateTime;

/** Закладка користувача. */
public class Bookmark implements Identifiable {

    private Long id;
    private String title;
    private String url;
    private LocalDateTime createdAt;

    public Bookmark(Long id, String title, String url, LocalDateTime createdAt) {
        this.id = id;
        this.title = title;
        this.url = url;
        this.createdAt = createdAt;
    }

    public Bookmark(String title, String url) {
        this(null, title, url, LocalDateTime.now());
    }

    @Override public Long getId() { return id; }
    @Override public void setId(Long id) { this.id = id; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getUrl() { return url; }
    public void setUrl(String url) { this.url = url; }

    public LocalDateTime getCreatedAt() { return createdAt; }

    @Override
    public String toString() {
        return "Bookmark{id=" + id + ", title='" + title + "', url='" + url + "'}";
    }
}
