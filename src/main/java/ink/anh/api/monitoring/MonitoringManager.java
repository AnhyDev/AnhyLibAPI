package ink.anh.api.monitoring;

import com.google.gson.Gson;
import java.io.IOException;
import java.net.URI;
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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Logger;

import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

public final class MonitoringManager implements AutoCloseable {
    private static final Gson JSON = new Gson();
    private final JavaPlugin owner;
    private final Logger log;
    private final UUID id;
    private final String configuredName;
    private final Path cache;
    private final Map<String, Plugin> plugins = new ConcurrentSkipListMap<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(
        Thread.ofPlatform().daemon().name("AnhyLibAPI-monitoring").factory());
    private final HttpClient client = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NEVER).build();
    private URI endpoint; // Accessed only by the serial worker.
    private BukkitTask timer;
    private boolean started;
    private Report last;

    record Component(String name, String version) {}
    record ServerInfo(UUID uuid, String name, int port, String motd,
                      String software, String minecraftVersion, String javaVersion,
                      int online, int maxPlayers) {}
    record Report(int schemaVersion, UUID eventId, String event, String timestamp,
                  ServerInfo server, List<Component> plugins) {}

    public MonitoringManager(JavaPlugin owner) throws IOException {
        this.owner = owner;
        log = owner.getLogger();
        configuredName = readName(Path.of("server.properties"));
        Path dir = Files.createDirectories(owner.getDataFolder().toPath());
        id = installationId(dir.resolve("installation.uuid"));
        cache = dir.resolve("services-cache.json");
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
        plugins.put(plugin.getName(), plugin);
    }

    static List<Component> inventory(Map<String, Plugin> plugins) {
        return plugins.values().stream().filter(Plugin::isEnabled)
            .map(p -> new Component(p.getName(), p.getDescription().getVersion())).toList();
    }

    public void start() {
        register(owner);
        worker.execute(() -> {
            try {
                endpoint = RemoteConfigManager.resolve(client, cache, log).orElse(null);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        });
        timer = owner.getServer().getScheduler().runTaskTimer(owner, this::snapshot, 600L, 36000L);
    }

    // Bukkit state must only be sampled on the server thread.
    private void snapshot() {
        var server = owner.getServer();
        // Bukkit exposes the effective values, including command-line port overrides.
        String motd = server.getMotd();
        String name = configuredName.isBlank() ? motd : configuredName;
        ServerInfo info = new ServerInfo(id, name, server.getPort(), motd, server.getName(),
            server.getBukkitVersion().split("-", 2)[0], System.getProperty("java.version"),
            server.getOnlinePlayers().size(), server.getMaxPlayers());
        submit(started ? "heartbeat" : "startup", info, inventory(plugins));
        started = true;
    }

    private void submit(String event, ServerInfo info, List<Component> active) {
        Report report = new Report(1, UUID.randomUUID(), event, Instant.now().toString(), info, active);
        last = report;
        worker.execute(() -> {
            if (endpoint != null) send(report);
        });
    }

    private void send(Report report) {
        var request = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(5))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(JSON.toJson(report))).build();
        try {
            int status = client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
            if (status < 200 || status >= 300) log.warning("Monitoring HTTP " + status);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (IOException ex) {
            log.warning("Monitoring failed: " + ex.getMessage());
        }
    }

    @Override
    public void close() {
        if (timer != null) timer.cancel();
        // Dependencies may already be disabled. Retain the last running inventory.
        if (last != null) submit("shutdown", last.server(), last.plugins());
        worker.execute(client::shutdown);
        worker.shutdown();
        plugins.clear();
    }
}
