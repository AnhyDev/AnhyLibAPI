# Plugin-scoped modular core

The modular API is **opt-in**. Existing plugins using `LibraryManager`,
`DatabaseManager`, and current static helpers continue to work without
changes. Modules can migrate independently.

## Concepts

- `PluginContext` belongs to **one** Bukkit/Paper plugin instance. Do not share
  it between plugins or store it in AnhyLibAPI global static state.
- `LibraryModule` provides a stable module ID and explicit `start` / `stop`
  hooks. Modules start in registration order, then stop in reverse order.
- `ServiceRegistry` stores services by **exact declared Java type**. It
  does not use classpath scanning or autowiring. Duplicate keys are rejected.

## Example

```java
public final class ExamplePlugin extends JavaPlugin {
    private PluginContext context;

    @Override
    public void onEnable() {
        context = new PluginContext(this);
        context.registerModule(new ExampleModule());
        context.start();
    }

    @Override
    public void onDisable() {
        if (context != null) {
            context.close();
            context = null;
        }
    }
}

interface GreetingService {
    String greet();
}

final class ExampleModule implements LibraryModule {
    private GreetingService service;

    @Override
    public String id() {
        return "greetings";
    }

    @Override
    public void start(PluginContext context) {
        service = () -> "Hello";
        context.services().register(GreetingService.class, service);
    }

    @Override
    public void stop() {
        service = null;
    }
}
```

The example requires imports for `JavaPlugin`, `PluginContext`, and
`LibraryModule`. A module's `stop()` must also release any listeners,
scheduled tasks, connections, or executors created by that module.

## Constraints and failure handling

- Call `registerModule`, `start` and `close` from the owning plugin's
  normal lifecycle thread. This is not an asynchronous lifecycle manager.
- Create services in a module's `start`. Other modules can retrieve them with
  `context.services().require(GreetingService.class)` once their providers start.
- If a module's `start` throws, only modules that **successfully finished**
  `start` are stopped by the context. The failing module must clean up
  partially initialized resources itself.
- Startup failure closes the context and clears the registry.
- On shutdown, one module's `stop` failure does not prevent subsequent
  modules from stopping. The first exception propagates with additional
  failures suppressed.
- Do not assume the service registry owns the service objects: registering
  an `AutoCloseable` service does **not** close it automatically.
- Contexts are one-use: create a new context after disabling/re-enabling.

This stage establishes boundaries only. The current Database, Lingo,
Items, and Commands APIs are **not** yet migrated to this lifecycle.
