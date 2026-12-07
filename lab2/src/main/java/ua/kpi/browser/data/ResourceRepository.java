package ua.kpi.browser.data;

import java.util.List;

public interface ResourceRepository extends Repository<ResourceInfo> {
    /** Ресурси, підключені до сторінки з указаного запису історії. */
    List<ResourceInfo> findByHistoryId(long historyId);
}
