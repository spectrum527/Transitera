package com.transitera.trera.forge.data;

import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.api.TransiteraExtensions;
import com.transitera.trera.api.catalog.DatapackCatalog;
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.forge.TransiteraForgeMod;
import com.transitera.trera.forge.compat.TreraOptionalCompat;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraftforge.fml.ModList;

/**
 * Datapack reload listener loading Transitera catalog overlays from both built-in
 * {@code data/trera/{vehicles,rf_chips,upgrades}/*.json} and open addon/datapack namespaces
 * {@code data/<ns>/trera/{vehicles,rf_chips,upgrades,battery_fuels,navigable_fluids}/*.json}.
 *
 * <p>Enforces the four-layer precedence order: {@code built-in < SPI/API < datapack < config}.
 */
public final class TreraDataLoader implements ResourceManagerReloadListener {

    public static final TreraDataLoader INSTANCE = new TreraDataLoader();

    private static final AtomicLong RELOAD_GENERATION = new AtomicLong(1L);

    private TreraDataLoader() {
    }

    /** Returns a monotonically increasing reload epoch for station upgrade cache invalidation. */
    public static long reloadGeneration() {
        return RELOAD_GENERATION.get();
    }

    @Override
    public void onResourceManagerReload(ResourceManager resourceManager) {
        reloadFrom(resourceManager);
    }

    /**
     * Executes a full reload cycle: clears reloadable layers, replays SPI extensions, loads
     * datapack JSON overlays, re-applies {@code config/trera/general.json}, and refreshes optional
     * cross-ecosystem bridges.
     */
    public static void reloadFrom(ResourceManager resourceManager) {
        TransiteraApi.beginDatapackReload();
        TransiteraExtensions.reloadAll((id, err) ->
                TransiteraForgeMod.LOGGER.warn("Transitera extension '{}' failed during reload", id, err));

        if (resourceManager != null) {
            loadCategory(resourceManager, "vehicles", true, "vehicles");
            loadCategory(resourceManager, "trera/vehicles", false, "vehicles");

            loadCategory(resourceManager, "rf_chips", true, "rf_chips");
            loadCategory(resourceManager, "trera/rf_chips", false, "rf_chips");

            loadCategory(resourceManager, "upgrades", true, "upgrades");
            loadCategory(resourceManager, "trera/upgrades", false, "upgrades");

            loadCategory(resourceManager, "battery_fuels", true, "battery_fuels");
            loadCategory(resourceManager, "navigable_fluids", true, "navigable_fluids");
            loadCategory(resourceManager, "trera/battery_fuels", false, "battery_fuels");
            loadCategory(resourceManager, "trera/navigable_fluids", false, "navigable_fluids");
        }

        TreraConfigLoader.reload();
        RELOAD_GENERATION.incrementAndGet();
        TreraOptionalCompat.onReload();

        TransiteraForgeMod.LOGGER.info(
                "Reloaded Transitera catalogs (vehicles={}, rfChips={}, upgrades={}, fuels={}, extensions={})",
                TransiteraApi.vehicles().all().size(),
                TransiteraApi.rfChips().all().size(),
                TransiteraApi.upgrades().all().size(),
                TransiteraApi.batteryFuels().all().size(),
                TransiteraApi.loadedExtensionIds().size()
        );
    }

    private static void loadCategory(ResourceManager resources, String directory, boolean builtin, String category) {
        var files = resources.listResources(directory, loc -> loc.getPath().endsWith(".json")
                && (!builtin || LogisticsConstants.MOD_ID.equals(loc.getNamespace())));
        for (var location : files.keySet().stream().sorted().toList()) {
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(files.get(location).open(), StandardCharsets.UTF_8))) {
                DatapackCatalog.apply(category, location.toString(), reader.lines().collect(java.util.stream.Collectors.joining("\n")),
                        ModList.get()::isLoaded, TransiteraForgeMod.LOGGER::warn);
            } catch (Exception e) {
                TransiteraForgeMod.LOGGER.warn("Failed to parse Transitera datapack file {}", location, e);
            }
        }
    }
}
