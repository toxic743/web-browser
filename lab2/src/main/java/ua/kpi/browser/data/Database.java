package ua.kpi.browser.data;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

/** З'єднання з базою даних SQLite та створення її структури. */
public class Database implements AutoCloseable {
    private final Connection connection;
    public Database(String fileName) {
        try {
            Class.forName("org.sqlite.JDBC");
            connection = DriverManager.getConnection("jdbc:sqlite:" + fileName);
            try (Statement st = connection.createStatement()) {
                st.execute("PRAGMA foreign_keys = ON");
            }
            createSchema();
        } catch (ClassNotFoundException e) {
            throw new DataAccessException("Драйвер SQLite (sqlite-jdbc) не знайдено в classpath", e);
        } catch (SQLException | IOException e) {
            throw new DataAccessException("Не вдалося відкрити базу даних " + fileName, e);
        }
    }
    /** Виконує сценарій schema.sql: таблиці створюються лише за їх відсутності. */
    private void createSchema() throws SQLException, IOException {
        String script;
        try (InputStream in = Database.class.getResourceAsStream("/schema.sql")) {
            if (in == null) {
                throw new IOException("Ресурс schema.sql не знайдено");
            }
            script = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        try (Statement st = connection.createStatement()) {
            for (String sql : script.split(";")) {
                if (!sql.isBlank()) {
                    st.execute(sql);
                }
            }
        }
    }

    public Connection getConnection() {
        return connection;
    }

    @Override
    public void close() {
        try {
            connection.close();
        } catch (SQLException ignored) {
            // з'єднання вже закрите
        }
    }
}
