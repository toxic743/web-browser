package ua.kpi.browser.core;

import ua.kpi.browser.dom.DocumentNode;
import ua.kpi.browser.net.Source;
import ua.kpi.browser.resource.Resource;
import ua.kpi.browser.visitor.StatisticsVisitor;

import java.util.List;

/**
 * Усе, що браузер знає про відкриту сторінку.
 *
 * @param requestedUrl адреса, яку ввів користувач (після нормалізації)
 * @param finalUrl     адреса після всіх перенаправлень
 * @param statusCode   код останньої відповіді; 0, якщо відповіді не було
 * @param source       звідки взято документ: мережа, локальний кеш або сам браузер
 * @param html         код документа, що показується (сторінка сайту або службова сторінка)
 * @param document     дерево вузлів документа, яке побудував HtmlParser; його обходять відвідувачі (Visitor)
 * @param statistics   результат обходу дерева відвідувачем StatisticsVisitor (заголовок і статистика)
 * @param resources    ресурси сторінки; конкретний клас кожного створив свій творець (Factory Method)
 * @param handlerName  обробник ланцюжка, який сформував документ; порожній рядок, якщо відповіді не було
 * @param pageName     клас сторінки помилки, що побудував документ шаблонним методом (Template Method);
 *                     порожній рядок, якщо документ прийшов від сервера або це стартова сторінка
 * @param redirects    пройдені перенаправлення у форматі «код: звідки → куди»
 * @param path         усі запитані адреси по черзі: від введеної до кінцевої
 */
public record PageResult(String requestedUrl, String finalUrl, int statusCode, Source source, String title, String html,
                         DocumentNode document, StatisticsVisitor statistics,
                         List<Resource> resources, String handlerName, String pageName, List<String> redirects,
                         List<String> path, long durationMillis) {
}
