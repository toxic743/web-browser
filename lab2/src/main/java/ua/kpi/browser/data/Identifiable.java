package ua.kpi.browser.data;

/** Сутність, яку можна зберегти в базі даних: має первинний ключ. */
public interface Identifiable {

    /** Первинний ключ; null, поки сутність ще не збережено. */
    Long getId();

    void setId(Long id);
}
