package com.transitera.trera.api;

/**
 * Service Provider Interface (SPI) discovered automatically via
 * {@link java.util.ServiceLoader} from
 * {@code META-INF/services/com.transitera.trera.api.TransiteraExtensionProvider}.
 *
 * <p>Addon mods implement this interface to contribute custom vehicles, station types, RF/quantum
 * chips, machine upgrades, battery fuels, navigable fluids, freight cost modifiers, route planners,
 * traffic policies, remote station adapters, and lifecycle event listeners without depending on any
 * Minecraft or loader class in pure-Java modules.
 */
public interface TransiteraExtensionProvider {

    /**
     * Unique canonical identifier for this extension provider (e.g. {@code "myaddon:quantum_freight"}).
     *
     * @return non-blank provider ID
     */
    String providerId();

    /**
     * Deterministic registration priority (lower values execute earlier). Defaults to {@code 100}.
     *
     * @return priority integer
     */
    default int priority() {
        return 100;
    }

    /**
     * Registers all extension contributions into {@code context}.
     *
     * <p>Implementations should be idempotent so {@link TransiteraExtensions#reloadAll()} can
     * cleanly re-apply layered SPI registrations on {@code /reload} and {@code /trera reload}.
     *
     * @param context extension registration context
     */
    void register(TransiteraExtensionContext context);
}
