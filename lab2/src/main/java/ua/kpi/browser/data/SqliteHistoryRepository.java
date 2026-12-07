package ua.kpi.browser.data;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;

public class SqliteHistoryRepository extends SqliteRepository<HistoryEntry> implements HistoryRepository {
    public SqliteHistoryRepository(Connection connection) {
        super(connection, "history", "visited_at DESC, id DESC");
    }

    @Override
    protected String insertSql() {
        return "INSERT INTO history (url, title, status_code, visited_at) VALUES (?, ?, ?, ?)";
    }

    @Override
    protected String updateSql() {
        return "UPDATE history SET url = ?, title = ?, status_code = ?, visited_at = ? WHERE id = ?";
    }

    @Override
    protected int bind(PreparedStatement ps, HistoryEntry e) throws SQLException {
        ps.setString(1, e.getUrl());
        ps.setString(2, e.getTitle());
        ps.setInt(3, e.getStatusCode());
        ps.setString(4, e.getVisitedAt().toString());
        return 4;
    }

    @Override
    protected HistoryEntry map(ResultSet rs) throws SQLException {
        return new HistoryEntry(rs.getLong("id"), rs.getString("url"), rs.getString("title"),
                rs.getInt("status_code"), LocalDateTime.parse(rs.getString("visited_at")));
    }

    @Override
    public List<HistoryEntry> search(String text) {
        String pattern = "%" + text + "%";
        return query("SELECT * FROM history WHERE url LIKE ? OR title LIKE ? ORDER BY visited_at DESC, id DESC",
                pattern, pattern);
    }

    @Override
    public void clear() {
        update("DELETE FROM history");
    }
}
