package ua.kpi.browser.ui;

import ua.kpi.browser.core.BrowserEngine;
import ua.kpi.browser.core.NavigationHistory;
import ua.kpi.browser.core.PageResult;
import ua.kpi.browser.demo.DemoServer;
import ua.kpi.browser.dom.Node;
import ua.kpi.browser.net.Source;
import ua.kpi.browser.p2p.PeerNode;
import ua.kpi.browser.resource.ImageResource;
import ua.kpi.browser.resource.Resource;
import ua.kpi.browser.storage.Storage;
import ua.kpi.browser.util.HttpStatus;
import ua.kpi.browser.visitor.PageRenderVisitor;
import ua.kpi.browser.visitor.TreeBuilderVisitor;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JEditorPane;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.KeyStroke;
import javax.swing.SwingWorker;
import javax.swing.event.HyperlinkEvent;
import javax.swing.table.DefaultTableModel;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.text.html.HTMLDocument;
import javax.swing.text.html.HTMLEditorKit;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Головне вікно браузера. */
public class BrowserFrame extends JFrame {

    private static final Color OK_COLOR = new Color(0x1B5E20);
    private static final Color WARN_COLOR = new Color(0xB00020);

    private final BrowserEngine engine;
    private final Storage storage;
    private final PeerNode peerNode;
    private final DemoServer demoServer;
    private final NavigationHistory session = new NavigationHistory();

