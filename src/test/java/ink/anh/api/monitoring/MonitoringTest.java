package ink.anh.api.monitoring;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginDescriptionFile;
import org.junit.Test;
import static org.junit.Assert.*;

public class MonitoringTest {
    private static Plugin plugin(String name, boolean enabled) {
        return (Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(), new Class<?>[]{Plugin.class},
            (proxy, method, args) -> switch (method.getName()) {
                case "getName" -> name;
                case "isEnabled" -> enabled;
                case "getDescription" -> new PluginDescriptionFile(name, "1", "example.Main");
                default -> throw new AssertionError(method);
            });
    }

    @Test public void onlyActiveRegistrations() {
        var result = MonitoringManager.inventory(Map.of("Live", plugin("Live", true),
            "Disabled", plugin("Disabled", false)));
        assertEquals(List.of(new MonitoringManager.Component("Live", "1")), result);
    }

    @Test public void optionalServerName() throws Exception {
        var file = Files.createTempFile("server", ".properties");
        try {
            Files.writeString(file, "server-ip=\nserver-port=25565\n");
            assertEquals("", MonitoringManager.readName(file));
            Files.writeString(file, "server-name= Мій сервер  \nrcon.password=ignored\n");
            assertEquals("Мій сервер", MonitoringManager.readName(file));
        } finally {
            Files.deleteIfExists(file);
        }
        assertEquals("", MonitoringManager.readName(file));
    }

    @Test public void stableId() throws Exception {
        var dir = Files.createTempDirectory("anhy");
        var file = dir.resolve("installation.uuid");
        try {
            assertEquals(MonitoringManager.installationId(file), MonitoringManager.installationId(file));
        } finally {
            Files.deleteIfExists(file);
            Files.delete(dir);
        }
    }

    @Test public void servicePolicy() {
        String valid = """
            {"schemaVersion":1,"monitoring":{"enabled":true,
            "endpoint":"https://assets.anhy.dev/minecraft/monitoring/report.php"}}
            """;
        assertTrue(RemoteConfigManager.parse(valid).isPresent());
        assertTrue(RemoteConfigManager.parse(valid.replace("true", "false")).isEmpty());
        for (String invalid : List.of(valid.replace("https", "http"),
                valid.replace("anhy.dev", "anhy.dev.example.org"),
                valid.replace("report", "../report"), valid.replace("1", "2"))) {
            assertThrows(IllegalArgumentException.class, () -> RemoteConfigManager.parse(invalid));
        }
    }
}
