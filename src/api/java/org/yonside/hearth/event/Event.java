package org.yonside.hearth.event;

import java.lang.reflect.Array;
import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;

/**
 * An array-backed event, modelled on the design of Fabric API's events.
 *
 * <p>Firing is lock-free. Registering and unregistering copy the listener array, so both are
 * safe from any thread and from inside a listener. A change made while the event is firing
 * takes effect the next time it fires.
 *
 * @param <T> the listener interface
 */
public final class Event<T> {
    /** How a generated invoker calls the listeners and combines their results. */
    public enum Behavior {
        /** Call every listener. For methods returning {@code void}. */
        INVOKE_ALL,
        /** Stop at the first {@code false} and return it, otherwise return {@code true}. */
        STOP_ON_FALSE,
        /** Stop at the first {@code true} and return it, otherwise return {@code false}. */
        STOP_ON_TRUE,
        /** Stop at the first non-null result and return it, otherwise return {@code null}. */
        FIRST_NON_NULL
    }

    private static final System.Logger LOGGER = System.getLogger(Event.class.getName());
    /** Generates unrolled invokers in the background. */
    private static final ExecutorService UPGRADES = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "Event invoker generator");
        thread.setDaemon(true);
        return thread;
    });

    private final Function<T[], T> invokerFactory;
    /** Null for events with a handwritten invoker factory. */
    private final InvokerGenerator<T> generator;
    /** Never mutated once published, since invokers keep a reference to it. */
    private T[] listeners;
    private volatile T invoker;
    private boolean upgradeQueued;

    @SuppressWarnings("unchecked")
    private Event(Class<T> type, Function<T[], T> invokerFactory, InvokerGenerator<T> generator) {
        this.invokerFactory = invokerFactory;
        this.generator = generator;
        this.listeners = (T[]) Array.newInstance(type, 0);
        this.invoker = invokerFactory.apply(listeners);
    }

    /**
     * Creates an event with a generated invoker.
     *
     * @param type the listener interface, with exactly one abstract method
     */
    public static <T> Event<T> create(Class<T> type, Behavior behavior) {
        InvokerGenerator<T> generator = new InvokerGenerator<>(type, behavior);
        return new Event<>(type, listeners -> listeners.length == 1 ? listeners[0] : generator.loop(listeners), generator);
    }

    /**
     * Creates an event with a handwritten invoker, for anything that doesn't fit a {@link Behavior}.
     *
     * @param invokerFactory combines an array of listeners into one; must not modify the array
     */
    public static <T> Event<T> create(Class<T> type, Function<T[], T> invokerFactory) {
        return new Event<>(type, Objects.requireNonNull(invokerFactory, "invokerFactory"), null);
    }

    /** Returns the combined listener. Call its method to fire the event; don't cache it. */
    public T invoker() {
        return invoker;
    }

    /** Adds a listener, called after the ones already registered. */
    public synchronized void register(T listener) {
        Objects.requireNonNull(listener, "listener");
        T[] updated = Arrays.copyOf(listeners, listeners.length + 1);
        updated[listeners.length] = listener;
        update(updated);
    }

    /**
     * Removes a listener, compared by identity: pass the same object that was registered.
     * If it was registered more than once, only the first registration is removed.
     *
     * @return whether the listener was registered
     */
    public synchronized boolean unregister(T listener) {
        for (int i = 0; i < listeners.length; i++) {
            if (listeners[i] == listener) {
                T[] updated = Arrays.copyOf(listeners, listeners.length - 1);
                System.arraycopy(listeners, i + 1, updated, i, updated.length - i);
                update(updated);
                return true;
            }
        }

        return false;
    }

    private void update(T[] updated) {
        invoker = invokerFactory.apply(updated);
        listeners = updated;

        // A burst of registrations only queues one upgrade, which uses the listeners present when it runs.
        if (generator != null && !upgradeQueued && generator.canUnroll(updated.length)) {
            upgradeQueued = true;
            UPGRADES.execute(this::upgrade);
        }
    }

    private void upgrade() {
        T[] snapshot;

        synchronized (this) {
            upgradeQueued = false;
            snapshot = listeners;
        }

        if (!generator.canUnroll(snapshot.length)) return;

        try {
            T unrolled = generator.unrolled(snapshot);

            synchronized (this) {
                // If the listeners changed in the meantime, another upgrade is already queued.
                if (listeners == snapshot) invoker = unrolled;
            }
        } catch (Throwable e) {
            LOGGER.log(System.Logger.Level.WARNING, "Could not generate an unrolled invoker, keeping the loop", e);
        }
    }
}