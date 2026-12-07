package ua.kpi.browser.data;

/** Помилка доступу до бази даних. Не потребує try/catch у коді, що викликає репозиторії. */
public class DataAccessException extends RuntimeException {

    public DataAccessException(String message, Throwable cause) {
        super(message, cause);
    }
}
