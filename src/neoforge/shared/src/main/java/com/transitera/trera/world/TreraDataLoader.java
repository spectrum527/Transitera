package com.transitera.trera.world;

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
import com.transitera.trera.compat.TreraOptionalBridge;
import com.transitera.trera.platform.TreraNative;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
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
                parseAndRegister(category, sourceId, entry.getValue());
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

    private static void parseAndRegister(String category, String sourceId, String rawJson) {
        JsonElement rootEl = JsonParser.parseString(rawJson);
        RegistrationLayer fileLayer = RegistrationLayer.DATAPACK;
        List<JsonObject> objects = new ArrayList<>();

        if (rootEl.isJsonArray()) {
            collectObjects(rootEl.getAsJsonArray(), objects);
        } else if (rootEl.isJsonObject()) {
            JsonObject root = rootEl.getAsJsonObject();
            fileLayer = parseLayer(readString(root, "", "layer"), RegistrationLayer.DATAPACK);
            JsonArray arr = findArray(root, "entries", category);
            if (arr != null) {
                collectObjects(arr, objects);
            } else {
                objects.add(root);
            }
        }

        for (JsonObject obj : objects) {
            RegistrationLayer entryLayer = parseLayer(readString(obj, "", "layer"), fileLayer);
            switch (category) {
                case "vehicles" -> applyVehicleEntry(obj, entryLayer, sourceId);
                case "rf_chips" -> applyRfChipEntry(obj, entryLayer, sourceId);
                case "upgrades" -> applyUpgradeEntry(obj, entryLayer, sourceId);
                case "battery_fuels" -> applyBatteryFuelEntry(obj, entryLayer, sourceId);
                case "navigable_fluids" -> applyNavigableFluidEntry(obj, entryLayer);
                default -> {
                }
            }
        }
    }

    private static void applyVehicleEntry(JsonObject obj, RegistrationLayer layer, String sourceId) {
        String id = readString(obj, "", "vehicleId", "vehicle_id", "id");
        if (id.isEmpty()) {
            LOGGER.warn("Skipping vehicle entry without vehicleId in {}", sourceId);
            return;
        }
        if (isDisabled(obj)) {
            if (layer.isReloadable()) {
                TransiteraApi.vehicles().disable(layer, id);
            }
            return;
        }
        VehicleSpec existing = TransiteraApi.vehicles().get(id).orElse(null);
        String itemId = readString(obj, existing != null ? existing.itemId() : id, "itemId", "item_id");
        String stationTypeId = readString(
                obj, existing != null ? existing.stationTypeId() : "trera:cargo_station", "stationTypeId", "station_type_id");
        String entityTypeId = readString(
                obj, existing != null ? existing.entityTypeId() : id, "entityTypeId", "entity_type_id");
        int cargoSlots = readInt(obj, existing != null ? existing.cargoSlots() : 12, "cargoSlots", "cargo_slots");
        double baseSpeed = readDouble(obj, existing != null ? existing.baseSpeed() : 0.50, "baseSpeed", "base_speed");
        double energyMult = readDouble(
                obj, existing != null ? existing.energyMultiplier() : 1.0, "energyMultiplier", "energy_multiplier");
        boolean airborne = readBool(obj, existing == null || existing.airborne(), "airborne");
        boolean rideable = readBool(
                obj, existing != null && existing.rideableWhenDocked(), "rideableWhenDocked", "rideable_when_docked");

        VehicleSpec spec = VehicleSpec.builder(id, itemId, stationTypeId)
                .entityTypeId(entityTypeId)
                .cargoSlots(cargoSlots)
                .baseSpeed(baseSpeed)
                .energyMultiplier(energyMult)
                .airborne(airborne)
                .rideableWhenDocked(rideable)
                .build();
        TransiteraApi.vehicles().register(layer, spec);
    }

    private static void applyRfChipEntry(JsonObject obj, RegistrationLayer layer, String sourceId) {
        String id = readString(obj, "", "chipId", "chip_id", "id");
        if (id.isEmpty()) {
            LOGGER.warn("Skipping RF chip entry without chipId in {}", sourceId);
            return;
        }
        if (isDisabled(obj)) {
            if (layer.isReloadable()) {
                TransiteraApi.rfChips().disable(layer, id);
            }
            return;
        }
        RfChipSpec existing = TransiteraApi.rfChips().get(id).orElse(null);
        String itemId = readString(obj, existing != null ? existing.itemId() : id, "itemId", "item_id");
        int tierIndex = readInt(obj, existing != null ? existing.tierIndex() : 1, "tierIndex", "tier_index");
        boolean unlimited = readBool(
                obj, existing != null && existing.isUnlimitedRange(), "unlimitedRange", "unlimited_range");
        int maxRange = unlimited
                ? RfChipSpec.UNLIMITED_RANGE
                : readInt(obj, existing != null ? existing.maxRange() : 256, "maxRange", "max_range");
        double energyMult = readDouble(
                obj, existing != null ? existing.energyCostMultiplier() : 1.0,
                "energyCostMultiplier", "energy_cost_multiplier");
        boolean crossDim = readBool(
                obj, existing != null && existing.crossDimension(), "crossDimension", "cross_dimension");

        RfChipSpec spec = RfChipSpec.builder(id, itemId)
                .tierIndex(tierIndex)
                .maxRange(maxRange)
                .energyCostMultiplier(energyMult)
                .crossDimension(crossDim)
                .build();
        TransiteraApi.rfChips().register(layer, spec);
    }

    private static void applyUpgradeEntry(JsonObject obj, RegistrationLayer layer, String sourceId) {
        String id = readString(obj, "", "upgradeId", "upgrade_id", "id");
        if (id.isEmpty()) {
            LOGGER.warn("Skipping upgrade entry without upgradeId in {}", sourceId);
            return;
        }
        if (isDisabled(obj)) {
            if (layer.isReloadable()) {
                TransiteraApi.upgrades().disable(layer, id);
            }
            return;
        }
        LogisticsUpgradeSpec existing = TransiteraApi.upgrades().get(id).orElse(null);
        String itemId = readString(obj, existing != null ? existing.itemId() : id, "itemId", "item_id");
        int transformerTiers = readInt(
                obj, existing != null ? existing.transformerTiers() : 0, "transformerTiers", "transformer_tiers");
        double energyBonus = readDouble(
                obj, existing != null ? existing.energyStorageBonusEu() : 0.0,
                "energyStorageBonusEu", "energy_storage_bonus_eu");
        int transferBonus = readInt(
                obj, existing != null ? existing.transferRateBonusPerTick() : 0,
                "transferRateBonusPerTick", "transfer_rate_bonus_per_tick");
        double speedBonus = readDouble(
                obj, existing != null ? existing.speedBonus() : 0.0, "speedBonus", "speed_bonus");
        boolean ejector = readBool(obj, existing != null && existing.ejector(), "ejector");
        boolean advEjector = readBool(
                obj, existing != null && existing.advancedEjector(), "advancedEjector", "advanced_ejector");
        boolean pulling = readBool(obj, existing != null && existing.pulling(), "pulling");
        boolean advPulling = readBool(
                obj, existing != null && existing.advancedPulling(), "advancedPulling", "advanced_pulling");
        boolean redstoneInv = readBool(
                obj, existing != null && existing.redstoneInverter(), "redstoneInverter", "redstone_inverter");
        int chunkRadius = readInt(
                obj, existing != null ? existing.chunkLoaderRadius() : 0,
                "chunkLoaderRadius", "chunk_loader_radius");
        double chunkDrain = readDouble(
                obj, existing != null ? existing.chunkLoaderStandbyDrainEuPerTick() : 0.0,
                "chunkLoaderStandbyDrainEuPerTick", "chunk_loader_standby_drain_eu_per_tick");
        int maxStack = readInt(obj, existing != null ? existing.maxStack() : 64, "maxStack", "max_stack");

        LogisticsUpgradeSpec spec = LogisticsUpgradeSpec.builder(id, itemId)
                .transformerTiers(transformerTiers)
                .energyStorageBonusEu(energyBonus)
                .transferRateBonusPerTick(transferBonus)
                .speedBonus(speedBonus)
                .ejector(ejector)
                .advancedEjector(advEjector)
                .pulling(pulling)
                .advancedPulling(advPulling)
                .redstoneInverter(redstoneInv)
                .chunkLoader(chunkRadius, chunkDrain)
                .maxStack(maxStack)
                .build();
        TransiteraApi.upgrades().register(layer, spec);
    }

    private static void applyBatteryFuelEntry(JsonObject obj, RegistrationLayer layer, String sourceId) {
        String id = readString(obj, "", "fuelId", "fuel_id", "itemOrTagId", "item_or_tag_id", "itemId", "item_id", "id");
        if (id.isEmpty()) {
            LOGGER.warn("Skipping battery fuel entry without fuelId in {}", sourceId);
            return;
        }
        if (isDisabled(obj)) {
            if (layer.isReloadable()) {
                TransiteraApi.batteryFuels().disable(layer, id);
            }
            return;
        }
        String itemOrTag = readString(obj, id, "itemOrTagId", "item_or_tag_id", "itemId", "item_id");
        boolean isTag = readBool(obj, itemOrTag.startsWith("#"), "isTag", "is_tag");
        int batEq = readInt(obj, 1, "batteryEquivalent", "battery_equivalent");
        double euEq = readDouble(
                obj, batEq * BatteryFuelSpec.DEFAULT_SINGLE_BATTERY_EU_EQUIVALENT, "euEquivalent", "eu_equivalent");
        BatteryFuelSpec spec = new BatteryFuelSpec(id, itemOrTag, isTag, batEq, euEq, Map.of());
        TransiteraApi.batteryFuels().register(layer, spec);
    }

    private static void applyNavigableFluidEntry(JsonObject obj, RegistrationLayer layer) {
        String fluidId = readString(obj, "", "fluidId", "fluid_id", "fluid", "id");
        if (fluidId.isEmpty()) {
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

    private static boolean isDisabled(JsonObject obj) {
        return readBool(obj, false, "disabled", "remove");
    }

    private static RegistrationLayer parseLayer(String raw, RegistrationLayer fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "built_in", "builtin" -> RegistrationLayer.BUILT_IN;
            case "spi_api", "spi", "api" -> RegistrationLayer.SPI_API;
            case "datapack" -> RegistrationLayer.DATAPACK;
            case "config" -> RegistrationLayer.CONFIG;
            default -> fallback;
        };
    }

    private static JsonArray findArray(JsonObject obj, String... keys) {
        for (String key : keys) {
            JsonElement el = obj.get(key);
            if (el != null && el.isJsonArray()) {
                return el.getAsJsonArray();
            }
        }
        return null;
    }

    private static void collectObjects(JsonArray array, List<JsonObject> out) {
        for (JsonElement el : array) {
            if (el != null && el.isJsonObject()) {
                out.add(el.getAsJsonObject());
            }
        }
    }

    private static String readString(JsonObject obj, String fallback, String... keys) {
        for (String key : keys) {
            JsonElement el = obj.get(key);
            if (el != null && el.isJsonPrimitive() && el.getAsJsonPrimitive().isString()) {
                String v = el.getAsString().trim();
                if (!v.isEmpty()) {
                    return v;
                }
            }
        }
        return fallback;
    }

    private static int readInt(JsonObject obj, int fallback, String... keys) {
        for (String key : keys) {
            JsonElement el = obj.get(key);
            if (el != null && el.isJsonPrimitive() && el.getAsJsonPrimitive().isNumber()) {
                return el.getAsInt();
            }
        }
        return fallback;
    }

    private static double readDouble(JsonObject obj, double fallback, String... keys) {
        for (String key : keys) {
            JsonElement el = obj.get(key);
            if (el != null && el.isJsonPrimitive() && el.getAsJsonPrimitive().isNumber()) {
                return el.getAsDouble();
            }
        }
        return fallback;
    }

    private static boolean readBool(JsonObject obj, boolean fallback, String... keys) {
        for (String key : keys) {
            JsonElement el = obj.get(key);
            if (el != null && el.isJsonPrimitive() && el.getAsJsonPrimitive().isBoolean()) {
                return el.getAsBoolean();
            }
        }
        return fallback;
    }
}
