package com.transitera.trera.forge.compat;

import com.transitera.trera.api.catalog.RfChipSpec;
import com.transitera.trera.api.remote.RemoteStationSnapshot;
import com.transitera.trera.core.EnergyUnits;
import com.transitera.trera.core.StationType;
import com.transitera.trera.core.UpgradeSummary;
import com.transitera.trera.forge.block.AbstractLogisticsStationBlockEntity;
import com.transitera.trera.forge.block.CargoStationBlockEntity;
import com.transitera.trera.forge.block.CommBaseStationBlock;
import com.transitera.trera.forge.block.CommBaseStationBlockEntity;
import com.transitera.trera.forge.block.SmartPortBlockEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Shared zero-dependency NBT serialization and localized tooltip builder for Communication Base
 * Station, Smart Port, and Cargo Station HUD probes (The One Probe, Jade, and WTHIT), including
 * open {@link TreraTelemetryProvider} lines and raw-FE deduplication against Machinera's
 * {@code EuBuffer} HUD probe.
 */
public final class CommProbeHelper {

    public static final String KEY_PRESENT = "treraCommProbe";
    public static final String KEY_ONLINE = "treraOnline";
    public static final String KEY_FE = "treraFe";
    public static final String KEY_MAX_FE = "treraMaxFe";
    public static final String KEY_ADJACENT = "treraAdj";
    public static final String KEY_EXTRA_TELEMETRY = "treraExtraTelemetry";

    public static final String KEY_STATION_PRESENT = "treraStationProbe";
    public static final String KEY_STATION_IS_PORT = "treraStationIsPort";
    public static final String KEY_STATION_FE = "treraStationFe";
    public static final String KEY_STATION_MAX_FE = "treraStationMaxFe";
    public static final String KEY_STATION_TIER = "treraStationTier";
    public static final String KEY_STATION_LIMIT = "treraStationLimit";
    public static final String KEY_STATION_STATUS = "treraStationStatus";
    public static final String KEY_STATION_CHUNK_LOADER = "treraStationChunkLoader";
    public static final String KEY_STATION_HAS_CHUNK_UPG = "treraStationHasChunkUpg";
    public static final String KEY_STATION_BOAT_DOCKED = "treraStationBoatDocked";
    public static final String KEY_STATION_DRONES_READY = "treraStationDronesReady";
    public static final String KEY_STATION_RF_RANGE = "treraStationRfRange";
    public static final String KEY_STATION_RF_UNLIMITED = "treraStationRfUnlimited";

    private CommProbeHelper() {
    }

    /** Writes server-authoritative Comm Base Station status, FE energy, adjacent stations, and extra telemetry into {@code tag}. */
    public static void writeProbeData(CompoundTag tag, ServerLevel level, CommBaseStationBlockEntity comm) {
        tag.putBoolean(KEY_PRESENT, true);
        tag.putBoolean(KEY_ONLINE, comm.isOnline());
        tag.putDouble(KEY_FE, comm.getStoredFe());
        tag.putDouble(KEY_MAX_FE, comm.maxCapacityFe());

        List<RemoteStationSnapshot> adjacent = comm.findAdjacentOpenStations(level);
        ListTag adjTag = new ListTag();
        for (RemoteStationSnapshot snap : adjacent) {
            CompoundTag entry = new CompoundTag();
            entry.putString("name", snap.customName());
            entry.putString("typeId", snap.stationTypeId());
            entry.putInt("type", snap.legacyStationType().map(Enum::ordinal).orElse(-1));
            entry.putInt("x", snap.pos().x());
            entry.putInt("y", snap.pos().y());
            entry.putInt("z", snap.pos().z());
            adjTag.add(entry);
        }
        tag.put(KEY_ADJACENT, adjTag);
        writeExtraTelemetry(tag, level, comm);
    }

    /** Returns {@code true} if {@code tag} carries serialized Comm Base Station probe data. */
    public static boolean hasProbeData(CompoundTag tag) {
        return tag != null && tag.getBoolean(KEY_PRESENT);
    }

