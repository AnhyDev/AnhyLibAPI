package ink.anh.api.database;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

import static org.junit.Assert.*;

public class LegacyTransactionTest {
    private final List<String> calls = new ArrayList<>();

    private Connection connection(boolean autoCommit) {
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
            new Class<?>[]{Connection.class}, (proxy, method, args) -> {
                switch (method.getName()) {
                    case "getAutoCommit": return autoCommit;
                    case "setAutoCommit": calls.add("auto=" + args[0]); return null;
                    case "setSavepoint":
                        calls.add("savepoint");
                        return new Savepoint() {
                            public int getSavepointId() { return 1; }
                            public String getSavepointName() { return "nested"; }
                        };
                    default: calls.add(method.getName()); return null;
                }
            });
    }

    @Test
    public void sharedConnectionSurvivesCommitAndRollback() throws Exception {
        Connection connection = connection(true);
        AbstractTable.runTransaction(connection, c -> assertSame(connection, c));
        assertThrows(SQLException.class, () -> AbstractTable.runTransaction(connection,
            c -> { throw new SQLException(); }));
        assertThrows(IllegalArgumentException.class, () -> AbstractTable.runTransaction(connection,
            c -> { throw new IllegalArgumentException(); }));
        assertEquals(List.of("auto=false", "commit", "auto=true",
            "auto=false", "rollback", "auto=true", "auto=false", "rollback", "auto=true"), calls);
    }

    @Test
    public void outerTransactionIsNotCommitted() throws Exception {
        AbstractTable.runTransaction(connection(false), c -> {});
        assertEquals(List.of("savepoint", "releaseSavepoint"), calls);
    }
}
