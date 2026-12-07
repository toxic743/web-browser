package ua.kpi.browser.data;

/** Відомості про ресурс (зображення, CSS, JS), підключений до відвіданої сторінки. */
public class ResourceInfo implements Identifiable {

    private Long id;
    private long historyId;
    private String url;
    private ResourceType type;
    private int statusCode;
    private long size;

    public ResourceInfo(Long id, long historyId, String url, ResourceType type, int statusCode, long size) {
        this.id = id;
        this.historyId = historyId;
        this.url = url;
        this.type = type;
        this.statusCode = statusCode;
        this.size = size;
    }

    public ResourceInfo(long historyId, String url, ResourceType type, int statusCode, long size) {
        this(null, historyId, url, type, statusCode, size);
    }

    @Override public Long getId() { return id; }
    @Override public void setId(Long id) { this.id = id; }

    public long getHistoryId() { return historyId; }
    public String getUrl() { return url; }
    public ResourceType getType() { return type; }
    public int getStatusCode() { return statusCode; }
    public long getSize() { return size; }

    @Override
    public String toString() {
        return "ResourceInfo{id=" + id + ", type=" + type + ", url='" + url + "', status=" + statusCode + "}";
    }
}
