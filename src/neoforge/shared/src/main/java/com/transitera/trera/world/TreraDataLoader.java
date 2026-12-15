package com.transitera.trera.world;

import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.api.TransiteraExtensions;
import com.transitera.trera.api.catalog.DatapackCatalog;
import com.transitera.trera.compat.TreraOptionalBridge;
import com.transitera.trera.platform.TreraNative;
import java.util.LinkedHashMap;
import java.util.Map;
import net.neoforged.bus.api.IEventBus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Manages Transitera's four-layer extensibility reload lifecycle
 * ({@code built-in < SPI/API < datapack < config}) across NeoForge 1.21.1, 26.1.2, and 26.2.
 *
 * <p>Reads datapack JSON files from {@code data/trera/{vehicles,rf_chips,upgrades,battery_fuels,navigable_fluids}/*.json}
 * and {@code data/<namespace>/trera/{vehicles,rf_chips,upgrades,battery_fuels,navigable_fluids}/*.json},
 * executes {@link TransiteraApi#beginDatapackReload()} -> {@link TransiteraExtensions#reloadAll}
 * -> datapack overlays -> {@link TreraConfigLoader#reloadAndApply()}, and supports live
 * {@code /trera reload} without losing active datapack entries.
 */
public final class TreraDataLoader {

    private static final Logger LOGGER = LoggerFactory.getLogger(TreraDataLoader.class);

    private static final Map<String, String> LAST_DATAPACK_ENTRIES = new LinkedHashMap<>();
    private static Map<String, String> stagingEntries;

    private TreraDataLoader() {
    }

    /** Loads initial config and attaches the server datapack reload listener to {@code gameBus}. */
    public static void install(IEventBus gameBus) {
        TreraConfigLoader.reloadAndApply();
        TreraNative.registerReloadListener(
                gameBus,
                TreraDataLoader::beginDatapackReload,
                TreraDataLoader::acceptDatapackJson,
                TreraDataLoader::finishDatapackReload
        );
    }

    /**
     * Reloads SPI extensions, replays the last loaded datapack JSON set, and reloads
     * {@code config/trera/general.json} (used by {@code /trera reload}).
     */
    public static synchronized void reloadAllLayers() {
        applyLayers(new LinkedHashMap<>(LAST_DATAPACK_ENTRIES));
    }

    private static synchronized void beginDatapackReload() {
        stagingEntries = new LinkedHashMap<>();
    }

    private static synchronized void acceptDatapackJson(String key, String json) {
        if (stagingEntries == null) {
            stagingEntries = new LinkedHashMap<>();
        }
        if (key != null && json != null) {
            stagingEntries.put(key, json);
        }
    }

    private static synchronized void finishDatapackReload() {
        LAST_DATAPACK_ENTRIES.clear();
        if (stagingEntries != null) {
            LAST_DATAPACK_ENTRIES.putAll(stagingEntries);
            stagingEntries = null;
        }
        applyLayers(new LinkedHashMap<>(LAST_DATAPACK_ENTRIES));
    }

    private static void applyLayers(Map<String, String> datapackEntries) {
        TransiteraApi.beginDatapackReload();
        int spiCount = TransiteraExtensions.reloadAll((providerId, err) ->
                LOGGER.warn("Transitera SPI extension '{}' failed during reload: {}", providerId, err.toString()));

        for (Map.Entry<String, String> entry : datapackEntries.entrySet()) {
            String key = entry.getKey();
            int sep = key.indexOf('|');
            if (sep <= 0) {
                continue;
            }
            String category = key.substring(0, sep);
            String sourceId = key.substring(sep + 1);
            try {
                DatapackCatalog.apply(category, sourceId, entry.getValue(),
                        net.neoforged.fml.ModList.get()::isLoaded, LOGGER::warn);
            } catch (Exception ex) {
                LOGGER.warn("Failed to parse Transitera datapack JSON {} ({}): {}", sourceId, category, ex.getMessage());
            }
        }

        TreraConfigLoader.reloadAndApply();
        TreraOptionalBridge.Loader.runReload();

        LOGGER.info(
                "Loaded Transitera registries: {} vehicles, {} RF chips, {} upgrades, {} battery fuels, {} SPI extensions",
                TransiteraApi.vehicles().all().size(),
                TransiteraApi.rfChips().all().size(),
                TransiteraApi.upgrades().all().size(),
                TransiteraApi.batteryFuels().all().size(),
                spiCount
        );
    }
}
