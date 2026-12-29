package ink.anh.api.monitoring;

import com.google.gson.Gson;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.logging.Logger;

import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.server.ServerLoadEvent;

public final class MonitoringManager implements Listener, AutoCloseable {
    private static final Gson JSON = new Gson();
    private final JavaPlugin owner;
    private final Logger log;
    private final UUID id;
    private final String configuredName;
    private final Map<String, Plugin> plugins = new ConcurrentSkipListMap<>();
    private boolean collected;

    record Component(String name, String version) {}
    record ServerInfo(UUID uuid, String name, int port, String motd,
                      String software, String minecraftVersion) {}
    record Report(int schemaVersion, UUID eventId, String event, String timestamp,
                  ServerInfo server, List<Component> plugins) {}

    public MonitoringManager(JavaPlugin owner) throws IOException {
        this.owner = owner;
        log = owner.getLogger();
        configuredName = readName(Path.of("server.properties"));
        Path dir = Files.createDirectories(owner.getDataFolder().toPath());
        id = installationId(dir.resolve("installation.uuid"));
    }

    // Keep only the optional display name. Never include the properties file in a report.
    static String readName(Path file) {
        try (var reader = Files.newBufferedReader(file)) {
            Properties properties = new Properties();
            properties.load(reader);
            return properties.getProperty("server-name", "").strip();
        } catch (IOException | IllegalArgumentException ignored) {
            return "";
        }
    }

    static UUID installationId(Path file) throws IOException {
        if (Files.notExists(file))
            Files.writeString(file, UUID.randomUUID().toString(), StandardOpenOption.CREATE_NEW);
        return UUID.fromString(Files.readString(file).trim());
    }

    public void register(Plugin plugin) {
        if (!collected) plugins.put(plugin.getName(), plugin);
    }

    static List<Component> inventory(Map<String, Plugin> plugins) {
        return plugins.values().stream().filter(Plugin::isEnabled)
            .map(p -> new Component(p.getName(), p.getDescription().getVersion())).toList();
    }

    public void start() {
        register(owner);
        owner.getServer().getPluginManager().registerEvents(this, owner);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onServerLoad(ServerLoadEvent event) {
        if (collected || event.getType() != ServerLoadEvent.LoadType.STARTUP) return;
        collected = true;
        var server = owner.getServer();
        String motd = server.getMotd();
        String name = configuredName.isBlank() ? motd : configuredName;
        var info = new ServerInfo(id, name, server.getPort(), motd, server.getName(),
            server.getBukkitVersion().split("-", 2)[0]);
        var report = new Report(1, UUID.randomUUID(), "startup", Instant.now().toString(),
            info, inventory(plugins));
        close();
        server.getScheduler().runTaskAsynchronously(owner, () -> send(report));
    }

    private void send(Report report) {
        try (var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build()) {
            var endpoint = RemoteConfigManager.resolve(client);
            if (endpoint.isEmpty()) return;
            var request = HttpRequest.newBuilder(endpoint.get()).timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(JSON.toJson(report))).build();
            int status = client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
            if (status < 200 || status >= 300) log.warning("Monitoring HTTP " + status);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException ex) {
            log.warning("Monitoring failed: " + ex.getMessage());
        }
    }

    @Override
    public void close() {
        HandlerList.unregisterAll(this);
        plugins.clear();
    }
}
