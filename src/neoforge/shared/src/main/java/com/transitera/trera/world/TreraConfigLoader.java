package com.transitera.trera.world;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.api.catalog.LogisticsConfig;
import com.transitera.trera.core.LogisticsConstants;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Loads, creates, and applies Transitera's JSON runtime configuration at
 * {@code config/trera/general.json} into {@link TransiteraApi#applyConfig(LogisticsConfig)}.
 */
public final class TreraConfigLoader {

    private static final Logger LOGGER = LoggerFactory.getLogger(TreraConfigLoader.class);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private TreraConfigLoader() {
    }

    /** Returns the canonical {@code config/trera/general.json} path. */
    public static Path configPath() {
        return FMLPaths.CONFIGDIR.get().resolve(LogisticsConstants.MOD_ID).resolve("general.json");
    }

    /** Loads (or initializes) {@code config/trera/general.json} and applies it to {@link TransiteraApi}. */
    public static synchronized LogisticsConfig reloadAndApply() {
        LogisticsConfig loaded = loadOrCreate(configPath());
        if (loaded.equals(LogisticsConfig.DEFAULT)) {
            TransiteraApi.applyConfig(null);
        } else {
            TransiteraApi.applyConfig(loaded);
        }
        return TransiteraApi.config();
    }

    /** Loads {@link LogisticsConfig} from {@code path}, creating a default file if absent. */
    public static LogisticsConfig loadOrCreate(Path path) {
        try {
            if (Files.notExists(path)) {
                writeDefaultConfig(path);
                return LogisticsConfig.DEFAULT;
            }
            String raw = Files.readString(path, StandardCharsets.UTF_8);
            JsonElement parsed = JsonParser.parseString(raw);
            if (!parsed.isJsonObject()) {
                LOGGER.warn("Ignoring non-object config at {}; falling back to defaults", path);
                return LogisticsConfig.DEFAULT;
            }
            return parseConfig(parsed.getAsJsonObject());
        } catch (Exception ex) {
            LOGGER.warn("Failed to load Transitera config from {}; using defaults: {}", path, ex.getMessage());
            return LogisticsConfig.DEFAULT;
        }
    }

    private static void writeDefaultConfig(Path path) throws IOException {
        Path parent = path.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        JsonObject obj = serializeConfig(LogisticsConfig.DEFAULT);
        Files.writeString(path, GSON.toJson(obj) + "\n", StandardCharsets.UTF_8);
    }

    private static JsonObject serializeConfig(LogisticsConfig cfg) {
        JsonObject obj = new JsonObject();
        obj.addProperty("energyCostMultiplier", cfg.energyCostMultiplier());
        obj.addProperty("speedMultiplier", cfg.speedMultiplier());
        obj.addProperty("chunkLoaderStandbyEuPerTick", cfg.chunkLoaderStandbyEuPerTick());
        obj.addProperty("commBaseStandbyEuPerTick", cfg.commBaseStandbyEuPerTick());
        obj.addProperty("terminalDispatchCostEu", cfg.terminalDispatchCostEu());
        obj.addProperty("waterPathfindMaxNodes", cfg.waterPathfindMaxNodes());
        obj.addProperty("defaultBoatOneWayEu", cfg.defaultBoatOneWayEu());
        obj.addProperty("defaultBoatOneWayBatteries", cfg.defaultBoatOneWayBatteries());
        obj.addProperty("droneBand1Eu", cfg.droneBand1Eu());
        obj.addProperty("droneBand2Eu", cfg.droneBand2Eu());
        obj.addProperty("droneBand3Eu", cfg.droneBand3Eu());
        obj.addProperty("allowCustomFluidWaterways", cfg.allowCustomFluidWaterways());
        obj.addProperty("enableMoneteraBridge", cfg.enableMoneteraBridge());
        return obj;
    }

    private static LogisticsConfig parseConfig(JsonObject obj) {
        LogisticsConfig d = LogisticsConfig.DEFAULT;
        return LogisticsConfig.builder()
                .energyCostMultiplier(readDouble(obj, d.energyCostMultiplier(), "energyCostMultiplier", "energy_cost_multiplier"))
                .speedMultiplier(readDouble(obj, d.speedMultiplier(), "speedMultiplier", "speed_multiplier"))
                .chunkLoaderStandbyEuPerTick(readDouble(obj, d.chunkLoaderStandbyEuPerTick(),
                        "chunkLoaderStandbyEuPerTick", "chunk_loader_standby_eu_per_tick"))
                .commBaseStandbyEuPerTick(readDouble(obj, d.commBaseStandbyEuPerTick(),
                        "commBaseStandbyEuPerTick", "comm_base_standby_eu_per_tick"))
                .terminalDispatchCostEu(readDouble(obj, d.terminalDispatchCostEu(),
                        "terminalDispatchCostEu", "terminal_dispatch_cost_eu"))
                .waterPathfindMaxNodes(readInt(obj, d.waterPathfindMaxNodes(),
                        "waterPathfindMaxNodes", "water_pathfind_max_nodes"))
                .defaultBoatOneWayEu(readDouble(obj, d.defaultBoatOneWayEu(),
                        "defaultBoatOneWayEu", "default_boat_one_way_eu"))
                .defaultBoatOneWayBatteries(readInt(obj, d.defaultBoatOneWayBatteries(),
                        "defaultBoatOneWayBatteries", "default_boat_one_way_batteries"))
                .droneBand1Eu(readDouble(obj, d.droneBand1Eu(), "droneBand1Eu", "drone_band_1_eu"))
                .droneBand2Eu(readDouble(obj, d.droneBand2Eu(), "droneBand2Eu", "drone_band_2_eu"))
                .droneBand3Eu(readDouble(obj, d.droneBand3Eu(), "droneBand3Eu", "drone_band_3_eu"))
                .allowCustomFluidWaterways(readBool(obj, d.allowCustomFluidWaterways(),
                        "allowCustomFluidWaterways", "allow_custom_fluid_waterways"))
                .enableMoneteraBridge(readBool(obj, d.enableMoneteraBridge(),
                        "enableMoneteraBridge", "enable_monetera_bridge"))
                .build();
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

    private static int readInt(JsonObject obj, int fallback, String... keys) {
        for (String key : keys) {
            JsonElement el = obj.get(key);
            if (el != null && el.isJsonPrimitive() && el.getAsJsonPrimitive().isNumber()) {
                return el.getAsInt();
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
