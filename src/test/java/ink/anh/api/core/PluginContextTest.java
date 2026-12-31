package ink.anh.api.core;

import org.bukkit.plugin.Plugin;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

public class PluginContextTest {
    private static Plugin plugin() {
        return (Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(),
            new Class<?>[]{Plugin.class}, (proxy, method, args) -> {
                if (method.getName().equals("getName")) return "Example";
                if (method.getName().equals("isEnabled")) return true;
                return null;
            });
    }

    private static LibraryModule module(String id, List<String> calls) {
        return new LibraryModule() {
            public String id() { return id; }
            public void start(PluginContext context) { calls.add("start:" + id); }
            public void stop() { calls.add("stop:" + id); }
        };
    }

    @Test
    public void startsInRegistrationOrderAndStopsInReverseOrder() {
        List<String> calls = new ArrayList<>();
        PluginContext context = new PluginContext(plugin());
        context.registerModule(module("a", calls));
        context.registerModule(module("b", calls));
        context.start();
        assertTrue(context.isStarted());
        context.close();
        assertEquals(List.of("start:a", "start:b", "stop:b", "stop:a"), calls);
        context.close(); // idempotent
        assertEquals(4, calls.size());
    }

    @Test(expected = IllegalArgumentException.class)
    public void duplicateModuleIdsAreRejected() {
        PluginContext context = new PluginContext(plugin());
        context.registerModule(module("same", new ArrayList<>()));
        context.registerModule(module("same", new ArrayList<>()));
    }

    @Test
    public void failureRollsBackStartedModulesAndClosesServices() {
        List<String> calls = new ArrayList<>();
        PluginContext context = new PluginContext(plugin());
        context.registerModule(module("a", calls));
        context.registerModule(new LibraryModule() {
            public String id() { return "broken"; }
            public void start(PluginContext ignored) { throw new IllegalStateException("boom"); }
            public void stop() { calls.add("stop:broken"); }
        });
        try {
            context.start();
            fail("Expected startup failure");
        } catch (IllegalStateException expected) {
            assertEquals("boom", expected.getMessage());
        }
        assertEquals(List.of("start:a", "stop:a"), calls);
        assertTrue(context.isClosed());
    }

    @Test
    public void stopFailureDoesNotPreventOtherModulesFromStopping() {
        List<String> calls = new ArrayList<>();
        PluginContext context = new PluginContext(plugin());
        context.registerModule(new LibraryModule() {
            public String id() { return "broken"; }
            public void start(PluginContext ignored) {}
            public void stop() { calls.add("stop:broken"); throw new IllegalStateException("stop failed"); }
        });
        context.registerModule(module("healthy", calls));
        context.start();
        try {
            context.close();
            fail("Expected stop failure");
        } catch (IllegalStateException expected) {
            assertEquals("stop failed", expected.getMessage());
        }
        assertEquals(List.of("start:healthy", "stop:healthy", "stop:broken"), calls);
        assertTrue(context.isClosed());
    }
}
