package ink.anh.api.core;

import org.junit.Test;

import static org.junit.Assert.*;

public class ServiceRegistryTest {
    @Test
    public void registersAndResolvesByExactType() {
        ServiceRegistry registry = new ServiceRegistry();
        Runnable service = () -> {};
        registry.register(Runnable.class, service);
        assertSame(service, registry.require(Runnable.class));
        assertTrue(registry.find(Runnable.class).isPresent());
        assertFalse(registry.find(CharSequence.class).isPresent());
    }

    @Test(expected = IllegalStateException.class)
    public void duplicateRegistrationIsRejected() {
        ServiceRegistry registry = new ServiceRegistry();
        registry.register(Runnable.class, () -> {});
        registry.register(Runnable.class, () -> {});
    }

    @Test(expected = IllegalStateException.class)
    public void missingServiceHasExplicitError() {
        new ServiceRegistry().require(Runnable.class);
    }

    @Test
    public void removingServiceAndClosingRegistryWork() {
        ServiceRegistry registry = new ServiceRegistry();
        Runnable service = () -> {};
        registry.register(Runnable.class, service);
        assertSame(service, registry.unregister(Runnable.class).orElseThrow());
        assertTrue(registry.find(Runnable.class).isEmpty());
        registry.register(Runnable.class, service);
        registry.close();
        assertTrue(registry.find(Runnable.class).isEmpty());
        try {
            registry.register(Runnable.class, service);
            fail("Expected closed registry to reject registrations");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("closed"));
        }
    }
}
