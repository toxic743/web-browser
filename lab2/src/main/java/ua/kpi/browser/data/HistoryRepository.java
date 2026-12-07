package ua.kpi.browser.data;

import java.util.List;

public interface HistoryRepository extends Repository<HistoryEntry> {
    /** Пошук за фрагментом адреси або заголовка. */
    List<HistoryEntry> search(String text);
    /** Видаляє всю історію відвідувань. */
    void clear();
}
