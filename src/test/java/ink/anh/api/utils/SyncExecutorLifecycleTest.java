package ink.anh.api.utils;

import org.bukkit.plugin.Plugin;
import org.junit.After;
import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;

import static org.junit.Assert.*;

public class SyncExecutorLifecycleTest {

    private static Plugin plugin() {
        return (Plugin) Proxy.newProxyInstance(
            Plugin.class.getClassLoader(),
            new Class<?>[] {Plugin.class},
            (proxy, method, args) -> null
        );
    }

    private static Plugin configuredPlugin() throws Exception {
        Field field = SyncExecutor.class.getDeclaredField("plugin");
        field.setAccessible(true);
        return (Plugin) field.get(null);
    }

    @After
    public void cleanup() {
        SyncExecutor.shutdown();
    }

    @Test
    public void shutdownReleasesPluginAndAllowsInitializationAgain() throws Exception {
        Plugin first = plugin();
        Plugin second = plugin();

        SyncExecutor.shutdown();
        SyncExecutor.init(first);
        assertSame(first, configuredPlugin());

        SyncExecutor.shutdown();
        assertNull(configuredPlugin());

        SyncExecutor.init(second);
        assertSame(second, configuredPlugin());
    }
}
