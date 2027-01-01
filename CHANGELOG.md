# Changelog

This log starts at v1.7.1. Earlier snapshots are available in the [tag history](https://github.com/AnhyDev/AnhyLibAPI/tags).

## Unreleased — 1.7.2

[Compare with v1.7.1](https://github.com/AnhyDev/AnhyLibAPI/compare/v1.7.1...main)

- Extend the existing [database module](docs/database.md) with SQL helpers, async operations, transactions and opt-in migrations; no parallel connection pool.
- Retain shared legacy connections after transactions, close custom per-operation connections, and track SQLite reconnections.
- Make connection initialization idempotent; serialize managed operations and migrations, and cancel queued writes on close/reload/shutdown. Add real SQLite JDBC regression coverage for legacy transactions, rollback, migration history and shutdown.
- Register participating plugins through `LibraryManager` or `PluginReporter` and collect their names and versions in a single startup snapshot.
- Look up the reporting service asynchronously at full Bukkit startup. Skip reporting when the service is disabled or the lookup fails. See [Monitoring](MONITORING.md) for the payload and operational details.
- Document server installation, dependency scopes, example plugins and the download counts for each project.

## [v1.7.1](https://github.com/AnhyDev/AnhyLibAPI/tree/v1.7.1) — 2025-01-25

Published on [SpigotMC](https://www.spigotmc.org/resources/anhylibapi.113995/). This is the tagged version used in the Maven and Gradle examples.
