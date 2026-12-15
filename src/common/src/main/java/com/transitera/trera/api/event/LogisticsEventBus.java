package com.transitera.trera.api.event;

import com.transitera.trera.api.RegistrationScope;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Thread-safe, deterministic priority-ordered two-phase domain event bus for Transitera's
 * autonomous logistics network.
 *
 * <p>Listeners execute synchronously in ascending {@code priority} order (tie-broken by
 * registration order). Supports mutable/cancellable {@code Pre} events and immutable {@code Post}
 * audit events.
 */
public final class LogisticsEventBus {

    private static final LogisticsEventBus GLOBAL = new LogisticsEventBus();

    /** @return shared global {@link LogisticsEventBus} instance */
    public static LogisticsEventBus global() {
        return GLOBAL;
    }

    /**
     * Handle returned by {@link #subscribe} permitting deterministic unregistration.
     */
    @FunctionalInterface
    public interface Subscription {
        /** Unregisters the associated listener from its event bus. */
        void unsubscribe();
    }

    private record Entry<T extends LogisticsEvent>(
            long id,
            int priority,
            Consumer<T> listener
    ) {
    }

    private static final Comparator<Entry<?>> ENTRY_ORDER = Comparator
            .<Entry<?>>comparingInt(Entry::priority)
            .thenComparingLong(Entry::id);

    private final Map<Class<?>, CopyOnWriteArrayList<Entry<?>>> listenersByType = new ConcurrentHashMap<>();
    private final AtomicLong nextId = new AtomicLong(1L);
    private volatile BiConsumer<LogisticsEvent, Throwable> errorHandler;

    /** Creates an isolated event bus instance (e.g. for unit tests or private simulations). */
    public LogisticsEventBus() {
    }

    /**
     * Installs an optional error sink invoked when a listener throws an uncaught exception.
     *
     * @param errorHandler error handler (nullable)
     */
    public void setErrorHandler(BiConsumer<LogisticsEvent, Throwable> errorHandler) {
        this.errorHandler = errorHandler;
    }

    /**
     * Subscribes a listener for {@code eventType} at default priority {@code 0}.
     *
     * @param eventType exact event class
     * @param listener  event callback
     * @param <T>       event type
     * @return subscription handle
     */
    public <T extends LogisticsEvent> Subscription subscribe(Class<T> eventType, Consumer<T> listener) {
        return subscribe(eventType, 0, listener);
    }

    /**
     * Subscribes a listener for {@code eventType} at {@code priority} (lower values run earlier).
     *
     * @param eventType exact event class
     * @param priority  execution priority
     * @param listener  event callback
     * @param <T>       event type
     * @return subscription handle
     */
    public <T extends LogisticsEvent> Subscription subscribe(
            Class<T> eventType,
            int priority,
            Consumer<T> listener
    ) {
        Objects.requireNonNull(eventType, "eventType");
        Objects.requireNonNull(listener, "listener");
        Entry<T> entry = new Entry<>(nextId.getAndIncrement(), priority, listener);
        CopyOnWriteArrayList<Entry<?>> bucket = listenersByType.computeIfAbsent(
                eventType, k -> new CopyOnWriteArrayList<>());
        synchronized (bucket) {
            List<Entry<?>> sorted = new ArrayList<>(bucket);
            sorted.add(entry);
            sorted.sort(ENTRY_ORDER);
            bucket.clear();
            bucket.addAll(sorted);
        }
        Subscription subscription = () -> bucket.remove(entry);
        RegistrationScope.trackSubscription(subscription);
        return subscription;
    }

    /**
     * Dispatches {@code event} synchronously to all listeners registered for {@code event.getClass()}
     * in deterministic priority order.
     *
     * @param event event instance
     * @param <T>   event type
     * @return the same {@code event} instance after all listeners have executed
     */
    @SuppressWarnings("unchecked")
    public <T extends LogisticsEvent> T post(T event) {
        Objects.requireNonNull(event, "event");
        CopyOnWriteArrayList<Entry<?>> bucket = listenersByType.get(event.getClass());
        if (bucket == null || bucket.isEmpty()) {
            return event;
        }
        for (Entry<?> raw : bucket) {
            try {
                ((Consumer<T>) raw.listener()).accept(event);
            } catch (Throwable err) {
                BiConsumer<LogisticsEvent, Throwable> handler = this.errorHandler;
                if (handler != null) {
                    handler.accept(event, err);
                }
            }
        }
        return event;
    }

    /**
     * Returns {@code true} if at least one listener is currently subscribed to {@code eventType}.
     *
     * @param eventType event class
     * @return {@code true} if listeners exist
     */
    public boolean hasListeners(Class<? extends LogisticsEvent> eventType) {
        CopyOnWriteArrayList<Entry<?>> bucket = listenersByType.get(eventType);
        return bucket != null && !bucket.isEmpty();
    }

    /**
     * Returns the number of listeners currently subscribed to {@code eventType}.
     *
     * @param eventType event class
     * @return listener count
     */
    public int listenerCount(Class<? extends LogisticsEvent> eventType) {
        CopyOnWriteArrayList<Entry<?>> bucket = listenersByType.get(eventType);
        return bucket == null ? 0 : bucket.size();
    }

    /**
     * Removes all registered listeners and clears the error handler (for test isolation / resets).
     */
    public void clear() {
        listenersByType.clear();
        errorHandler = null;
    }
}