    /** Builds localized tooltip lines directly on the server (used by The One Probe). */
    public static List<Component> buildProbeLines(ServerLevel level, CommBaseStationBlockEntity comm) {
        List<Component> lines = new ArrayList<>(4);
        lines.add(statusLine(comm.isOnline()));
        lines.add(feLine(comm.getStoredFe(), comm.maxCapacityFe()));

        List<RemoteStationSnapshot> adjacent = comm.findAdjacentOpenStations(level);
        if (adjacent.isEmpty()) {
            lines.add(Component.translatable("probe.trera.comm.adjacent_none").withStyle(ChatFormatting.GRAY));
        } else {
            lines.add(Component.translatable(
                    "probe.trera.comm.adjacent",
                    CommBaseStationBlock.formatAdjacentSnapshotList(adjacent)
            ).withStyle(ChatFormatting.AQUA));
        }
        TreraTelemetryProvider.Registry.collectBlockTelemetry(level, comm, lines);
        return lines;
    }

    /** Builds localized tooltip lines from synced server NBT (used by Jade and WTHIT). */
    public static List<Component> buildProbeLines(CompoundTag tag) {
        List<Component> lines = new ArrayList<>(4);
        lines.add(statusLine(tag.getBoolean(KEY_ONLINE)));
        lines.add(feLine(tag.getDouble(KEY_FE), tag.getDouble(KEY_MAX_FE)));

        ListTag adjTag = tag.getList(KEY_ADJACENT, Tag.TAG_COMPOUND);
        if (adjTag.isEmpty()) {
            lines.add(Component.translatable("probe.trera.comm.adjacent_none").withStyle(ChatFormatting.GRAY));
        } else {
            MutableComponent joined = Component.empty();
            StationType[] types = StationType.values();
            for (int i = 0; i < adjTag.size(); i++) {
                if (i > 0) {
                    joined.append(Component.literal(", "));
                }
                CompoundTag entry = adjTag.getCompound(i);
                String name = entry.getString("name");
                if (name != null && !name.isBlank()) {
                    joined.append(Component.literal(name));
                } else {
                    int ord = entry.getInt("type");
                    if (ord >= 0 && ord < types.length) {
                        StationType type = types[ord];
                        String key = type == StationType.SMART_PORT
                                ? "gui.trera.terminal.unnamed_port"
                                : "gui.trera.terminal.unnamed_cargo";
                        joined.append(Component.translatable(
                                key,
                                entry.getInt("x"),
                                entry.getInt("y"),
                                entry.getInt("z")
                        ));
                    } else {
                        String typeId = entry.getString("typeId");
                        joined.append(Component.literal(
                                (typeId.isBlank() ? "station" : typeId)
                                        + " (" + entry.getInt("x") + ", " + entry.getInt("y") + ", " + entry.getInt("z") + ")"
                        ));
                    }
                }
            }
            lines.add(Component.translatable("probe.trera.comm.adjacent", joined).withStyle(ChatFormatting.AQUA));
        }
        readExtraTelemetry(tag, lines);
        return lines;
    }

    private static Component statusLine(boolean online) {
        return Component.translatable(online ? "probe.trera.comm.status_online" : "probe.trera.comm.status_offline")
                .withStyle(online ? ChatFormatting.GREEN : ChatFormatting.RED);
    }

    private static Component feLine(double fe, double maxFe) {
        return Component.translatable(
                "probe.trera.comm.fe",
                Math.round(fe),
                Math.round(maxFe)
        ).withStyle(ChatFormatting.YELLOW);
    }

