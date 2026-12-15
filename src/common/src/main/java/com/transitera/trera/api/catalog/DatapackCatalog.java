package com.transitera.trera.api.catalog;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.transitera.trera.api.RegistrationLayer;
import com.transitera.trera.api.TransiteraApi;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Loader-independent decoder. Resource files may only contribute removable overlays. */
public final class DatapackCatalog {
    private DatapackCatalog() {}

    /** Apply a single resource, honoring dependency checks on both wrappers and entries. */
    public static void apply(String category, String sourceId, String rawJson, Predicate<String> loaded,
                             Consumer<String> warning) {
        JsonElement rootEl = JsonParser.parseString(rawJson);
        List<JsonObject> objects = new ArrayList<>();
        boolean defaults = false;
        if (rootEl.isJsonArray()) {
            collectObjects(rootEl.getAsJsonArray(), objects);
        } else if (rootEl.isJsonObject()) {
            JsonObject root = rootEl.getAsJsonObject();
            if (!available(root, loaded)) return;
            defaults = builtIn(root);
            JsonArray arr = findArray(root, "entries", category, toCamel(category));
            if (arr != null) collectObjects(arr, objects);
            else objects.add(root);
        }
        for (JsonObject obj : objects) {
            if (!available(obj, loaded)) continue;
            // Generated default templates mirror Java defaults and must not mask SPI overrides.
            boolean preset = obj.has("layer") || obj.has("registration_layer") ? builtIn(obj) : defaults;
            try {
                RegistrationLayer layer = RegistrationLayer.DATAPACK;
                if (preset && lowerPriority(category, obj)) continue;
                switch (category) {
                    case "vehicles" -> applyVehicleEntry(obj, layer, preset);
                    case "rf_chips" -> applyRfChipEntry(obj, layer, preset);
                    case "upgrades" -> applyUpgradeEntry(obj, layer, preset);
                    case "battery_fuels" -> applyBatteryFuelEntry(obj, layer, preset);
                    case "navigable_fluids" -> applyNavigableFluidEntry(obj, layer);
                    default -> warning.accept("Unknown Transitera category " + category);
                }
            } catch (IllegalArgumentException | IllegalStateException invalid) {
                warning.accept("Skipping invalid entry in " + sourceId + ": " + invalid.getMessage());
            }
        }
    }

    private static boolean builtIn(JsonObject obj) {
        String layer = readString(obj, "", "layer", "registration_layer");
        return layer.equalsIgnoreCase("built_in") || layer.equalsIgnoreCase("builtin");
    }

    private static boolean lowerPriority(String category, JsonObject obj) {
        var current = switch (category) {
            case "vehicles" -> TransiteraApi.vehicles().layerOf(readString(obj, "", "vehicleId", "vehicle_id", "id"));
            case "rf_chips" -> TransiteraApi.rfChips().layerOf(readString(obj, "", "chipId", "chip_id", "id"));
            case "upgrades" -> TransiteraApi.upgrades().layerOf(readString(obj, "", "upgradeId", "upgrade_id", "id"));
            case "battery_fuels" -> TransiteraApi.batteryFuels().layerOf(readString(obj, "", "fuelId", "fuel_id", "id"));
            default -> java.util.Optional.<RegistrationLayer>empty();
        };
        return current.isPresent() && current.get() != RegistrationLayer.BUILT_IN;
    }

    private static boolean available(JsonObject obj, Predicate<String> loaded) {
        String mod = readString(obj, "", "requiredModId", "required_mod_id");
        return mod.isBlank() || loaded.test(mod);
    }

    private static Map<String, String> metadata(JsonObject obj, Map<String, String> defaults) {
        var result = new LinkedHashMap<>(defaults);
        if (obj.has("metadata") && obj.get("metadata").isJsonObject()) {
            for (var entry : obj.getAsJsonObject("metadata").entrySet()) {
                if (entry.getValue().isJsonPrimitive()) result.put(entry.getKey(), entry.getValue().getAsString());
            }
        }
        return result;
    }

