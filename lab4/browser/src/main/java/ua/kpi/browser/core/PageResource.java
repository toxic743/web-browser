package ua.kpi.browser.core;

import ua.kpi.browser.net.Source;

/**
 * Ресурс, підключений до сторінки: таблиця стилів, сценарій або зображення.
 *
 * @param type       STYLESHEET, SCRIPT або IMAGE
 * @param statusCode код відповіді; 0, якщо ресурс отримати не вдалося
 * @param source     звідки взято вміст: мережа чи локальний кеш
 */
public record PageResource(String type, String url, int statusCode, int sizeBytes, Source source) {
}
