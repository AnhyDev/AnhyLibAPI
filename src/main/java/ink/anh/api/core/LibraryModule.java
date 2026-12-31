package ink.anh.api.core;

/**
 * A plugin-scoped optional module. Modules are started in registration order
 * and stopped in reverse order by {@link PluginContext}.
 *
 * A module must release its own listeners, scheduled tasks and I/O resources
 * in {@link #stop()}.
 */
public interface LibraryModule {
    /** Stable identifier unique within a plugin context. */
    String id();

    /** Called once during context startup. */
    void start(PluginContext context);

    /** Called once for each successfully started module. */
    void stop();
}
