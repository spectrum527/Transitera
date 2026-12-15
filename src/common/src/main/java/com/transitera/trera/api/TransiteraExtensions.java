package com.transitera.trera.api;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.function.BiConsumer;

/**
 * Idempotent {@link ServiceLoader} and programmatic extension discovery coordinator for
 * {@link TransiteraExtensionProvider} implementations.
 *
 * <p>Guarantees:
 * <ul>
 *   <li>Providers execute in deterministic ascending {@link TransiteraExtensionProvider#priority()}
 *       order, tie-broken by normalized {@link TransiteraExtensionProvider#providerId()}.</li>
 *   <li>Repeated {@link #discoverOnce()} calls are idempotent per {@code providerId}.</li>
 *   <li>{@link #reloadAll()} cleanly unsubscribes SPI-tracked event listeners and re-applies all
 *       discovered and programmatic providers in priority order so {@code /reload} and
 *       {@code /trera reload} never duplicate listeners or drop layered SPI contributions.</li>
 *   <li>Faulty providers are isolated and reported to the optional {@code errorHandler}.</li>
 * </ul>
 */
public final class TransiteraExtensions {

    private static final Object LOCK = new Object();
    private static final Set<String> LOADED_IDS = new LinkedHashSet<>();
    private static final Map<String, TransiteraExtensionProvider> PROGRAMMATIC_PROVIDERS = new LinkedHashMap<>();
    private static final Map<String, RegistrationScope> SCOPES = new LinkedHashMap<>();
    private static volatile boolean defaultDiscovered = false;

    private TransiteraExtensions() {
    }

    /**
     * Performs idempotent default {@link ServiceLoader} discovery across both the API classloader
     * and the current thread context classloader.
     *
     * @return number of newly registered providers in this call
     */
    public static int discoverOnce() {
        return discoverOnce(null);
    }

    /**
     * Performs idempotent default {@link ServiceLoader} discovery, routing any provider failures to
     * {@code errorHandler} ({@code (providerId, throwable)}).
     *
     * @param errorHandler optional failure callback (nullable)
     * @return number of newly registered providers in this call
     */
    public static int discoverOnce(BiConsumer<String, Throwable> errorHandler) {
        synchronized (LOCK) {
            if (defaultDiscovered) {
                return 0;
            }
            defaultDiscovered = true;
            List<TransiteraExtensionProvider> discovered = collectFromDefaultLoaders(errorHandler);
            sortProviders(discovered, errorHandler);
            int newlyRegistered = 0;
            for (TransiteraExtensionProvider provider : discovered) {
                if (invokeSingle(provider, errorHandler, false)) {
                    newlyRegistered++;
                }
            }
            return newlyRegistered;
        }
    }

    /**
     * Discovers and registers {@link TransiteraExtensionProvider} implementations visible to an
     * explicit {@link ClassLoader}. Idempotent per {@code providerId}.
     *
     * @param classLoader  classloader to scan (null defaults to API classloader)
     * @param errorHandler optional failure callback (nullable)
     * @return number of newly registered providers
     */
    public static int loadFrom(ClassLoader classLoader, BiConsumer<String, Throwable> errorHandler) {
        synchronized (LOCK) {
            ClassLoader effective = classLoader != null
                    ? classLoader
                    : TransiteraExtensionProvider.class.getClassLoader();
            List<TransiteraExtensionProvider> discovered = scanClassLoader(effective, errorHandler);
            sortProviders(discovered, errorHandler);
            int newlyRegistered = 0;
            for (TransiteraExtensionProvider provider : discovered) {
                if (invokeSingle(provider, errorHandler, false)) {
                    newlyRegistered++;
                }
            }
            return newlyRegistered;
        }
    }

    /**
     * Programmatically registers a {@link TransiteraExtensionProvider} so it executes immediately
     * (idempotently per {@code providerId}) and participates in future {@link #reloadAll()} cycles.
     *
     * @param provider provider instance
     * @return {@code true} if newly registered during this call
     */
    public static boolean registerProvider(TransiteraExtensionProvider provider) {
        return registerProvider(provider, null);
    }

