package ink.anh.api.core;

import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Isolated runtime for one consuming plugin. The owner creates a context,
 * registers its modules, calls start() from onEnable(), and close() from
 * onDisable(). Existing LibraryManager users need no migration.
 *
 * Lifecycle methods should be called on the plugin's main server thread.
 */
public final class PluginContext implements AutoCloseable {
    private final Plugin plugin;
    private final ServiceRegistry services = new ServiceRegistry();
    private final List<LibraryModule> modules = new ArrayList<>();
    private final List<LibraryModule> startedModules = new ArrayList<>();
    private final Set<String> moduleIds = new HashSet<>();
    private boolean started;
    private boolean closed;

    public PluginContext(Plugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
    }

    public Plugin plugin() {
        return plugin;
    }

    public ServiceRegistry services() {
        return services;
    }

    public synchronized void registerModule(LibraryModule module) {
        Objects.requireNonNull(module, "module");
        if (closed) throw new IllegalStateException("Plugin context is closed");
        if (started) throw new IllegalStateException("Modules cannot be added after start");
        String id = Objects.requireNonNull(module.id(), "module id");
        if (id.isBlank()) throw new IllegalArgumentException("Module id must not be blank");
        if (!moduleIds.add(id)) throw new IllegalArgumentException("Duplicate module id: " + id);
        modules.add(module);
    }

    /**
     * Start all registered modules. On failure, previously started modules
     * are stopped in reverse order and the context is closed.
     */
    public synchronized void start() {
        if (closed) throw new IllegalStateException("Plugin context is closed");
        if (started) throw new IllegalStateException("Plugin context already started");
        started = true;
        try {
            for (LibraryModule module : modules) {
                module.start(this);
                startedModules.add(module);
            }
        } catch (RuntimeException | Error failure) {
            try {
                close();
            } catch (RuntimeException | Error cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    public synchronized boolean isStarted() {
        return started && !closed;
    }

    public synchronized boolean isClosed() {
        return closed;
    }

    /**
     * Stops successfully started modules in reverse order and clears services.
     * Continues cleanup after a module stop failure, then propagates the first
     * failure with additional failures suppressed.
     */
    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true;
        Throwable failure = null;
        for (int i = startedModules.size() - 1; i >= 0; i--) {
            try {
                startedModules.get(i).stop();
            } catch (RuntimeException | Error ex) {
                if (failure == null) failure = ex;
                else failure.addSuppressed(ex);
            }
        }
        startedModules.clear();
        services.close();
        if (failure instanceof Error error) throw error;
        if (failure instanceof RuntimeException exception) throw exception;
    }
}
