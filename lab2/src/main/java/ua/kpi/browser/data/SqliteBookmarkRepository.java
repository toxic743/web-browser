package ua.kpi.browser.data;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.Optional;

public class SqliteBookmarkRepository extends SqliteRepository<Bookmark> implements BookmarkRepository {
    public SqliteBookmarkRepository(Connection connection) {
        super(connection, "bookmarks", "title");
    }

    @Override
    protected String insertSql() {
        return "INSERT INTO bookmarks (title, url, created_at) VALUES (?, ?, ?)";
    }

    @Override
    protected String updateSql() {
        return "UPDATE bookmarks SET title = ?, url = ?, created_at = ? WHERE id = ?";
    }

    @Override
    protected int bind(PreparedStatement ps, Bookmark b) throws SQLException {
        ps.setString(1, b.getTitle());
        ps.setString(2, b.getUrl());
        ps.setString(3, b.getCreatedAt().toString());
        return 3;
    }

    @Override
    protected Bookmark map(ResultSet rs) throws SQLException {
        return new Bookmark(rs.getLong("id"), rs.getString("title"), rs.getString("url"),
                LocalDateTime.parse(rs.getString("created_at")));
    }

    @Override
    public Optional<Bookmark> findByUrl(String url) {
        return query("SELECT * FROM bookmarks WHERE url = ?", url).stream().findFirst();
    }
}
