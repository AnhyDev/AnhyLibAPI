# Public Minecraft monitoring

Monitoring starts automatically. The library looks up the service on GitHub and sends public reports when the remote service is enabled. No library config.yml is created or read.

The optional server-name comes from server.properties in the working directory. If absent or blank, the display name uses the running server MOTD. Bukkit provides the effective game port, MOTD, player counts, software and version. Only registered plugin names and versions are included. The receiver can observe the request IP. Neither the bind address nor the request IP reliably identifies a public game address behind NAT or proxies.

The library registers itself and accepts registrations through the existing LibraryManager constructor or PluginReporter. It reports only active registrations, once per plugin name. It never enumerates installed plugins. A plugin using only static helpers must register explicitly. Delete installation.uuid on a stopped clone to give it a new ID. Keep it when moving a server.

## Deployment

Deploy the receiver first. Then publish remote/services.json on the public main branch of AnhyDev/AnhyLibAPI. Set schemaVersion to 1, monitoring.enabled to true and monitoring.endpoint to the deployed HTTPS URL, for example `https://assets.anhy.dev/minecraft/monitoring/report.php`. The committed remote switch is off. A temporary branch alone cannot activate it.

The library reads services once per startup. Only direct HTTPS requests to assets.anhy.dev under /minecraft/monitoring/ with a single simple filename are allowed. An invalid or unavailable configuration falls back to the last validated cache for up to seven days, then disables reporting. A valid disabled configuration supersedes the cache. Restart to pick up changes.

## Receiver contract

Accept JSON POST and return HTTP 2xx. Example with illustrative values

```json
{
  "schemaVersion": 1,
  "eventId": "c5692052-ba21-454e-9c67-fa7cd8859ee6",
  "event": "startup",
  "timestamp": "2026-12-29T18:00:00Z",
  "server": {
    "uuid": "550e8400-e29b-41d4-a716-446655440000",
    "name": "Example",
    "port": 25565,
    "motd": "Welcome to Example",
    "software": "Paper",
    "minecraftVersion": "1.21.11",
    "javaVersion": "21.0.8",
    "online": 4,
    "maxPlayers": 100
  },
  "plugins": [{"name":"AnhyLibAPI","version":"1.7.2"},{"name":"Example","version":"1.0"}]
}
```

Startup is scheduled after 600 ticks, then heartbeat every 36000 ticks (30 minutes at 20 TPS). Shutdown is best effort after the first snapshot and reuses the last inventory and counts. Mark the server offline on shutdown or after missed heartbeats. A short run under 600 ticks sends nothing.

Treat incoming values as unverified. Validate and escape display fields, rate limit, deduplicate eventId and use server.uuid for continuity only. A UUID does not prove ownership. Use receipt time for freshness. No player identifiers are submitted.
