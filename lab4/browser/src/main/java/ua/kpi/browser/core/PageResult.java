package ua.kpi.browser.core;

import ua.kpi.browser.net.Source;

import java.util.List;

/**
 * Усе, що браузер знає про відкриту сторінку.
 *
 * @param requestedUrl адреса, яку ввів користувач (після нормалізації)
 * @param finalUrl     адреса після перенаправлень
 * @param statusCode   код відповіді; 0, якщо відповіді не було
 * @param source       звідки взято документ: мережа, локальний кеш або сам браузер
 * @param html         код документа, що показується
 */
public record PageResult(String requestedUrl, String finalUrl, int statusCode, Source source, String title, String html,
                         List<PageResource> resources, long durationMillis) {
}