    /** Writes server-authoritative Smart Port / Cargo Station probe fields and custom telemetry into {@code tag}. */
    public static void writeStationProbeData(
            CompoundTag tag,
            @Nullable ServerLevel level,
            AbstractLogisticsStationBlockEntity station
    ) {
        UpgradeSummary.EvaluatedUpgrades upg = station.getEvaluatedUpgrades();
        boolean isPort = station instanceof SmartPortBlockEntity;
        tag.putBoolean(KEY_STATION_PRESENT, true);
        tag.putBoolean(KEY_STATION_IS_PORT, isPort);
        tag.putLong(KEY_STATION_FE, station.getStoredFe());
        tag.putLong(KEY_STATION_MAX_FE, station.maxCapacityFe());
        tag.putInt(KEY_STATION_TIER, upg.ioUpgrades());
        tag.putInt(KEY_STATION_LIMIT, upg.inputFePerTick());
        tag.putString(KEY_STATION_STATUS, station.getStatusKey());
        tag.putBoolean(KEY_STATION_CHUNK_LOADER, station.isChunkLoaderActive());
        tag.putBoolean(KEY_STATION_HAS_CHUNK_UPG, upg.hasChunkLoader());
        if (station instanceof SmartPortBlockEntity port) {
            tag.putBoolean(KEY_STATION_BOAT_DOCKED, level != null && port.findDockedBoat(level) != null);
        } else if (station instanceof CargoStationBlockEntity cargo) {
            tag.putInt(KEY_STATION_DRONES_READY, Integer.bitCount(cargo.getDockedBayMask()));
            Optional<RfChipSpec> chipOpt = cargo.getRfChipSpec();
            tag.putInt(KEY_STATION_RF_RANGE, chipOpt.map(RfChipSpec::maxRange).orElse(0));
            tag.putBoolean(KEY_STATION_RF_UNLIMITED, chipOpt.map(RfChipSpec::isUnlimitedRange).orElse(false));
        }
        if (level != null) {
            writeExtraTelemetry(tag, level, station);
        }
    }

    /** Overload kept for backwards compatibility when no level reference is supplied. */
    public static void writeStationProbeData(CompoundTag tag, AbstractLogisticsStationBlockEntity station) {
        writeStationProbeData(
                tag,
                station.getLevel() instanceof ServerLevel sl ? sl : null,
                station
        );
    }

    /** Returns {@code true} if {@code tag} carries serialized logistics station probe data. */
    public static boolean hasStationProbeData(CompoundTag tag) {
        return tag != null && tag.getBoolean(KEY_STATION_PRESENT);
    }

    /** Builds localized tooltip lines for a Smart Port or Cargo Station directly on the server (TOP). */
    public static List<Component> buildStationProbeLines(
            @Nullable ServerLevel level,
            AbstractLogisticsStationBlockEntity station
    ) {
        UpgradeSummary.EvaluatedUpgrades upg = station.getEvaluatedUpgrades();
        boolean isPort = station instanceof SmartPortBlockEntity;
        boolean boatDocked = station instanceof SmartPortBlockEntity port
                && level != null
                && port.findDockedBoat(level) != null;
        int readyDrones = station instanceof CargoStationBlockEntity cargo
                ? Integer.bitCount(cargo.getDockedBayMask())
                : 0;
        Optional<RfChipSpec> chipOpt = station instanceof CargoStationBlockEntity cargo
                ? cargo.getRfChipSpec()
                : Optional.empty();
        int rfRange = chipOpt.map(RfChipSpec::maxRange).orElse(0);
        boolean rfUnlimited = chipOpt.map(RfChipSpec::isUnlimitedRange).orElse(false);

        List<Component> lines = buildStationLines(
                isPort,
                station.getStoredFe(),
                station.maxCapacityFe(),
                upg.ioUpgrades(),
                upg.inputFePerTick(),
                upg.hasChunkLoader(),
                station.isChunkLoaderActive(),
                boatDocked,
                readyDrones,
                rfRange,
                rfUnlimited,
                station.getStatusKey()
        );
        if (level != null) {
            TreraTelemetryProvider.Registry.collectBlockTelemetry(level, station, lines);
        }
        return lines;
    }

    /** Overload kept for backwards compatibility when no level reference is supplied. */
    public static List<Component> buildStationProbeLines(AbstractLogisticsStationBlockEntity station) {
        return buildStationProbeLines(
                station.getLevel() instanceof ServerLevel sl ? sl : null,
                station
        );
    }

