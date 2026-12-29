package ink.anh.api.monitoring;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.Optional;
import java.util.logging.Logger;

final class RemoteConfigManager {
    private static final URI SERVICES = URI.create(
        "https://raw.githubusercontent.com/AnhyDev/AnhyLibAPI/main/remote/services.json");

    static Optional<URI> parse(String json) {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        if (!"1".equals(root.get("schemaVersion").toString()))
            throw new IllegalArgumentException("Unsupported services schema");
        JsonObject config = root.getAsJsonObject("monitoring");
        if (!config.getAsJsonPrimitive("enabled").isBoolean())
            throw new IllegalArgumentException("Invalid monitoring switch");
        if (!config.get("enabled").getAsBoolean()) return Optional.empty();

        URI uri = URI.create(config.get("endpoint").getAsString());
        if (!"https".equalsIgnoreCase(uri.getScheme())
                || !"assets.anhy.dev".equalsIgnoreCase(uri.getHost())
                || uri.getRawUserInfo() != null || uri.getPort() != -1
                || uri.getRawQuery() != null || uri.getRawFragment() != null
                || !uri.getRawPath().matches("/minecraft/monitoring/[A-Za-z0-9_-]+([.]php)?"))
            throw new IllegalArgumentException("Untrusted monitoring endpoint");
        return Optional.of(uri);
    }

    static Optional<URI> resolve(HttpClient client, Path cache, Logger log) throws InterruptedException {
        try {
            var request = HttpRequest.newBuilder(SERVICES).timeout(Duration.ofSeconds(5)).build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) throw new IOException("Services HTTP " + response.statusCode());
            var result = parse(response.body());
            try {
                Path tmp = cache.resolveSibling("services.tmp");
                Files.writeString(tmp, response.body());
                Files.move(tmp, cache, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException ex) {
                log.warning("Cannot update services cache: " + ex.getMessage());
            }
            return result;
        } catch (IOException | RuntimeException ex) {
            log.warning("Remote services unavailable. Checking local cache.");
            try {
                long age = System.currentTimeMillis() - Files.getLastModifiedTime(cache).toMillis();
                if (age >= 0 && age < Duration.ofDays(7).toMillis())
                    return parse(Files.readString(cache));
            } catch (IOException | RuntimeException ignored) {
                // Missing or invalid cache: built-in default is off.
            }
            return Optional.empty();
        }
    }
}
