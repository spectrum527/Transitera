package com.transitera.trera.forge.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.transitera.trera.api.RegistrationLayer;
import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.api.TransiteraExtensions;
import com.transitera.trera.api.catalog.BatteryFuelSpec;
import com.transitera.trera.api.catalog.LogisticsUpgradeSpec;
import com.transitera.trera.api.catalog.RfChipSpec;
import com.transitera.trera.api.catalog.VehicleSpec;
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.forge.TransiteraForgeMod;
import com.transitera.trera.forge.compat.TreraOptionalCompat;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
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
            loadCategory(resourceManager, "vehicles", true, "vehicles", TreraDataLoader::applyVehicleEntry);
            loadCategory(resourceManager, "trera/vehicles", false, "vehicles", TreraDataLoader::applyVehicleEntry);

            loadCategory(resourceManager, "rf_chips", true, "rf_chips", TreraDataLoader::applyRfChipEntry);
            loadCategory(resourceManager, "trera/rf_chips", false, "rf_chips", TreraDataLoader::applyRfChipEntry);

            loadCategory(resourceManager, "upgrades", true, "upgrades", TreraDataLoader::applyUpgradeEntry);
            loadCategory(resourceManager, "trera/upgrades", false, "upgrades", TreraDataLoader::applyUpgradeEntry);

            loadCategory(resourceManager, "trera/battery_fuels", false, "battery_fuels", TreraDataLoader::applyBatteryFuelEntry);
            loadCategory(resourceManager, "trera/navigable_fluids", false, "navigable_fluids", TreraDataLoader::applyNavigableFluidEntry);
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

    @FunctionalInterface
    private interface EntryConsumer {
        void accept(RegistrationLayer layer, JsonObject entry);
    }

    private static void loadCategory(
            ResourceManager resourceManager,
            String directory,
            boolean treraNamespaceOnly,
            String arrayKey,
            EntryConsumer consumer
    ) {
        Map<ResourceLocation, Resource> found = resourceManager.listResources(
                directory,
                loc -> loc.getPath().endsWith(".json")
                        && (!treraNamespaceOnly || LogisticsConstants.MOD_ID.equals(loc.getNamespace()))
        );
        if (found.isEmpty()) {
            return;
        }
        List<Map.Entry<ResourceLocation, Resource>> sorted = new ArrayList<>(found.entrySet());
        sorted.sort(Comparator.comparing(e -> e.getKey().toString()));

        for (Map.Entry<ResourceLocation, Resource> pair : sorted) {
            ResourceLocation location = pair.getKey();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(pair.getValue().open(), StandardCharsets.UTF_8))) {
                JsonElement rootEl = JsonParser.parseReader(reader);
                if (!rootEl.isJsonObject()) {
                    continue;
                }
                JsonObject root = rootEl.getAsJsonObject();
                if (!isRequiredModLoaded(root)) {
                    continue;
                }
                RegistrationLayer fileLayer = parseLayer(getString(root, "layer", "registration_layer", null));
                List<JsonObject> entries = extractEntries(root, arrayKey);
                for (JsonObject entry : entries) {
                    if (!isRequiredModLoaded(entry)) {
                        continue;
                    }
                    RegistrationLayer entryLayer = entry.has("layer") || entry.has("registration_layer")
                            ? parseLayer(getString(entry, "layer", "registration_layer", null))
                            : fileLayer;
                    try {
                        consumer.accept(entryLayer, entry);
                    } catch (Exception ex) {
                        TransiteraForgeMod.LOGGER.warn("Skipping invalid entry in {}: {}", location, ex.getMessage());
                    }
                }
            } catch (Exception e) {
                TransiteraForgeMod.LOGGER.warn("Failed to parse Transitera datapack file {}", location, e);
            }
        }
    }

    private static void applyVehicleEntry(RegistrationLayer layer, JsonObject obj) {
        String vehicleId = getString(obj, "vehicleId", "vehicle_id", getString(obj, "id", "id", ""));
        if (vehicleId.isBlank()) {
            return;
        }
        if (isDisabled(obj)) {
            if (layer.isReloadable()) {
                TransiteraApi.vehicles().disable(layer, vehicleId);
            }
            return;
        }
        String itemId = getString(obj, "itemId", "item_id", vehicleId);
        String stationTypeId = getString(obj, "stationTypeId", "station_type_id", LogisticsConstants.CARGO_STATION_ID);
        String entityTypeId = getString(obj, "entityTypeId", "entity_type_id", vehicleId);
        int cargoSlots = getInt(obj, "cargoSlots", "cargo_slots", 12);
        double baseSpeed = getDouble(obj, "baseSpeed", "base_speed", 0.50);
        double energyMultiplier = getDouble(obj, "energyMultiplier", "energy_multiplier", 1.0);
        boolean airborne = getBoolean(obj, "airborne", "airborne", true);
        boolean rideable = getBoolean(obj, "rideableWhenDocked", "rideable_when_docked", false);
        Map<String, String> metadata = extractMetadata(obj);

        VehicleSpec spec = VehicleSpec.builder(vehicleId, itemId, stationTypeId)
                .entityTypeId(entityTypeId)
                .cargoSlots(cargoSlots)
                .baseSpeed(baseSpeed)
                .energyMultiplier(energyMultiplier)
                .airborne(airborne)
                .rideableWhenDocked(rideable)
                .metadata(metadata)
                .build();
        TransiteraApi.vehicles().register(layer, spec);
    }

    private static void applyRfChipEntry(RegistrationLayer layer, JsonObject obj) {
        String chipId = getString(obj, "chipId", "chip_id", getString(obj, "id", "id", ""));
        if (chipId.isBlank()) {
            return;
        }
        if (isDisabled(obj)) {
            if (layer.isReloadable()) {
                TransiteraApi.rfChips().disable(layer, chipId);
            }
            return;
        }
        String itemId = getString(obj, "itemId", "item_id", chipId);
        int tierIndex = getInt(obj, "tierIndex", "tier_index", 1);
        boolean unlimited = getBoolean(obj, "unlimitedRange", "unlimited_range", false);
        int maxRange = unlimited ? RfChipSpec.UNLIMITED_RANGE : getInt(obj, "maxRange", "max_range", 256);
        double energyMult = getDouble(obj, "energyCostMultiplier", "energy_cost_multiplier", 1.0);
        boolean crossDim = getBoolean(obj, "crossDimension", "cross_dimension", false);
        Map<String, String> metadata = extractMetadata(obj);

        RfChipSpec spec = RfChipSpec.builder(chipId, itemId)
                .tierIndex(tierIndex)
                .maxRange(maxRange)
                .energyCostMultiplier(energyMult)
                .crossDimension(crossDim)
                .metadata(metadata)
                .build();
        TransiteraApi.rfChips().register(layer, spec);
    }

    private static void applyUpgradeEntry(RegistrationLayer layer, JsonObject obj) {
        String upgradeId = getString(obj, "upgradeId", "upgrade_id", getString(obj, "id", "id", ""));
        if (upgradeId.isBlank()) {
            return;
        }
        if (isDisabled(obj)) {
            if (layer.isReloadable()) {
                TransiteraApi.upgrades().disable(layer, upgradeId);
            }
            return;
        }
        String itemId = getString(obj, "itemId", "item_id", upgradeId);
        LogisticsUpgradeSpec.Builder builder = LogisticsUpgradeSpec.builder(upgradeId, itemId)
                .transformerTiers(getInt(obj, "transformerTiers", "transformer_tiers", 0))
                .energyStorageBonusEu(getDouble(obj, "energyStorageBonusEu", "energy_storage_bonus_eu", 0.0))
                .transferRateBonusPerTick(getInt(obj, "transferRateBonusPerTick", "transfer_rate_bonus_per_tick", 0))
                .speedBonus(getDouble(obj, "speedBonus", "speed_bonus", 0.0))
                .ejector(getBoolean(obj, "ejector", "ejector", false))
                .advancedEjector(getBoolean(obj, "advancedEjector", "advanced_ejector", false))
                .pulling(getBoolean(obj, "pulling", "pulling", false))
                .advancedPulling(getBoolean(obj, "advancedPulling", "advanced_pulling", false))
                .redstoneInverter(getBoolean(obj, "redstoneInverter", "redstone_inverter", false))
                .chunkLoader(
                        getInt(obj, "chunkLoaderRadius", "chunk_loader_radius", 0),
                        getDouble(obj, "chunkLoaderStandbyDrainEuPerTick", "chunk_loader_standby_drain_eu_per_tick", 0.0)
                )
                .maxStack(getInt(obj, "maxStack", "max_stack", 64))
                .metadata(extractMetadata(obj));

        JsonElement rolesEl = obj.get("roles");
        if (rolesEl != null && rolesEl.isJsonArray()) {
            for (JsonElement roleEl : rolesEl.getAsJsonArray()) {
                if (roleEl.isJsonPrimitive()) {
                    try {
                        builder.addRole(LogisticsUpgradeSpec.UpgradeRole.valueOf(
                                roleEl.getAsString().trim().toUpperCase(Locale.ROOT)));
                    } catch (IllegalArgumentException ignored) {
                        // Ignore unknown role names for forward compatibility.
                    }
                }
            }
        }
        TransiteraApi.upgrades().register(layer, builder.build());
    }

    private static void applyBatteryFuelEntry(RegistrationLayer layer, JsonObject obj) {
        String fuelId = getString(obj, "fuelId", "fuel_id", getString(obj, "id", "id", ""));
        String itemOrTag = getString(obj, "itemOrTagId", "item_or_tag_id", getString(obj, "itemId", "item_id", fuelId));
        if (fuelId.isBlank()) {
            fuelId = itemOrTag;
        }
        if (fuelId.isBlank()) {
            return;
        }
        if (isDisabled(obj)) {
            if (layer.isReloadable()) {
                TransiteraApi.batteryFuels().disable(layer, fuelId);
            }
            return;
        }
        int credit = getInt(obj, "batteryEquivalent", "battery_equivalent", 1);
        double euEq = getDouble(obj, "euEquivalent", "eu_equivalent", BatteryFuelSpec.DEFAULT_SINGLE_BATTERY_EU_EQUIVALENT);
        boolean isTag = getBoolean(obj, "isTag", "is_tag", itemOrTag.trim().startsWith("#"));
        BatteryFuelSpec spec = new BatteryFuelSpec(fuelId, itemOrTag, isTag, credit, euEq, extractMetadata(obj));
        TransiteraApi.batteryFuels().register(layer, spec);
    }

    private static void applyNavigableFluidEntry(RegistrationLayer layer, JsonObject obj) {
        String fluidId = getString(obj, "fluidId", "fluid_id", getString(obj, "id", "id", ""));
        if (fluidId.isBlank()) {
            return;
        }
        if (isDisabled(obj)) {
            if (layer.isReloadable()) {
                TransiteraApi.navigableFluids().disableFluid(layer, fluidId);
            }
            return;
        }
        TransiteraApi.navigableFluids().registerFluid(layer, fluidId);
    }

    private static List<JsonObject> extractEntries(JsonObject root, String categoryKey) {
        List<JsonObject> result = new ArrayList<>();
        String[] candidateArrays = new String[]{"entries", categoryKey, toCamel(categoryKey)};
        for (String key : candidateArrays) {
            if (key != null && root.has(key) && root.get(key).isJsonArray()) {
                JsonArray arr = root.getAsJsonArray(key);
                for (JsonElement el : arr) {
                    if (el.isJsonObject()) {
                        result.add(el.getAsJsonObject());
                    } else if (el.isJsonPrimitive() && el.getAsJsonPrimitive().isString()) {
                        JsonObject wrapped = new JsonObject();
                        wrapped.addProperty("id", el.getAsString());
                        result.add(wrapped);
                    }
                }
                return result;
            }
        }
        result.add(root);
        return result;
    }

    private static boolean isRequiredModLoaded(JsonObject obj) {
        String req = getString(obj, "requiredModId", "required_mod_id", "");
        if (req.isBlank()) {
            return true;
        }
        return ModList.get() != null && ModList.get().isLoaded(req);
    }

    private static boolean isDisabled(JsonObject obj) {
        return getBoolean(obj, "disabled", "disabled", false)
                || getBoolean(obj, "remove", "remove", false);
    }

    private static RegistrationLayer parseLayer(String raw) {
        if (raw == null || raw.isBlank()) {
            return RegistrationLayer.DATAPACK;
        }
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "built_in", "builtin" -> RegistrationLayer.BUILT_IN;
            case "spi", "spi_api", "api" -> RegistrationLayer.SPI_API;
            case "config" -> RegistrationLayer.CONFIG;
            default -> RegistrationLayer.DATAPACK;
        };
    }

    private static Map<String, String> extractMetadata(JsonObject obj) {
        if (!obj.has("metadata") || !obj.get("metadata").isJsonObject()) {
            return Map.of();
        }
        Map<String, String> meta = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : obj.getAsJsonObject("metadata").entrySet()) {
            if (entry.getValue().isJsonPrimitive()) {
                meta.put(entry.getKey(), entry.getValue().getAsString());
            }
        }
        return meta;
    }

    private static String toCamel(String snake) {
        if (snake == null || !snake.contains("_")) {
            return snake;
        }
        StringBuilder sb = new StringBuilder();
        boolean upper = false;
        for (char c : snake.toCharArray()) {
            if (c == '_') {
                upper = true;
            } else {
                sb.append(upper ? Character.toUpperCase(c) : c);
                upper = false;
            }
        }
        return sb.toString();
    }

    private static String getString(JsonObject obj, String camel, String snake, String fallback) {
        JsonElement el = pick(obj, camel, snake);
        if (el != null && el.isJsonPrimitive()) {
            return el.getAsString();
        }
        return fallback;
    }

    private static int getInt(JsonObject obj, String camel, String snake, int fallback) {
        JsonElement el = pick(obj, camel, snake);
        if (el != null && el.isJsonPrimitive() && el.getAsJsonPrimitive().isNumber()) {
            return el.getAsInt();
        }
        return fallback;
    }

    private static double getDouble(JsonObject obj, String camel, String snake, double fallback) {
        JsonElement el = pick(obj, camel, snake);
        if (el != null && el.isJsonPrimitive() && el.getAsJsonPrimitive().isNumber()) {
            return el.getAsDouble();
        }
        return fallback;
    }

    private static boolean getBoolean(JsonObject obj, String camel, String snake, boolean fallback) {
        JsonElement el = pick(obj, camel, snake);
        if (el != null && el.isJsonPrimitive() && el.getAsJsonPrimitive().isBoolean()) {
            return el.getAsBoolean();
        }
        return fallback;
    }

    private static JsonElement pick(JsonObject obj, String camel, String snake) {
        if (camel != null && obj.has(camel)) {
            return obj.get(camel);
        }
        if (snake != null && obj.has(snake)) {
            return obj.get(snake);
        }
        return null;
    }
}