    private final JTextField addressField = new JTextField();
    private final JButton backButton = new JButton("←");
    private final JButton forwardButton = new JButton("→");
    private final JButton reloadButton = new JButton("⟳");
    private final JButton bookmarkButton = new JButton("☆");
    private final JEditorPane pageView = new JEditorPane();
    private final JTextArea sourceArea = new JTextArea();
    private final JTree domTree = new JTree(new DefaultMutableTreeNode("Документ не завантажено"));
    private final JTextArea nodeDetails = new JTextArea();
    private final JLabel domSummary = new JLabel(" ");
    private final DefaultTableModel resourcesModel = new DefaultTableModel(
            new String[]{"Тип", "Творець", "Клас", "Адреса", "Відповідь", "Розмір, байт", "Зображення, px", "Джерело"}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final JLabel statusLabel = new JLabel("Готово");
    private final JLabel chainLabel = new JLabel(" ");
    private final JTextArea p2pLog = new JTextArea(8, 40);
    private final JCheckBoxMenuItem demoItem = new JCheckBoxMenuItem("Запустити демо-сервер");
    private final String baseTitle;

    private PageResult current;
    private int generation;

    public BrowserFrame(String title, BrowserEngine engine, Storage storage, PeerNode peerNode, DemoServer demoServer) {
        super(title);
        this.baseTitle = title;
        this.engine = engine;
        this.storage = storage;
        this.peerNode = peerNode;
        this.demoServer = demoServer;

        p2pLog.setEditable(false);
        peerNode.setLogger(message -> javax.swing.SwingUtilities.invokeLater(() -> p2pLog.append(message + "\n")));

        setJMenuBar(buildMenu());
        add(buildToolbar(), BorderLayout.NORTH);
        add(buildTabs(), BorderLayout.CENTER);
        add(buildStatusBar(), BorderLayout.SOUTH);
        updateButtons();

        setSize(1100, 720);
        setLocationRelativeTo(null);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                shutdown();
            }
        });
    }

    // ---------------------------------------------------------------- побудова інтерфейсу

    private JPanel buildToolbar() {
        backButton.setToolTipText("Назад");
        forwardButton.setToolTipText("Вперед");
        reloadButton.setToolTipText("Оновити сторінку в обхід кешу (F5)");
        bookmarkButton.setToolTipText("Додати сторінку в закладки або прибрати з них");
        JButton homeButton = new JButton("⌂");
        homeButton.setToolTipText("Стартова сторінка");
        JButton goButton = new JButton("Перейти");

        backButton.addActionListener(e -> goBack());
        forwardButton.addActionListener(e -> goForward());
        reloadButton.addActionListener(e -> reload());
        homeButton.addActionListener(e -> navigate(BrowserEngine.HOME_URL, true));
        goButton.addActionListener(e -> navigate(addressField.getText(), true));
        addressField.addActionListener(e -> navigate(addressField.getText(), true));
        bookmarkButton.addActionListener(e -> toggleBookmark());
        addressField.setFont(addressField.getFont().deriveFont(15f));

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        JPanel right = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        for (JButton button : new JButton[]{backButton, forwardButton, reloadButton, homeButton, bookmarkButton}) {
            button.setFont(button.getFont().deriveFont(Font.BOLD, 16f));
            button.setFocusable(false);
        }
        left.add(backButton);
        left.add(forwardButton);
        left.add(reloadButton);
        left.add(homeButton);
        right.add(goButton);
        right.add(bookmarkButton);

        JPanel bar = new JPanel(new BorderLayout(4, 0));
        bar.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        bar.add(left, BorderLayout.WEST);
        bar.add(addressField, BorderLayout.CENTER);
        bar.add(right, BorderLayout.EAST);
        return bar;
    }

    private JTabbedPane buildTabs() {
        HTMLEditorKit kit = new HTMLEditorKit();
        kit.getStyleSheet().addRule("body { font-family: SansSerif; font-size: 14pt; margin: 14px; }");
        pageView.setEditorKit(kit);
        pageView.setEditable(false);
        pageView.addHyperlinkListener(event -> {
            if (event.getEventType() == HyperlinkEvent.EventType.ACTIVATED) {
                String target = event.getURL() != null ? event.getURL().toString() : event.getDescription();
                navigate(target, true);
            }
        });

        nodeDetails.setEditable(false);
        nodeDetails.setLineWrap(true);
        nodeDetails.setWrapStyleWord(true);
        domTree.setCellRenderer(new DefaultTreeCellRenderer() {
            @Override
            public Component getTreeCellRendererComponent(JTree tree, Object value, boolean selected,
                                                          boolean expanded, boolean leaf, int row, boolean focus) {
                super.getTreeCellRendererComponent(tree, value, selected, expanded, leaf, row, focus);
                Object user = ((DefaultMutableTreeNode) value).getUserObject();
                if (user instanceof Node node) {
                    setText(NodeLabels.shortLabel(node));
                }
                setIcon(null);
                // Підпис «<html ...>» Swing інакше сприйняв би як розмітку й показав порожнім.
                putClientProperty("html.disable", Boolean.TRUE);
                return this;
            }
        });
        domTree.addTreeSelectionListener(event -> {
            Object selected = domTree.getLastSelectedPathComponent();
            if (selected instanceof DefaultMutableTreeNode treeNode && treeNode.getUserObject() instanceof Node node) {
                nodeDetails.setText(NodeLabels.details(node));
                nodeDetails.setCaretPosition(0);
            }
        });
        JSplitPane domSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,
                new JScrollPane(domTree), new JScrollPane(nodeDetails));
        domSplit.setResizeWeight(0.62);
        domSummary.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
        JPanel domPanel = new JPanel(new BorderLayout());
        domPanel.add(domSplit, BorderLayout.CENTER);
        domPanel.add(domSummary, BorderLayout.SOUTH);

        sourceArea.setEditable(false);
        sourceArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        JTable resourcesTable = new JTable(resourcesModel);
        int[] widths = {90, 135, 145, 290, 110, 95, 110, 125};
        for (int i = 0; i < widths.length; i++) {
            resourcesTable.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        }

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Сторінка", new JScrollPane(pageView));
        tabs.addTab("Структура HTML", domPanel);
        tabs.addTab("Код HTML", new JScrollPane(sourceArea));
        tabs.addTab("Ресурси", new JScrollPane(resourcesTable));
        return tabs;
    }

    private JPanel buildStatusBar() {
        JPanel bar = new JPanel(new BorderLayout());
        bar.setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 8));
        JLabel storageLabel = new JLabel("Сховище: " + storage.describe());
        storageLabel.setForeground(Color.GRAY);
        chainLabel.setForeground(Color.DARK_GRAY);
        // Два рядки: відповідь і джерело; під ними — робота ланцюжка обробників.
        JPanel lines = new JPanel(new GridLayout(2, 1));
        lines.add(statusLabel);
        lines.add(chainLabel);
        bar.add(lines, BorderLayout.CENTER);
        bar.add(storageLabel, BorderLayout.EAST);
        return bar;
    }

    private JMenuBar buildMenu() {
        JMenuBar bar = new JMenuBar();

        JMenu file = new JMenu("Файл");
        file.add(item("Вихід", null, this::shutdown));

        JMenu navigation = new JMenu("Навігація");
        navigation.add(item("Назад", KeyStroke.getKeyStroke(KeyEvent.VK_LEFT, KeyEvent.ALT_DOWN_MASK), this::goBack));
        navigation.add(item("Вперед", KeyStroke.getKeyStroke(KeyEvent.VK_RIGHT, KeyEvent.ALT_DOWN_MASK), this::goForward));
        navigation.add(item("Оновити", KeyStroke.getKeyStroke(KeyEvent.VK_F5, 0), this::reload));
        navigation.add(item("Стартова сторінка", null, () -> navigate(BrowserEngine.HOME_URL, true)));

        JMenu bookmarks = new JMenu("Закладки");
        bookmarks.add(item("Додати або прибрати поточну сторінку",
                KeyStroke.getKeyStroke(KeyEvent.VK_D, KeyEvent.CTRL_DOWN_MASK), this::toggleBookmark));
        bookmarks.add(item("Усі закладки…", null, () -> new BookmarksDialog(this, storage).setVisible(true)));

        JMenu history = new JMenu("Історія");
        history.add(item("Журнал відвідувань…",
                KeyStroke.getKeyStroke(KeyEvent.VK_H, KeyEvent.CTRL_DOWN_MASK),
                () -> new HistoryDialog(this, storage).setVisible(true)));

        JMenu p2p = new JMenu("P2P");
        p2p.add(item("Вузол і сусіди…", null, () -> new PeerDialog(this, peerNode, p2pLog).setVisible(true)));

        JMenu tools = new JMenu("Інструменти");
        demoItem.setSelected(demoServer.isRunning());
        demoItem.addActionListener(e -> toggleDemoServer());
        tools.add(demoItem);
        tools.add(item("Очистити кеш", null, () -> {
            storage.clearCache();
            JOptionPane.showMessageDialog(this, "Кеш очищено.");
        }));

        bar.add(file);
        bar.add(navigation);
        bar.add(bookmarks);
        bar.add(history);
        bar.add(p2p);
        bar.add(tools);
        return bar;
    }

    private static JMenuItem item(String text, KeyStroke accelerator, Runnable action) {
        JMenuItem menuItem = new JMenuItem(text);
        if (accelerator != null) {
            menuItem.setAccelerator(accelerator);
        }
        menuItem.addActionListener(e -> action.run());
        return menuItem;
    }

    // ---------------------------------------------------------------- навігація

    public void navigate(String input, boolean remember) {
        navigate(input, remember, false);
    }

    /**
     * Відкриває сторінку у фоновому потоці, щоб інтерфейс не завмирав.
     *
     * @param remember    чи додавати перехід у стек «Назад/Вперед»
     * @param forceReload true — завантажити сторінку з мережі в обхід кешу
     */
    public void navigate(String input, boolean remember, boolean forceReload) {
        int myGeneration = ++generation;
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        statusLabel.setForeground(Color.DARK_GRAY);
        statusLabel.setText("Завантаження: " + input);
        chainLabel.setText(" ");

        new SwingWorker<PageResult, Void>() {
            @Override
            protected PageResult doInBackground() {
                return engine.navigate(input, forceReload);
            }

            @Override
            protected void done() {
                if (myGeneration != generation) {
                    return; // користувач уже почав інший перехід
                }
                setCursor(Cursor.getDefaultCursor());
                try {
                    showPage(get(), remember);
                } catch (Exception e) {
                    Throwable cause = e.getCause() == null ? e : e.getCause();
                    statusLabel.setForeground(WARN_COLOR);
                    statusLabel.setText("Внутрішня помилка: " + cause);
                }
            }
        }.execute();
    }

    private void showPage(PageResult result, boolean remember) {
        current = result;
        if (remember) {
            session.visit(result.finalUrl());
        }
        addressField.setText(result.finalUrl());
        setTitle(result.title() + " — " + baseTitle);

        HTMLDocument document = (HTMLDocument) pageView.getEditorKit().createDefaultDocument();
        try {
            document.setBase(URI.create(result.finalUrl()).toURL());
        } catch (Exception ignored) {
            // about:home не має бази: відносні посилання там не використовуються
        }
        pageView.setDocument(document);

        // Два відвідувачі працюють над тим самим деревом: один готує розмітку, другий — модель дерева.
        Map<String, ImageResource> images = new HashMap<>();
        for (Resource resource : result.resources()) {
            if (resource instanceof ImageResource image && image.isOk() && !image.isInline()) {
                images.put(image.getUrl(), image);
            }
        }
        PageRenderVisitor renderer = new PageRenderVisitor(result.finalUrl(), images);
        result.document().accept(renderer);
        TreeBuilderVisitor treeBuilder = new TreeBuilderVisitor();
        result.document().accept(treeBuilder);

        try {
            pageView.setText(renderer.getHtml());
        } catch (RuntimeException e) {
            pageView.setText("<html><body><p>Сторінку не вдалося показати. "
                    + "Її код доступний на вкладці «Код HTML».</p></body></html>");
        }
        pageView.setCaretPosition(0);

        domTree.setModel(new DefaultTreeModel(treeBuilder.getRoot()));
        for (int row = 0; row < domTree.getRowCount() && row < 40; row++) {
            if (domTree.getPathForRow(row).getPathCount() <= 3) {
                domTree.expandRow(row);
            }
        }
        nodeDetails.setText("Виберіть вузол у дереві, щоб побачити його властивості.");
        domSummary.setText("Статистика документа — " + result.statistics().summary());

        sourceArea.setText(result.html());
        sourceArea.setCaretPosition(0);
        resourcesModel.setRowCount(0);
        for (Resource resource : result.resources()) {
            // Творець і клас продукту показують, хто і що створив за патерном Factory Method.
            String dimensions = resource instanceof ImageResource image ? image.dimensions() : "";
            resourcesModel.addRow(new Object[]{resource.getType().title(),
                    engine.creatorFor(resource.getType()).getClass().getSimpleName(),
                    resource.getClass().getSimpleName(), resource.getLabel(),
                    HttpStatus.describe(resource.getStatusCode()), resource.getSize(), dimensions,
                    resource.getStatusCode() == 0 ? "—" : resource.getSource().title()});
        }

        updateButtons();
        showStatus();
    }

    private void showStatus() {
        if (current == null) {
            return;
        }
        boolean ok = current.statusCode() >= 200 && current.statusCode() < 300;
        StringBuilder text = new StringBuilder();
        if (current.finalUrl().startsWith("about:")) {
            text.append("Вбудована сторінка браузера");
        } else {
            text.append("Відповідь: ").append(HttpStatus.describe(current.statusCode()));
            if (current.source() != Source.INTERNAL) {
                text.append("  ·  джерело: ").append(current.source().title());
            }
            long fromCache = current.resources().stream().filter(r -> r.getSource() == Source.CACHE).count();
            text.append("  ·  ресурсів: ").append(current.resources().size())
                    .append(" (з кешу: ").append(fromCache).append(")");
            text.append("  ·  ").append(current.durationMillis()).append(" мс");
        }
        statusLabel.setForeground(ok ? OK_COLOR : WARN_COLOR);
        statusLabel.setText(text.toString());
        chainLabel.setText(describeChain(current));
    }

    /**
     * Другий рядок стану: який обробник ланцюжка сформував сторінку, через які адреси пройшов перехід
     * і який клас сторінки помилки побудував документ шаблонним методом.
     */
    private static String describeChain(PageResult result) {
        if (result.handlerName().isEmpty()) {
            return (result.finalUrl().startsWith("about:")
                    ? "Ланцюжок обробників не викликався: вбудована сторінка"
                    : "Ланцюжок обробників не викликався: сервер не відповів") + describePage(result);
        }
        StringBuilder text = new StringBuilder("Обробник: ");
        int redirects = result.redirects().size();
        if (redirects > 0) {
            text.append("RedirectHandler ×").append(redirects).append(" → ");
        }
        text.append(result.handlerName());
        text.append(describePage(result));
        text.append("  ·  Шлях: ").append(shortPath(result.path()));
        if (redirects == 0) {
            text.append(" (без перенаправлень)");
        }
        return text.toString();
    }

    /** «  ·  Сторінка: NotFoundPage» — клас сторінки помилки (Template Method); порожньо, якщо сторінку віддав сервер. */
    private static String describePage(PageResult result) {
        return result.pageName().isEmpty() ? "" : "  ·  Сторінка: " + result.pageName();
    }

    /** «/chain → /old-page → /about»: адреси того самого сайту показуються без схеми й хоста. */
    private static String shortPath(List<String> path) {
        String origin = origin(path.get(0));
        List<String> parts = new ArrayList<>();
        for (String url : path) {
            String shown = url;
            if (origin != null && url.startsWith(origin)) {
                shown = url.substring(origin.length());
                shown = shown.isEmpty() ? "/" : shown;
            }
            parts.add(shown);
        }
        if (parts.size() > 6) {
            // Зациклене перенаправлення: показуємо початок і кінець шляху.
            int total = parts.size();
            parts = List.of(parts.get(0), parts.get(1), "… (усього " + total + " адрес) …",
                    parts.get(total - 2), parts.get(total - 1));
        }
        return String.join(" → ", parts);
    }

    private static String origin(String url) {
        try {
            URI uri = URI.create(url);
            return uri.getScheme() == null || uri.getRawAuthority() == null
                    ? null : uri.getScheme() + "://" + uri.getRawAuthority();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private void goBack() {
        if (session.canGoBack()) {
            navigate(session.back(), false);
        }
    }

    private void goForward() {
        if (session.canGoForward()) {
            navigate(session.forward(), false);
        }
    }

    private void reload() {
        if (session.current() != null) {
            navigate(session.current(), false, true);
        }
    }

    private void updateButtons() {
        backButton.setEnabled(session.canGoBack());
        forwardButton.setEnabled(session.canGoForward());
        reloadButton.setEnabled(session.current() != null);
        boolean bookmarked = current != null && storage.isBookmarked(current.finalUrl());
        bookmarkButton.setText(bookmarked ? "★" : "☆");
    }

    private void toggleBookmark() {
        if (current == null || current.finalUrl().startsWith("about:")) {
            return;
        }
        if (storage.isBookmarked(current.finalUrl())) {
            storage.removeBookmark(current.finalUrl());
        } else {
            storage.addBookmark(current.finalUrl(), current.title());
        }
        updateButtons();
    }

    private void toggleDemoServer() {
        try {
            if (demoServer.isRunning()) {
                demoServer.stop();
            } else {
                String answer = JOptionPane.showInputDialog(this, "Порт демо-сервера:", "8080");
                if (answer != null) {
                    int port = Integer.parseInt(answer.trim());
                    demoServer.start(port);
                    navigate("http://localhost:" + port + "/", true);
                }
            }
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "Не вдалося запустити демо-сервер: " + e.getMessage(),
                    "Помилка", JOptionPane.ERROR_MESSAGE);
        }
        demoItem.setSelected(demoServer.isRunning());
    }

    private void shutdown() {
        demoServer.stop();
        peerNode.close();
        storage.close();
        dispose();
        System.exit(0);
    }
}
