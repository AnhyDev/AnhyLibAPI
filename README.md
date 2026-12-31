# AnhyLibAPI

[![License: MIT](https://img.shields.io/badge/license-MIT-16825d)](LICENSE)
[![Java 21](https://img.shields.io/badge/Java-21-24588a)](pom.xml)
[![JitPack](https://jitpack.io/v/AnhyDev/AnhyLibAPI.svg)](https://jitpack.io/#AnhyDev/AnhyLibAPI)

AnhyLibAPI is a shared Java library that runs as a plugin on Spigot, Paper and Purpur servers. It lets plugins share a player's language preferences, store persistent data, work with item NBT and deliver localized messages.

[Documentation](https://mc.anhy.dev/?doc=anhylibapi) · [Download](https://modrinth.com/plugin/anhylibapi) · [Changelog](CHANGELOG.md) · [Contributing](CONTRIBUTING.md) · [Security](SECURITY.md)

## Install on a server

1. Check the Minecraft versions listed for the [build you plan to install](https://modrinth.com/plugin/anhylibapi/versions). Use Java 21 for the builds described here.
2. Stop the server. Put a compatible **ProtocolLib 5.0.0 or later** and the **AnhyLibAPI** JAR in `plugins/`.
3. Add the plugins that depend on AnhyLibAPI. Start the server and check the console for dependency errors. Run `/plugins` to confirm that AnhyLibAPI is enabled.

**Startup reporting in 1.7.2:** On a full startup, the development build checks [remote configuration](remote/services.json). When enabled, it sends one report containing an installation UUID, server details including the MOTD and port, and registered plugin names and versions. The receiver can see the request IP. Review the [report format and triggers](MONITORING.md) before deploying this build.

## Ecosystem

AnhyLingo, AnhyShop, AnhyFamily and AnhyRepo each declare AnhyLibAPI as a required dependency. Together they account for **7,510 downloads**, in addition to **3,403 downloads** of the library.

| Project | Purpose | CurseForge | Modrinth | SpigotMC | Hangar | Total |
|---|---|---:|---:|---:|---:|---:|
| [AnhyLibAPI](https://mc.anhy.dev/?doc=anhylibapi) | Shared API | [1774](https://www.curseforge.com/minecraft/bukkit-plugins/anhylibapi) | [1007](https://modrinth.com/plugin/anhylibapi) | [531](https://www.spigotmc.org/resources/anhylibapi.113995/) | [91](https://hangar.papermc.io/Anhydrite/AnhyLibAPI/) | **3403** |
| [AnhyLingo](https://mc.anhy.dev/?doc=anhylingo) | Multilingual messages | [1308](https://www.curseforge.com/minecraft/bukkit-plugins/anhylingo) | [670](https://modrinth.com/plugin/anhylingo) | [734](https://www.spigotmc.org/resources/anhylingo.113833/) | [51](https://hangar.papermc.io/Anhydrite/AnhyLingo/) | **2763** |
| [AnhyShop](https://mc.anhy.dev/?doc=anhyshop) | Merchant trading | [1244](https://www.curseforge.com/minecraft/bukkit-plugins/anhyshop) | [838](https://modrinth.com/plugin/anhyshop) | [222](https://www.spigotmc.org/resources/anhyshop.114013/) | [166](https://hangar.papermc.io/Anhydrite/AnhyShop/) | **2470** |
| [AnhyFamily](https://mc.anhy.dev/?doc=anhyfamily) | Families and social gameplay | [620](https://www.curseforge.com/minecraft/bukkit-plugins/anhyfamily) | [876](https://modrinth.com/plugin/anhyfamily) | [190](https://www.spigotmc.org/resources/anhyfamily.118632/) | [141](https://hangar.papermc.io/Anhydrite/AnhyFamily/) | **1827** |
| [AnhyRepo](https://mc.anhy.dev/?doc=anhyrepo) | Command and text storage | [235](https://www.curseforge.com/minecraft/bukkit-plugins/anhyrepo) | [154](https://modrinth.com/plugin/anhyrepo) | [59](https://www.spigotmc.org/resources/anhyrepo.116453/) | [2](https://hangar.papermc.io/Anhydrite/AnhyRepo/) | **450** |
| **All projects** | | **5,181** | **3,545** | **1,736** | **451** | **10,913** |

Snapshot taken **31 December 2026**. Each count links to its source. Downloads include updates and repeat downloads. [Startup statistics](https://mc.anhy.dev/statistics/) cover only installations that report and do not measure live server availability.

## Integrate with your plugin

The examples pin [v1.7.1](https://github.com/AnhyDev/AnhyLibAPI/tree/v1.7.1). The main branch targets **1.7.2**. The [hosted JavaDoc](https://mc.anhy.dev/anhylibapi/javadoc/) covers **1.6.0**, so check the tagged source for exact signatures.

### 1. Declare the runtime dependency

In your plugin's `src/main/resources/plugin.yml`, include AnhyLibAPI in the existing dependency list so Bukkit loads it first.

```yaml
depend: [AnhyLibAPI]
```

### 2. Choose a build tool

The server supplies the library. Keep it out of your plugin JAR.

**Gradle** · Groovy DSL, `build.gradle`

```groovy
repositories {
    maven { url = uri("https://jitpack.io") }
}

dependencies {
    compileOnly 'com.github.AnhyDev:AnhyLibAPI:v1.7.1'
}
```

**Maven** · Merge these entries into the corresponding sections of `pom.xml`.

```xml
<repositories>
  <repository>
    <id>jitpack.io</id>
    <url>https://jitpack.io</url>
  </repository>
</repositories>
<dependencies>
  <dependency>
    <groupId>com.github.AnhyDev</groupId>
    <artifactId>AnhyLibAPI</artifactId>
    <version>v1.7.1</version>
    <scope>provided</scope>
  </dependency>
</dependencies>
```

### 3. Start with an example

- [ExampleAnhyPlugin](https://github.com/AnhyDev/ExampleAnhyPlugin) shows the basic plugin structure.
- [ExampleAnhyLangPlugin](https://github.com/AnhyDev/ExampleAnhyLangPlugin) demonstrates language resources and player commands.
- [Language manager walkthrough](docs/language-manager.md) contains the original Java examples.

For localized messages, the library checks the player's saved language preference first and falls back to the Minecraft client language when no preference is stored.

## Build from source

With JDK 21 and Maven installed, run `mvn clean package` at the repository root. The plugin JAR is written to `target/AnhyLibAPI.jar`. See the [contribution guide](CONTRIBUTING.md) for testing and review.

## License

[MIT](LICENSE) © Anhydrite Developer
