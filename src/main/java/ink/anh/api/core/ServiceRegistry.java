package ink.anh.api.core;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * A typed service registry owned by one plugin context.
 *
 * Services are addressed by their explicitly registered API type; assignable
 * types are not scanned. Registration is rejected if that type already exists.
 */
public final class ServiceRegistry implements AutoCloseable {
    private final Map<Class<?>, Object> services = new HashMap<>();
    private boolean closed;

    public synchronized <T> void register(Class<T> type, T service) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(service, "service");
        if (closed) throw new IllegalStateException("Service registry is closed");
        if (!type.isInstance(service)) {
            throw new IllegalArgumentException("Service does not implement " + type.getName());
        }
        if (services.containsKey(type)) {
            throw new IllegalStateException("Service already registered: " + type.getName());
        }
        services.put(type, service);
    }

    public synchronized <T> Optional<T> find(Class<T> type) {
        Objects.requireNonNull(type, "type");
        return Optional.ofNullable(type.cast(services.get(type)));
    }

    public synchronized <T> T require(Class<T> type) {
        return find(type).orElseThrow(
            () -> new IllegalStateException("Service not registered: " + type.getName()));
    }

    public synchronized <T> Optional<T> unregister(Class<T> type) {
        Objects.requireNonNull(type, "type");
        if (closed) throw new IllegalStateException("Service registry is closed");
        return Optional.ofNullable(type.cast(services.remove(type)));
    }

    /**
     * Removes registrations. The owning module remains responsible for closing
     * resources it created (database connections, listeners, tasks, etc.).
     */
    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true;
        services.clear();
    }
}
