package ua.kpi.browser.data;

import java.util.List;
import java.util.Optional;

/**
 * Шаблон Repository: колекціє-подібний інтерфейс доступу до сутностей,
 * який приховує від решти системи спосіб зберігання даних.
 */
public interface Repository<T> {
    /** Додає нову сутність (id == null) або оновлює наявну. */
    T save(T entity);
    Optional<T> findById(long id);
    List<T> findAll();
    void delete(long id);
}