    /** Builds localized tooltip lines for a Smart Port or Cargo Station from synced NBT (Jade/WTHIT). */
    public static List<Component> buildStationProbeLines(CompoundTag tag) {
        List<Component> lines = buildStationLines(
                tag.getBoolean(KEY_STATION_IS_PORT),
                tag.getLong(KEY_STATION_FE),
                tag.getLong(KEY_STATION_MAX_FE),
                tag.getInt(KEY_STATION_TIER),
                tag.getInt(KEY_STATION_LIMIT),
                tag.getBoolean(KEY_STATION_HAS_CHUNK_UPG),
                tag.getBoolean(KEY_STATION_CHUNK_LOADER),
                tag.getBoolean(KEY_STATION_BOAT_DOCKED),
                tag.getInt(KEY_STATION_DRONES_READY),
                tag.getInt(KEY_STATION_RF_RANGE),
                tag.getBoolean(KEY_STATION_RF_UNLIMITED),
                tag.getString(KEY_STATION_STATUS)
        );
        readExtraTelemetry(tag, lines);
        return lines;
    }

    private static List<Component> buildStationLines(
            boolean isPort,
            long storedFe,
            long maxFe,
            int tier,
            int limit,
            boolean hasChunkUpgrade,
            boolean chunkLoaderActive,
            boolean boatDocked,
            int readyDrones,
            int rfRange,
            boolean rfUnlimited,
            String statusKey
    ) {
        List<Component> lines = new ArrayList<>(5);
        lines.add(Component.translatable(
                "probe.trera.station.energy",
                storedFe,
                maxFe,
                tier,
                limit
        ).withStyle(ChatFormatting.YELLOW));

        if (isPort) {
            lines.add(Component.translatable(
                    boatDocked ? "gui.trera.berth_docked" : "gui.trera.berth_empty"
            ).withStyle(boatDocked ? ChatFormatting.GREEN : ChatFormatting.GRAY));
        } else {
            Component rfComp;
            if (rfUnlimited) {
                rfComp = Component.translatable("gui.trera.rf_range", "∞");
            } else if (rfRange > 0) {
                rfComp = Component.translatable("gui.trera.rf_range", rfRange);
            } else {
                rfComp = Component.translatable("gui.trera.rf_none");
            }
            lines.add(Component.translatable("gui.trera.flight_deck_ready", readyDrones)
                    .append(Component.literal(" | "))
                    .append(rfComp)
                    .withStyle(readyDrones > 0 && (rfUnlimited || rfRange > 0) ? ChatFormatting.AQUA : ChatFormatting.GOLD));
        }

        if (hasChunkUpgrade || chunkLoaderActive) {
            lines.add(Component.translatable(
                    chunkLoaderActive ? "gui.trera.chunk_loader_active" : "gui.trera.chunk_loader_inactive"
            ).withStyle(chunkLoaderActive ? ChatFormatting.GREEN : ChatFormatting.RED));
        }

        String safeKey = (statusKey == null || statusKey.isBlank()) ? "status.trera.ready" : statusKey;
        lines.add(Component.translatable(
                "probe.trera.station.status",
                Component.translatable(safeKey)
        ).withStyle(safeKey.contains(".failure.") ? ChatFormatting.RED : ChatFormatting.GRAY));
        return lines;
    }

    private static void writeExtraTelemetry(CompoundTag tag, ServerLevel level, BlockEntity be) {
        List<Component> extra = new ArrayList<>();
        TreraTelemetryProvider.Registry.collectBlockTelemetry(level, be, extra);
        if (be instanceof TreraTelemetryProvider provider) {
            provider.writeTreraTelemetryNbt(level, tag);
        }
        if (!extra.isEmpty()) {
            ListTag serialized = new ListTag();
            for (Component line : extra) {
                if (line != null) {
                    serialized.add(StringTag.valueOf(Component.Serializer.toJson(line)));
                }
            }
            tag.put(KEY_EXTRA_TELEMETRY, serialized);
        }
    }

    private static void readExtraTelemetry(CompoundTag tag, List<Component> out) {
        if (!tag.contains(KEY_EXTRA_TELEMETRY, Tag.TAG_LIST)) {
            return;
        }
        ListTag serialized = tag.getList(KEY_EXTRA_TELEMETRY, Tag.TAG_STRING);
        for (int i = 0; i < serialized.size(); i++) {
            String json = serialized.getString(i);
            if (!json.isBlank()) {
                try {
                    Component parsed = Component.Serializer.fromJson(json);
                    if (parsed != null) {
                        out.add(parsed);
                    }
                } catch (Exception ignored) {
                    // Skip malformed third-party JSON telemetry safely.
                }
            }
        }
    }
}
