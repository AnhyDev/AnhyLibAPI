package ink.anh.api.database;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;

/** A borrowed connection, valid only inside its callback on the calling thread. */
public final class SqlSession {
    private final Thread owner = Thread.currentThread();
    private Connection connection;

    SqlSession(Connection connection) {
        this.connection = connection;
    }

    void invalidate() {
        connection = null;
    }

    @FunctionalInterface
    public interface RowMapper<T> {
        T map(ResultSet row) throws SQLException;
    }

    public int update(String sql, Object... params) throws SQLException {
        try (var statement = prepare(sql)) {
            bind(statement, params);
            return statement.executeUpdate();
        }
    }

    public <T> List<T> query(String sql, RowMapper<T> mapper, Object... params) throws SQLException {
        try (var statement = prepare(sql)) {
            bind(statement, params);
            try (var rows = statement.executeQuery()) {
                List<T> result = new ArrayList<>();
                while (rows.next()) result.add(mapper.map(rows));
                return result;
            }
        }
    }

    private PreparedStatement prepare(String sql) throws SQLException {
        if (owner != Thread.currentThread() || connection == null) {
            throw new IllegalStateException("SQL session outside its callback");
        }
        return connection.prepareStatement(sql);
    }

    private static void bind(PreparedStatement statement, Object[] params) throws SQLException {
        for (int i = 0; i < params.length; i++) statement.setObject(i + 1, params[i]);
    }
}
