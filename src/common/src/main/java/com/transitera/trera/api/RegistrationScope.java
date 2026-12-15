package com.transitera.trera.api;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Reversible registrations on the synchronous provider thread. Each key keeps the previous
 * contribution so unloading one provider never deletes a later provider's override.
 */
public final class RegistrationScope {
    private static final ThreadLocal<RegistrationScope> ACTIVE = new ThreadLocal<>();
    // Accessed only under TransiteraExtensions' registration lock.
    private static final Map<Object, Map<Object, Change<?>>> HEADS = new IdentityHashMap<>();
    private final List<Runnable> undo = new ArrayList<>();
    private final RegistrationScope enclosing;

    RegistrationScope() {
        enclosing = ACTIVE.get();
        ACTIVE.set(this);
    }

    void end() {
        if (enclosing == null) ACTIVE.remove();
        else ACTIVE.set(enclosing);
    }

    void rollback() {
        for (int i = undo.size() - 1; i >= 0; i--) undo.get(i).run();
        undo.clear();
    }

    /** Attach the exact listener handle, including direct event-bus subscriptions. */
    public static void trackSubscription(com.transitera.trera.api.event.LogisticsEventBus.Subscription subscription) {
        track(subscription::unsubscribe);
    }

    private static void track(Runnable action) {
        var scope = ACTIVE.get();
        if (scope != null) scope.undo.add(action);
    }

    private static final class Change<T> {
        final T value;
        T previous;
        Change<T> below;
        Change<T> above;

        Change(T value, T previous) {
            this.value = value;
            this.previous = previous;
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> void changed(Object lock, Object table, Object key, T before, T after, Consumer<T> restore) {
        if (ACTIVE.get() == null) return;
        var chain = HEADS.computeIfAbsent(table, ignored -> new HashMap<>());
        var change = new Change<T>(after, before);
        Change<T> last = (Change<T>) chain.put(key, change);
        if (last != null && last.value == before) {
            last.above = change;
            change.below = last;
        }
        track(() -> {
            synchronized (lock) {
                if (change.above != null) {
                    change.above.previous = change.previous;
                    change.above.below = change.below;
                } else if (chain.get(key) == change) {
                    if (change.below == null) chain.remove(key);
                    else chain.put(key, change.below);
                    if (chain.isEmpty()) HEADS.remove(table);
                    restore.accept(change.previous);
                }
                if (change.below != null) change.below.above = change.above;
            }
        });
    }

    /** Writes one registry value, restoring it only if it is still owned by this provider. */
    public static <K, T> void put(Object lock, Map<K, T> values, K key, T value) {
        T before = value == null ? values.remove(key) : values.put(key, value);
        changed(lock, values, key, before, value, previous -> {
            if (values.get(key) != value) return;
            if (previous == null) values.remove(key);
            else values.put(key, previous);
        });
    }

    /** Tracks membership for tag registries and overlay tombstones. */
    public static <T> boolean membership(Object lock, Set<T> values, T key, boolean present) {
        boolean before = values.contains(key);
        if (present) values.add(key);
        else values.remove(key);
        changed(lock, values, key, before, present, previous -> {
            if (values.contains(key) != present) return;
            if (previous) values.add(key);
            else values.remove(key);
        });
        return before != present;
    }

    /** Validate ordering on a copy before changing the active list. */
    public static <T> void replace(Object lock, List<T> values, String key, Predicate<T> matches,
                                   T value, Comparator<? super T> order) {
        var next = new ArrayList<>(values);
        T before = values.stream().filter(matches).findFirst().orElse(null);
        next.removeIf(matches);
        next.add(value);
        next.sort(order);
        values.clear();
        values.addAll(next);
        changed(lock, values, key, before, value, previous -> {
            if (!values.removeIf(v -> v == value)) return;
            if (previous != null) {
                values.add(previous);
                values.sort(order);
            }
        });
    }
}
