package ua.kpi.browser.data;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Базова реалізація репозиторію поверх JDBC. Нащадки описують лише
 * SQL-запити своєї таблиці та відображення рядка на об'єкт.
 */
public abstract class SqliteRepository<T extends Identifiable> implements Repository<T> {
    protected final Connection connection;
    private final String table;
    private final String orderBy;
    protected SqliteRepository(Connection connection, String table, String orderBy) {
        this.connection = connection;
        this.table = table;
        this.orderBy = orderBy;
    }
    /** INSERT з параметрами в тому ж порядку, що й у {@link #bind}. */
    protected abstract String insertSql();
    /** UPDATE з параметрами в порядку {@link #bind} та id останнім параметром. */
    protected abstract String updateSql();
    /** Заповнює параметри запиту полями сутності, повертає кількість параметрів. */
    protected abstract int bind(PreparedStatement ps, T entity) throws SQLException;
    protected abstract T map(ResultSet rs) throws SQLException;

    @Override
    public T save(T entity) {
        try {
            if (entity.getId() == null) {
                try (PreparedStatement ps = connection.prepareStatement(insertSql(), Statement.RETURN_GENERATED_KEYS)) {
                    bind(ps, entity);
                    ps.executeUpdate();
                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        if (keys.next()) {
                            entity.setId(keys.getLong(1));
                        }
                    }
                }
            } else {
                try (PreparedStatement ps = connection.prepareStatement(updateSql())) {
                    int count = bind(ps, entity);
                    ps.setLong(count + 1, entity.getId());
                    ps.executeUpdate();
                }
            }
            return entity;
        } catch (SQLException e) {
            throw new DataAccessException("Помилка збереження в таблицю " + table, e);
        }
    }

    @Override
    public Optional<T> findById(long id) {
        return query("SELECT * FROM " + table + " WHERE id = ?", id).stream().findFirst();
    }

    @Override
    public List<T> findAll() {
        return query("SELECT * FROM " + table + " ORDER BY " + orderBy);
    }

    @Override
    public void delete(long id) {
        update("DELETE FROM " + table + " WHERE id = ?", id);
    }
    /** Виконує SELECT і перетворює кожен рядок результату на сутність. */
    protected List<T> query(String sql, Object... params) {
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
            List<T> result = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(map(rs));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DataAccessException("Помилка читання з таблиці " + table, e);
        }
    }
    /** Виконує INSERT/UPDATE/DELETE з параметрами. */
    protected void update(String sql, Object... params) {
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DataAccessException("Помилка зміни таблиці " + table, e);
        }
    }
}
