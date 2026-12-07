package com.transitera.trera.api;

import com.transitera.trera.api.catalog.BatteryFuelRegistry;
import com.transitera.trera.api.catalog.LogisticsConfig;
import com.transitera.trera.api.catalog.LogisticsUpgradeRegistry;
import com.transitera.trera.api.catalog.RfChipRegistry;
import com.transitera.trera.api.catalog.StationTypeRegistry;
import com.transitera.trera.api.catalog.VehicleSpecRegistry;
import com.transitera.trera.api.event.LogisticsEventBus;
import com.transitera.trera.api.network.DefaultLogisticsNetworkApi;
import com.transitera.trera.api.network.LogisticsNetworkApi;
import com.transitera.trera.api.remote.RemoteStationRegistry;
import com.transitera.trera.api.routing.FreightCostPipeline;
import com.transitera.trera.api.routing.NavigableFluidRegistry;
import com.transitera.trera.api.routing.RoutePlannerRegistry;
import com.transitera.trera.api.routing.TrafficPolicyRegistry;
import com.transitera.trera.core.LogisticsConstants;

import java.util.List;
import java.util.function.BiConsumer;

/**
 * Central pure-Java 17 entry-point facade for Transitera ({@code trera}) 3.0.0's Four-Layer
 * Autonomous Logistics Network API.
 *
 * <p>Layering precedence across all open registries is strictly enforced as:
 * {@code built-in < SPI/API < datapack < config}.
 */
public final class TransiteraApi {

    /** Canonical Mod ID. */
    public static final String MOD_ID = LogisticsConstants.MOD_ID;

    /** Autonomous Logistics Network API contract version. */
    public static final String API_VERSION = "3.0.0";

    private static volatile LogisticsConfig activeConfig = LogisticsConfig.DEFAULT;
    private static volatile boolean explicitConfigApplied = false;

    private TransiteraApi() {
    }

    // ---- SPI Discovery & Reload ----

    /**
     * Triggers idempotent {@link java.util.ServiceLoader} discovery of all
     * {@link TransiteraExtensionProvider}s on the classpath.
     *
     * @return number of newly registered providers
     */
    public static int discoverExtensions() {
        return TransiteraExtensions.discoverOnce();
    }

    /**
     * Triggers idempotent SPI discovery with an explicit failure callback.
     *
     * @param errorHandler callback receiving {@code (providerId, throwable)} on failure
     * @return number of newly registered providers
     */
    public static int discoverExtensions(BiConsumer<String, Throwable> errorHandler) {
        return TransiteraExtensions.discoverOnce(errorHandler);
    }

    /**
     * Cleanly re-applies all discovered and programmatic {@link TransiteraExtensionProvider}s in
     * priority order without duplicating subscriptions or registry entries.
     *
     * @return number of providers applied
     */
    public static int reloadExtensions() {
        return TransiteraExtensions.reloadAll();
    }

    /**
     * Cleanly re-applies all discovered and programmatic {@link TransiteraExtensionProvider}s with
     * an explicit failure callback.
     *
     * @param errorHandler optional failure callback
     * @return number of providers applied
     */
    public static int reloadExtensions(BiConsumer<String, Throwable> errorHandler) {
        return TransiteraExtensions.reloadAll(errorHandler);
    }

    /** Returns the ordered list of loaded SPI/programmatic provider IDs. */
    public static List<String> loadedExtensionIds() {
        return TransiteraExtensions.loadedProviderIds();
    }

    /** Returns the global {@link TransiteraExtensionContext}. */
    public static TransiteraExtensionContext extensionContext() {
        return TransiteraExtensionContext.GLOBAL;
    }

    // ---- Layer 1: Open Catalogs & Configuration ----

    /** @return global {@link VehicleSpecRegistry} */
    public static VehicleSpecRegistry vehicles() {
        return VehicleSpecRegistry.global();
    }

    /** @return global {@link StationTypeRegistry} */
    public static StationTypeRegistry stationTypes() {
        return StationTypeRegistry.global();
    }

    /** @return global {@link RfChipRegistry} */
    public static RfChipRegistry rfChips() {
        return RfChipRegistry.global();
    }

