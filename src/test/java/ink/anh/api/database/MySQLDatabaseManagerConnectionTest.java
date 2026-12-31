package ink.anh.api.database;

import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.sql.Connection;

import static org.junit.Assert.*;

/**
 * Guard against reintroducing a connection field that hides
 * DatabaseManager.connection and prevents the base closeConnection()
 * implementation from closing the live MySQL connection.
 */
public class MySQLDatabaseManagerConnectionTest {

    @Test
    public void mysqlManagerMustUseInheritedConnectionField() throws Exception {
        Field inherited = DatabaseManager.class.getDeclaredField("connection");
        assertEquals(Connection.class, inherited.getType());

        for (Field field : MySQLDatabaseManager.class.getDeclaredFields()) {
            assertNotEquals("MySQLDatabaseManager must not hide DatabaseManager.connection",
                "connection", field.getName());
        }
    }

    @Test
    public void publicConnectionMethodsKeepTheirSignatures() throws Exception {
        Method getConnection = MySQLDatabaseManager.class.getMethod("getConnection");
        Method closeConnection = MySQLDatabaseManager.class.getMethod("closeConnection");
        assertEquals(Connection.class, getConnection.getReturnType());
        assertEquals(void.class, closeConnection.getReturnType());
    }
}
