package ink.anh.api.monitoring;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;

final class RemoteConfigManager {
    private static final URI SERVICES = URI.create(
        "https://raw.githubusercontent.com/AnhyDev/AnhyLibAPI/main/remote/services.json");

    static Optional<URI> parse(String json) {
        JsonObject config = JsonParser.parseString(json).getAsJsonObject().getAsJsonObject("monitoring");
        if (!config.get("enabled").getAsBoolean()) return Optional.empty();
        return Optional.of(URI.create(config.get("endpoint").getAsString()));
    }

    static Optional<URI> resolve(HttpClient client) throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(SERVICES).timeout(Duration.ofSeconds(5)).build();
        var response = client.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) throw new IOException("Services HTTP " + response.statusCode());
        return parse(response.body());
    }
}
