package com.transitera.trera.forge.compat;

/**
 * Internal zero-reflection ServiceLoader hook for optional compile-time compat modules
 * (e.g. Monetera bridge) that may be excluded when building without sibling optional APIs.
 */
public interface OptionalCompatModule {

    /** Required optional mod ID that must be loaded at runtime before activating this module. */
    String requiredModId();

    /** Invoked during {@code FMLCommonSetupEvent} when {@link #requiredModId()} is loaded. */
    void onCommonSetup();

    /** Invoked during {@code ServerStartingEvent} when {@link #requiredModId()} is loaded. */
    void onServerStarting();

    /** Invoked after {@code /reload} or {@code /trera reload} when {@link #requiredModId()} is loaded. */
    default void onReload() {
        onServerStarting();
    }
}