    private static void applyVehicleEntry(JsonObject obj, RegistrationLayer layer, boolean preset) {
        String id = readString(obj, "", "vehicleId", "vehicle_id", "id");
        if (id.isEmpty()) {
            throw new IllegalArgumentException("Missing ID: vehicle entry without vehicleId");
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
                .metadata(metadata(obj, existing == null ? Map.of() : existing.metadata()))
                .build();
        if (!preset || !spec.equals(existing)) TransiteraApi.vehicles().register(layer, spec);
    }

    private static void applyRfChipEntry(JsonObject obj, RegistrationLayer layer, boolean preset) {
        String id = readString(obj, "", "chipId", "chip_id", "id");
        if (id.isEmpty()) {
            throw new IllegalArgumentException("Missing ID: RF chip entry without chipId");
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
                obj, existing != null && existing.isUnlimitedRange() && !obj.has("maxRange") && !obj.has("max_range"),
                "unlimitedRange", "unlimited_range");
        int maxRange = unlimited
                ? RfChipSpec.UNLIMITED_RANGE
                : readInt(obj, existing != null && !existing.isUnlimitedRange() ? existing.maxRange() : 256,
                        "maxRange", "max_range");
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
                .metadata(metadata(obj, existing == null ? Map.of() : existing.metadata()))
                .build();
        if (!preset || !spec.equals(existing)) TransiteraApi.rfChips().register(layer, spec);
    }

    private static void applyUpgradeEntry(JsonObject obj, RegistrationLayer layer, boolean preset) {
        String id = readString(obj, "", "upgradeId", "upgrade_id", "id");
        if (id.isEmpty()) {
            throw new IllegalArgumentException("Missing ID: upgrade entry without upgradeId");
        }
        if (isDisabled(obj)) {
            if (layer.isReloadable()) {
                TransiteraApi.upgrades().disable(layer, id);
            }
            return;
        }
        LogisticsUpgradeSpec existing = TransiteraApi.upgrades().get(id).orElse(null);
        String itemId = readString(obj, existing != null ? existing.itemId() : id, "itemId", "item_id");
        int ioUpgrades = readInt(
                obj, existing != null ? existing.ioUpgrades() : 0, "ioUpgrades", "io_upgrades");
        double energyBonus = readDouble(
                obj, existing != null ? existing.energyStorageBonusFe() : 0.0,
                "energyStorageBonusFe", "energy_storage_bonus_fe");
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
                obj, existing != null ? existing.chunkLoaderStandbyDrainFePerTick() : 0.0,
                "chunkLoaderStandbyDrainFePerTick", "chunk_loader_standby_drain_fe_per_tick");
        int maxStack = readInt(obj, existing != null ? existing.maxStack() : 64, "maxStack", "max_stack");

        var builder = LogisticsUpgradeSpec.builder(id, itemId)
                .ioUpgrades(ioUpgrades)
                .energyStorageBonusFe(energyBonus)
                .transferRateBonusPerTick(transferBonus)
                .speedBonus(speedBonus)
                .ejector(ejector)
                .advancedEjector(advEjector)
                .pulling(pulling)
                .advancedPulling(advPulling)
                .redstoneInverter(redstoneInv)
                .chunkLoader(chunkRadius, chunkDrain)
                .maxStack(maxStack)
                .metadata(metadata(obj, existing == null ? Map.of() : existing.metadata()));
        if (obj.has("roles") && obj.get("roles").isJsonArray()) {
            for (JsonElement role : obj.getAsJsonArray("roles")) {
                if (!role.isJsonPrimitive()) continue;
                try {
                    builder.addRole(LogisticsUpgradeSpec.UpgradeRole.valueOf(role.getAsString().trim().toUpperCase(Locale.ROOT)));
                } catch (IllegalArgumentException ignored) {
                    // An unrelated role added in a newer version must not invalidate known effects.
                }
            }
        } else if (existing != null && existing.hasRole(LogisticsUpgradeSpec.UpgradeRole.CUSTOM)) {
            builder.addRole(LogisticsUpgradeSpec.UpgradeRole.CUSTOM);
        }
        var spec = builder.build();
        if (!preset || !spec.equals(existing)) TransiteraApi.upgrades().register(layer, spec);
    }

    private static void applyBatteryFuelEntry(JsonObject obj, RegistrationLayer layer, boolean preset) {
        String id = readString(obj, "", "fuelId", "fuel_id", "id", "itemOrTagId", "item_or_tag_id", "itemId", "item_id");
        if (id.isEmpty()) {
            throw new IllegalArgumentException("Missing ID: battery fuel entry without fuelId");
        }
        if (isDisabled(obj)) {
            if (layer.isReloadable()) {
                TransiteraApi.batteryFuels().disable(layer, id);
            }
            return;
        }
        var existing = TransiteraApi.batteryFuels().get(id).orElse(null);
        String itemOrTag = readString(obj, existing == null ? id : existing.itemOrTagId(), "itemOrTagId", "item_or_tag_id", "itemId", "item_id");
        boolean isTag = readBool(obj, itemOrTag.startsWith("#"), "isTag", "is_tag");
        int batEq = readInt(obj, existing == null ? 1 : existing.batteryEquivalent(), "batteryEquivalent", "battery_equivalent");
        double feEq = readDouble(
                obj, existing == null ? batEq * BatteryFuelSpec.DEFAULT_SINGLE_BATTERY_FE_EQUIVALENT : existing.feEquivalent(), "feEquivalent", "fe_equivalent");
        BatteryFuelSpec spec = new BatteryFuelSpec(id, itemOrTag, isTag, batEq, feEq, metadata(obj, existing == null ? Map.of() : existing.metadata()));
        if (!preset || !spec.equals(existing)) TransiteraApi.batteryFuels().register(layer, spec);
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
        return readBool(obj, false, "disabled") || readBool(obj, false, "remove");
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
            } else if (el != null && el.isJsonPrimitive() && el.getAsJsonPrimitive().isString()) {
                // Forge also accepted shorthand arrays such as {"entries":["addon:oil"]}.
                var entry = new JsonObject();
                entry.addProperty("id", el.getAsString());
                out.add(entry);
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
