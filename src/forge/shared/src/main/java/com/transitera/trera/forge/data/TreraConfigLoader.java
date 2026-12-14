package com.transitera.trera.forge.data;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.api.catalog.LogisticsConfig;
import com.transitera.trera.forge.TransiteraForgeMod;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraftforge.fml.loading.FMLPaths;

/**
 * Loads and persists {@code config/trera/general.json} using bundled Gson and applies the resulting
 * {@link LogisticsConfig} to {@link TransiteraApi}.
 */
public final class TreraConfigLoader {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String CONFIG_DIR = "trera";
    private static final String CONFIG_FILE = "general.json";

    private TreraConfigLoader() {
    }

    /** Returns the resolved path to {@code config/trera/general.json}. */
    public static Path configPath() {
        return FMLPaths.CONFIGDIR.get().resolve(CONFIG_DIR).resolve(CONFIG_FILE);
    }

    /**
     * Reads {@code config/trera/general.json} (writing defaults if absent) and applies it to
     * {@link TransiteraApi}. When all values match {@link LogisticsConfig#DEFAULT}, clears the
     * explicit-config override flag so datapack/SPI registrations retain normal precedence.
     */
    public static LogisticsConfig reload() {
        Path path = configPath();
        if (!Files.isRegularFile(path)) {
            writeDefaultConfig(path);
            TransiteraApi.applyConfig(null);
            return LogisticsConfig.DEFAULT;
        }
        try {
            String raw = Files.readString(path, StandardCharsets.UTF_8);
            JsonElement parsed = JsonParser.parseString(raw);
            if (!parsed.isJsonObject()) {
                TransiteraForgeMod.LOGGER.warn("Ignoring malformed config at {}: root must be a JSON object", path);
                TransiteraApi.applyConfig(null);
                return LogisticsConfig.DEFAULT;
            }
            LogisticsConfig config = parseConfig(parsed.getAsJsonObject());
            TransiteraApi.applyConfig(config.equals(LogisticsConfig.DEFAULT) ? null : config);
            return config;
        } catch (Exception e) {
            TransiteraForgeMod.LOGGER.warn("Failed to read Transitera config at {}; using defaults", path, e);
            TransiteraApi.applyConfig(null);
            return LogisticsConfig.DEFAULT;
        }
    }

    private static void writeDefaultConfig(Path path) {
        try {
            Path parent = path.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            LogisticsConfig d = LogisticsConfig.DEFAULT;
            JsonObject obj = new JsonObject();
            obj.addProperty("energyCostMultiplier", d.energyCostMultiplier());
            obj.addProperty("speedMultiplier", d.speedMultiplier());
            obj.addProperty("chunkLoaderStandbyFePerTick", d.chunkLoaderStandbyFePerTick());
            obj.addProperty("commBaseStandbyFePerTick", d.commBaseStandbyFePerTick());
            obj.addProperty("terminalDispatchCostFe", d.terminalDispatchCostFe());
            obj.addProperty("waterPathfindMaxNodes", d.waterPathfindMaxNodes());
            obj.addProperty("defaultBoatOneWayFe", d.defaultBoatOneWayFe());
            obj.addProperty("defaultBoatOneWayBatteries", d.defaultBoatOneWayBatteries());
            obj.addProperty("droneBand1Fe", d.droneBand1Fe());
            obj.addProperty("droneBand2Fe", d.droneBand2Fe());
            obj.addProperty("droneBand3Fe", d.droneBand3Fe());
            obj.addProperty("allowCustomFluidWaterways", d.allowCustomFluidWaterways());
            obj.addProperty("enableMoneteraBridge", d.enableMoneteraBridge());
            Files.writeString(path, GSON.toJson(obj) + "\n", StandardCharsets.UTF_8);
        } catch (IOException e) {
            TransiteraForgeMod.LOGGER.warn("Unable to write default Transitera config to {}", path, e);
        }
    }

    private static LogisticsConfig parseConfig(JsonObject obj) {
        LogisticsConfig d = LogisticsConfig.DEFAULT;
        return LogisticsConfig.builder()
                .energyCostMultiplier(getDouble(obj, "energyCostMultiplier", "energy_cost_multiplier", d.energyCostMultiplier()))
                .speedMultiplier(getDouble(obj, "speedMultiplier", "speed_multiplier", d.speedMultiplier()))
                .chunkLoaderStandbyFePerTick(getDouble(obj, "chunkLoaderStandbyFePerTick", "chunk_loader_standby_fe_per_tick", d.chunkLoaderStandbyFePerTick()))
                .commBaseStandbyFePerTick(getDouble(obj, "commBaseStandbyFePerTick", "comm_base_standby_fe_per_tick", d.commBaseStandbyFePerTick()))
                .terminalDispatchCostFe(getDouble(obj, "terminalDispatchCostFe", "terminal_dispatch_cost_fe", d.terminalDispatchCostFe()))
                .waterPathfindMaxNodes(getInt(obj, "waterPathfindMaxNodes", "water_pathfind_max_nodes", d.waterPathfindMaxNodes()))
                .defaultBoatOneWayFe(getDouble(obj, "defaultBoatOneWayFe", "default_boat_one_way_fe", d.defaultBoatOneWayFe()))
                .defaultBoatOneWayBatteries(getInt(obj, "defaultBoatOneWayBatteries", "default_boat_one_way_batteries", d.defaultBoatOneWayBatteries()))
                .droneBand1Fe(getDouble(obj, "droneBand1Fe", "drone_band_1_fe", d.droneBand1Fe()))
                .droneBand2Fe(getDouble(obj, "droneBand2Fe", "drone_band_2_fe", d.droneBand2Fe()))
                .droneBand3Fe(getDouble(obj, "droneBand3Fe", "drone_band_3_fe", d.droneBand3Fe()))
                .allowCustomFluidWaterways(getBoolean(obj, "allowCustomFluidWaterways", "allow_custom_fluid_waterways", d.allowCustomFluidWaterways()))
                .enableMoneteraBridge(getBoolean(obj, "enableMoneteraBridge", "enable_monetera_bridge", d.enableMoneteraBridge()))
                .build();
    }

    private static double getDouble(JsonObject obj, String camel, String snake, double fallback) {
        JsonElement el = pick(obj, camel, snake);
        if (el != null && el.isJsonPrimitive() && el.getAsJsonPrimitive().isNumber()) {
            return el.getAsDouble();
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

    private static boolean getBoolean(JsonObject obj, String camel, String snake, boolean fallback) {
        JsonElement el = pick(obj, camel, snake);
        if (el != null && el.isJsonPrimitive() && el.getAsJsonPrimitive().isBoolean()) {
            return el.getAsBoolean();
        }
        return fallback;
    }

    private static JsonElement pick(JsonObject obj, String camel, String snake) {
        if (obj.has(camel)) {
            return obj.get(camel);
        }
        if (obj.has(snake)) {
            return obj.get(snake);
        }
        return null;
    }
}