    /** @return global {@link LogisticsUpgradeRegistry} */
    public static LogisticsUpgradeRegistry upgrades() {
        return LogisticsUpgradeRegistry.global();
    }

    /** @return global {@link BatteryFuelRegistry} */
    public static BatteryFuelRegistry batteryFuels() {
        return BatteryFuelRegistry.global();
    }

    /** @return currently active immutable {@link LogisticsConfig} */
    public static LogisticsConfig config() {
        return activeConfig;
    }

    /**
     * Returns {@code true} if an explicit {@link LogisticsConfig} has been applied via
     * {@link #applyConfig(LogisticsConfig)} since startup or the last reload/reset.
     */
    public static boolean hasExplicitConfig() {
        return explicitConfigApplied;
    }

    /**
     * Applies a runtime {@link LogisticsConfig} at the highest precedence layer ({@code config}).
     * Passing {@code null} restores {@link LogisticsConfig#DEFAULT} and clears the explicit-config flag.
     *
     * @param config new configuration, or {@code null} to reset to defaults
     */
    public static void applyConfig(LogisticsConfig config) {
        if (config == null) {
            activeConfig = LogisticsConfig.DEFAULT;
            explicitConfigApplied = false;
        } else {
            activeConfig = config;
            explicitConfigApplied = true;
        }
    }

    // ---- Layer 2: Two-Phase Event Bus & Routing / Cost / Traffic Pipelines ----

    /** @return global {@link LogisticsEventBus} */
    public static LogisticsEventBus events() {
        return LogisticsEventBus.global();
    }

    /** @return global {@link FreightCostPipeline} */
    public static FreightCostPipeline costPipeline() {
        return FreightCostPipeline.global();
    }

    /** @return global {@link NavigableFluidRegistry} */
    public static NavigableFluidRegistry navigableFluids() {
        return NavigableFluidRegistry.global();
    }

    /** @return global {@link RoutePlannerRegistry} */
    public static RoutePlannerRegistry routes() {
        return RoutePlannerRegistry.global();
    }

    /** @return global {@link TrafficPolicyRegistry} */
    public static TrafficPolicyRegistry traffic() {
        return TrafficPolicyRegistry.global();
    }

    // ---- Layer 3: Open Remote Communications & Autonomous Logistics Network ----

    /** @return global {@link RemoteStationRegistry} */
    public static RemoteStationRegistry remoteStations() {
        return RemoteStationRegistry.global();
    }

    /** @return global {@link LogisticsNetworkApi} */
    public static LogisticsNetworkApi network() {
        return DefaultLogisticsNetworkApi.global();
    }

    // ---- Reload & Test Reset ----

    /**
     * Clears all reloadable {@link RegistrationLayer#DATAPACK} and {@link RegistrationLayer#CONFIG}
     * entries across every layered catalog registry and resets active config to defaults in
     * preparation for a server {@code /reload} or {@code /trera reload}, while preserving
     * {@link RegistrationLayer#BUILT_IN} and {@link RegistrationLayer#SPI_API} registrations.
     */
    public static void beginDatapackReload() {
        vehicles().clearReloadableLayers();
        stationTypes().clearReloadableLayers();
        rfChips().clearReloadableLayers();
        upgrades().clearReloadableLayers();
        batteryFuels().clearReloadableLayers();
        navigableFluids().clearReloadableLayers();
        activeConfig = LogisticsConfig.DEFAULT;
        explicitConfigApplied = false;
    }

    /**
     * Completely resets all registries, pipelines, event listeners, SPI discovery state, network
     * backends, and active configuration back to clean built-in defaults. Intended for unit test
     * isolation and full runtime teardown.
     */
    public static void resetToDefaults() {
        TransiteraExtensions.resetForTest();
        events().clear();
        vehicles().resetToDefaults();
        stationTypes().resetToDefaults();
        rfChips().resetToDefaults();
        upgrades().resetToDefaults();
        batteryFuels().resetToDefaults();
        costPipeline().resetToDefaults();
        navigableFluids().resetToDefaults();
        routes().resetToDefaults();
        traffic().resetToDefaults();
        remoteStations().resetToDefaults();
        network().clearBackends();
        activeConfig = LogisticsConfig.DEFAULT;
        explicitConfigApplied = false;
    }
}