    /**
     * Programmatically registers a {@link TransiteraExtensionProvider} with an explicit error sink.
     *
     * @param provider     provider instance
     * @param errorHandler optional failure callback (nullable)
     * @return {@code true} if newly registered during this call
     */
    public static boolean registerProvider(
            TransiteraExtensionProvider provider,
            BiConsumer<String, Throwable> errorHandler
    ) {
        Objects.requireNonNull(provider, "provider");
        synchronized (LOCK) {
            String id = safeProviderId(provider, errorHandler);
            if (id.isEmpty()) {
                return false;
            }
            if (LOADED_IDS.contains(id)) return false;
            PROGRAMMATIC_PROVIDERS.put(id, provider);
            return invokeSingle(provider, errorHandler, false);
        }
    }

    /**
     * Unregisters a previously added programmatic provider by ID.
     *
     * @param providerId canonical provider ID
     * @return {@code true} if removed
     */
    public static boolean unregisterProvider(String providerId) {
        String id = normalizeId(providerId);
        if (id.isEmpty()) {
            return false;
        }
        synchronized (LOCK) {
            if (!PROGRAMMATIC_PROVIDERS.containsKey(id)) return false;
            var scope = SCOPES.remove(id);
            if (scope != null) scope.rollback();
            LOADED_IDS.remove(id);
            return PROGRAMMATIC_PROVIDERS.remove(id) != null;
        }
    }

    /**
     * Re-applies all discovered {@link ServiceLoader} and programmatic providers in deterministic
     * priority order after cleaning up previously tracked SPI event subscriptions.
     *
     * <p>Designed to be called during {@code /reload} and {@code /trera reload} so layered SPI
     * registrations are cleanly refreshed without duplicating listeners or registry entries.
     *
     * @return number of providers successfully applied
     */
    public static int reloadAll() {
        return reloadAll(null);
    }

    /**
     * Re-applies all discovered {@link ServiceLoader} and programmatic providers with an explicit
     * error handler.
     *
     * @param errorHandler optional failure callback (nullable)
     * @return number of providers successfully applied
     */
    public static int reloadAll(BiConsumer<String, Throwable> errorHandler) {
        synchronized (LOCK) {
            clearContributions();
            LOADED_IDS.clear();
            defaultDiscovered = true;

            Map<String, TransiteraExtensionProvider> mergedById = new LinkedHashMap<>();
            for (TransiteraExtensionProvider discovered : collectFromDefaultLoaders(errorHandler)) {
                String id = safeProviderId(discovered, errorHandler);
                if (!id.isEmpty()) {
                    mergedById.putIfAbsent(id, discovered);
                }
            }
            for (Map.Entry<String, TransiteraExtensionProvider> entry : PROGRAMMATIC_PROVIDERS.entrySet()) {
                mergedById.put(entry.getKey(), entry.getValue());
            }

            List<TransiteraExtensionProvider> ordered = new ArrayList<>(mergedById.values());
            sortProviders(ordered, errorHandler);

            int applied = 0;
            for (TransiteraExtensionProvider provider : ordered) {
                if (invokeSingle(provider, errorHandler, true)) {
                    applied++;
                }
            }
            return applied;
        }
    }

    /**
     * Returns all provider IDs currently loaded in deterministic registration order.
     *
     * @return unmodifiable list of loaded provider IDs
     */
    public static List<String> loadedProviderIds() {
        synchronized (LOCK) {
            return Collections.unmodifiableList(new ArrayList<>(LOADED_IDS));
        }
    }

    /** Returns {@code true} if default SPI discovery has executed. */
    public static boolean isDiscovered() {
        return defaultDiscovered;
    }

    /** Resets all discovery state, programmatic providers, and SPI subscriptions (for test isolation). */
    public static void resetForTest() {
        synchronized (LOCK) {
            clearContributions();
            LOADED_IDS.clear();
            PROGRAMMATIC_PROVIDERS.clear();
            defaultDiscovered = false;
        }
    }

