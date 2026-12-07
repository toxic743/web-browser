package ua.kpi.browser;

import ua.kpi.browser.data.Bookmark;
import ua.kpi.browser.data.DataStore;
import ua.kpi.browser.data.HistoryEntry;
import ua.kpi.browser.data.ResourceInfo;
import ua.kpi.browser.data.ResourceType;

/**
 * Демонстрація роботи шару даних ЛР2: записує відвідування з ресурсами і закладку
 * в базу browser.db, потім читає їх назад через репозиторії.
 */
public class Lab2Demo {

    public static void main(String[] args) {
        try (DataStore store = DataStore.open("browser.db")) {
            HistoryEntry visit = store.history().save(new HistoryEntry("https://example.com", "Example Domain", 200));
            store.resources().save(new ResourceInfo(visit.getId(), "https://example.com/style.css", ResourceType.STYLESHEET, 200, 1240));
            store.resources().save(new ResourceInfo(visit.getId(), "https://example.com/logo.png", ResourceType.IMAGE, 200, 5321));
            store.history().save(new HistoryEntry("https://example.com/missing", "404 Сторінку не знайдено", 404));

            if (store.bookmarks().findByUrl("https://example.com").isEmpty()) {
                store.bookmarks().save(new Bookmark("Example", "https://example.com"));
            }

            System.out.println("Історія відвідувань:");
            store.history().findAll().forEach(e -> System.out.println("  " + e));

            System.out.println("Ресурси сторінки з id=" + visit.getId() + ":");
            store.resources().findByHistoryId(visit.getId()).forEach(r -> System.out.println("  " + r));

            System.out.println("Пошук в історії за словом \"missing\":");
            store.history().search("missing").forEach(e -> System.out.println("  " + e));

            System.out.println("Закладки:");
            store.bookmarks().findAll().forEach(b -> System.out.println("  " + b));
        }
    }
}
