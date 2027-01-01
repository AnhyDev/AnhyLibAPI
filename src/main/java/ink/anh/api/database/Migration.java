package ink.anh.api.database;

import java.sql.SQLException;
import java.util.Objects;

/** A stable, positive schema version and its forward-only change. */
public record Migration(int version, String name, Change change) {
    public Migration {
        if (version < 1 || (name == null || name.isBlank()) || name.length() > 160) {
            throw new IllegalArgumentException("Invalid migration version or name");
        }
        Objects.requireNonNull(change);
    }

    @FunctionalInterface
    public interface Change {
        void apply(SqlSession session) throws SQLException;
    }
}
