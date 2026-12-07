package ua.kpi.browser.data;


/**
 * Точка доступу до сховища даних: відкриває базу і видає решті програми
 * репозиторії лише через інтерфейси, тому інтерфейс користувача
 * і ядро браузера не залежать від SQLite.
 */
public class DataStore implements AutoCloseable {

    private final Database database;
    private final HistoryRepository history;
    private final BookmarkRepository bookmarks;
    private final ResourceRepository resources;

    private DataStore(Database database) {
        this.database = database;
        this.history = new SqliteHistoryRepository(database.getConnection());
        this.bookmarks = new SqliteBookmarkRepository(database.getConnection());
        this.resources = new SqliteResourceRepository(database.getConnection());
    }

    /** Відкриває (або створює) базу даних у файлі, наприклад "browser.db". */
    public static DataStore open(String fileName) {
        return new DataStore(new Database(fileName));
    }

    /** Тимчасова база в пам'яті — для перевірки роботи без файлу. */
    public static DataStore inMemory() {
        return new DataStore(new Database(":memory:"));
    }

    public HistoryRepository history() { return history; }
    public BookmarkRepository bookmarks() { return bookmarks; }
    public ResourceRepository resources() { return resources; }

    @Override
    public void close() {
        database.close();
    }
}
