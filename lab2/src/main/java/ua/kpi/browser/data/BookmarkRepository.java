package ua.kpi.browser.data;

import java.util.Optional;

public interface BookmarkRepository extends Repository<Bookmark> {
    Optional<Bookmark> findByUrl(String url);
}
