package ua.kpi.browser.data;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

/** Репозиторій ресурсів відвіданих сторінок. */
public class SqliteResourceRepository extends SqliteRepository<ResourceInfo> implements ResourceRepository {

    public SqliteResourceRepository(Connection connection) {
        super(connection, "resources", "id");
    }

    @Override
    protected String insertSql() {
        return "INSERT INTO resources (history_id, url, type, status_code, size) VALUES (?, ?, ?, ?, ?)";
    }

    @Override
    protected String updateSql() {
        return "UPDATE resources SET history_id = ?, url = ?, type = ?, status_code = ?, size = ? WHERE id = ?";
    }

    @Override
    protected int bind(PreparedStatement ps, ResourceInfo r) throws SQLException {
        ps.setLong(1, r.getHistoryId());
        ps.setString(2, r.getUrl());
        ps.setString(3, r.getType().name());
        ps.setInt(4, r.getStatusCode());
        ps.setLong(5, r.getSize());
        return 5;
    }

    @Override
    protected ResourceInfo map(ResultSet rs) throws SQLException {
        return new ResourceInfo(rs.getLong("id"), rs.getLong("history_id"), rs.getString("url"),
                ResourceType.valueOf(rs.getString("type")), rs.getInt("status_code"), rs.getLong("size"));
    }

    @Override
    public List<ResourceInfo> findByHistoryId(long historyId) {
        return query("SELECT * FROM resources WHERE history_id = ? ORDER BY id", historyId);
    }
}
