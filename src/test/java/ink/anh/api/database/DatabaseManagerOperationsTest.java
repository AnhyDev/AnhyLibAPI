package ink.anh.api.database;

import org.junit.Test;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

public class DatabaseManagerOperationsTest {
    private static Object primitive(Class<?> type) {
        if (type == boolean.class) return false;
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        return null;
    }

    private static Connection fakeConnection(AtomicBoolean closed,
                                             AtomicInteger commits,
                                             AtomicInteger rollbacks) {
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
            new Class<?>[] {Connection.class}, (proxy, method, args) -> {
                switch (method.getName()) {
                    case "getAutoCommit": return true;
                    case "close": closed.set(true); return null;
                    case "isClosed": return closed.get();
                    case "commit": commits.incrementAndGet(); return null;
                    case "rollback": rollbacks.incrementAndGet(); return null;
                    case "prepareStatement":
                        return Proxy.newProxyInstance(PreparedStatement.class.getClassLoader(),
                            new Class<?>[]{PreparedStatement.class}, (statement, stmtMethod, stmtArgs) -> {
                                switch (stmtMethod.getName()) {
                                    case "executeUpdate": return 1;
                                    case "executeQuery":
                                        AtomicBoolean first = new AtomicBoolean(true);
                                        return Proxy.newProxyInstance(ResultSet.class.getClassLoader(),
                                            new Class<?>[]{ResultSet.class}, (rs, rsMethod, rsArgs) -> {
                                                if (rsMethod.getName().equals("next")) return first.getAndSet(false);
                                                if (rsMethod.getName().equals("getInt")) return 42;
                                                return primitive(rsMethod.getReturnType());
                                            });
                                    default: return primitive(stmtMethod.getReturnType());
                                }
                            });
                    default: return primitive(method.getReturnType());
                }
            });
    }

    private static DatabaseManager manager(Connection shared) {
        return new DatabaseManager(null, null) {
            { this.connection = shared; }
            @Override public void initialize() {}
            @Override public Connection getConnection() { return shared; }
            @Override public String getTablePrefix() { return ""; }
        };
    }

    @Test
    public void sqlHelpersUseTheSameLegacyConnectionWithoutClosingIt() throws Exception {
        AtomicBoolean closed = new AtomicBoolean();
        AtomicInteger commits = new AtomicInteger(), rollbacks = new AtomicInteger();
        Connection connection = fakeConnection(closed, commits, rollbacks);
        DatabaseManager manager = manager(connection);
        assertEquals(1, manager.update("UPDATE anything SET value=?", 1));
        assertEquals(List.of(42), manager.query("SELECT value FROM anything", row -> row.getInt(1)));
        assertEquals(Integer.valueOf(1),
            manager.transaction(session -> session.update("UPDATE anything SET value=?", 2)));
        assertEquals(Integer.valueOf(1),
            manager.updateAsync("UPDATE anything SET value=?", 3).get(5, TimeUnit.SECONDS));
        assertEquals(1, commits.get());
        assertFalse("Calls must not close the manager's connection", closed.get());
        manager.shutdown();
        assertTrue(closed.get());
    }

    @Test
    public void transactionRollsBackWhenSqlFails() throws Exception {
        AtomicBoolean closed = new AtomicBoolean();
        AtomicInteger commits = new AtomicInteger(), rollbacks = new AtomicInteger();
        DatabaseManager manager = manager(fakeConnection(closed, commits, rollbacks));
        try {
            manager.transaction(session -> { throw new SQLException("failure"); });
            fail("Expected SQLException");
        } catch (SQLException expected) {
            assertEquals("failure", expected.getMessage());
        }
        assertEquals(0, commits.get());
        assertEquals(1, rollbacks.get());
        assertFalse(closed.get());
        manager.shutdown();
    }
}
