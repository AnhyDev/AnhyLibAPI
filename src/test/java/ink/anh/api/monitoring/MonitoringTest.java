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

    @Test public void usesConfiguredEndpoint() {
        String url = "https://example.org:8443/new/path?version=2";
        String config = """
            {"monitoring":{"enabled":true,"endpoint":"%s"}}
            """.formatted(url);
        assertEquals(url, RemoteConfigManager.parse(config).orElseThrow().toString());
        assertTrue(RemoteConfigManager.parse(config.replace("true", "false")).isEmpty());
    }

    @Test public void startupFields() {
        var info = new MonitoringManager.ServerInfo(java.util.UUID.randomUUID(),
            "Test", 25565, "Welcome", "Paper", "1.21.11");
        assertEquals(java.util.Set.of("uuid", "name", "port", "motd", "software", "minecraftVersion"),
            new com.google.gson.Gson().toJsonTree(info).getAsJsonObject().keySet());
    }
}