    private static List<TransiteraExtensionProvider> collectFromDefaultLoaders(
            BiConsumer<String, Throwable> errorHandler
    ) {
        ClassLoader apiLoader = TransiteraExtensionProvider.class.getClassLoader();
        ClassLoader tccl = Thread.currentThread().getContextClassLoader();
        List<TransiteraExtensionProvider> found = new ArrayList<>(scanClassLoader(apiLoader, errorHandler));
        if (tccl != null && tccl != apiLoader) {
            found.addAll(scanClassLoader(tccl, errorHandler));
        }
        return found;
    }

    private static List<TransiteraExtensionProvider> scanClassLoader(
            ClassLoader loader,
            BiConsumer<String, Throwable> errorHandler
    ) {
        List<TransiteraExtensionProvider> discovered = new ArrayList<>();
        ServiceLoader<TransiteraExtensionProvider> serviceLoader =
                ServiceLoader.load(TransiteraExtensionProvider.class, loader);
        var iterator = serviceLoader.iterator();
        while (true) {
            try {
                if (!iterator.hasNext()) {
                    break;
                }
                TransiteraExtensionProvider provider = iterator.next();
                if (provider != null) {
                    discovered.add(provider);
                }
            } catch (ServiceConfigurationError | LinkageError err) {
                reportError(errorHandler, "<service-loader>", err);
            }
        }
        return discovered;
    }

    private static boolean invokeSingle(
            TransiteraExtensionProvider provider,
            BiConsumer<String, Throwable> errorHandler,
            boolean forceReload
    ) {
        String id = safeProviderId(provider, errorHandler);
        if (id.isEmpty()) {
            return false;
        }
        if (!forceReload && LOADED_IDS.contains(id)) {
            return false;
        }
        // Initialize built-in cost modifiers before tracking registrations by an addon.
        TransiteraApi.costPipeline();
        var scope = new RegistrationScope();
        try {
            try {
                provider.register(TransiteraExtensionContext.GLOBAL);
            } finally {
                scope.end();
            }
            SCOPES.put(id, scope);
            LOADED_IDS.add(id);
            return true;
        } catch (Throwable t) {
            scope.rollback();
            reportError(errorHandler, id, t);
            return false;
        }
    }

    private static String safeProviderId(
            TransiteraExtensionProvider provider,
            BiConsumer<String, Throwable> errorHandler
    ) {
        String id;
        try {
            id = normalizeId(provider.providerId());
        } catch (Throwable t) {
            reportError(errorHandler, provider.getClass().getName(), t);
            return "";
        }
        if (id.isEmpty()) {
            reportError(
                    errorHandler,
                    provider.getClass().getName(),
                    new IllegalArgumentException("TransiteraExtensionProvider.providerId() must not be blank")
            );
            return "";
        }
        return id;
    }

    private static void clearContributions() {
        var previous = new ArrayList<>(SCOPES.values());
        SCOPES.clear();
        for (int i = previous.size() - 1; i >= 0; i--) previous.get(i).rollback();
    }

    private static void sortProviders(List<TransiteraExtensionProvider> providers,
                                      BiConsumer<String, Throwable> errors) {
        record Ranked(TransiteraExtensionProvider provider, String id, int priority) {}
        List<Ranked> ranked = new ArrayList<>();
        for (var provider : providers) {
            String id = safeProviderId(provider, errors);
            if (id.isEmpty()) continue;
            try {
                ranked.add(new Ranked(provider, id, provider.priority()));
            } catch (Throwable failure) {
                reportError(errors, id, failure);
            }
        }
        ranked.sort(Comparator.comparingInt(Ranked::priority).thenComparing(Ranked::id));
        providers.clear();
        for (var candidate : ranked) providers.add(candidate.provider());
    }

    private static void reportError(
            BiConsumer<String, Throwable> errorHandler,
            String providerId,
            Throwable error
    ) {
        if (errorHandler != null) {
            errorHandler.accept(providerId, error);
        }
    }

    private static String normalizeId(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }
}
