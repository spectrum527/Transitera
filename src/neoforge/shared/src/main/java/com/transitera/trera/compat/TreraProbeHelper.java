package com.transitera.trera.compat;

import com.transitera.trera.api.catalog.RfChipSpec;
import com.transitera.trera.api.remote.RemoteStationSnapshot;
import com.transitera.trera.api.remote.RemoteStationTarget;
import com.transitera.trera.blockentity.AbstractLogisticsStationBlockEntity;
import com.transitera.trera.blockentity.CargoStationBlockEntity;
import com.transitera.trera.blockentity.CommBaseStationBlockEntity;
import com.transitera.trera.blockentity.SmartPortBlockEntity;
import com.transitera.trera.core.BlockPos3i;
import com.transitera.trera.core.EnergyUnits;
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.core.StationType;
import com.transitera.trera.core.TerminalTargetResolver;
import com.transitera.trera.platform.TreraNbt;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Shared probe telemetry serialization and client-localized tooltip formatting used by
 * The One Probe, Jade, and WTHIT without importing any optional mod APIs.
 */
public final class TreraProbeHelper {

    public static final String KEY_PRESENT = "treraCommPresent";
    public static final String KEY_ONLINE = "treraCommOnline";
    public static final String KEY_EU = "treraCommEu";
    public static final String KEY_MAX_EU = "treraCommMaxEu";
    public static final String KEY_ADJACENT = "treraCommAdjacent";
    public static final String KEY_ADJACENT_LIST = "treraCommAdjList";

    public static final String KEY_ST_PRESENT = "treraStPresent";
    public static final String KEY_ST_IS_PORT = "treraStIsPort";
    public static final String KEY_ST_EU = "treraStEu";
    public static final String KEY_ST_MAX_EU = "treraStMaxEu";
    public static final String KEY_ST_TIER = "treraStTier";
    public static final String KEY_ST_PACKET = "treraStPacket";
    public static final String KEY_ST_CHUNK_ACTIVE = "treraStChunkActive";
    public static final String KEY_ST_HAS_CHUNK_UPG = "treraStHasChunkUpg";
    public static final String KEY_ST_BOAT_DOCKED = "treraStBoatDocked";
    public static final String KEY_ST_DRONES_READY = "treraStDronesReady";
    public static final String KEY_ST_RF_RANGE = "treraStRfRange";
    public static final String KEY_ST_STATUS = "treraStStatus";
    public static final String KEY_EXTRA_LINES = "treraExtraLines";

    private TreraProbeHelper() {
    }

    /** Encodes live Communication Base Station telemetry into {@code tag} on the server (locale-independent). */
    public static void writeCommStationData(
            CompoundTag tag,
            ServerLevel level,
            CommBaseStationBlockEntity comm
    ) {
        tag.putBoolean(KEY_PRESENT, true);
        tag.putBoolean(KEY_ONLINE, comm.isOnline());
        tag.putDouble(KEY_EU, comm.getStoredEu());
        tag.putDouble(KEY_MAX_EU, comm.getMaxEu());
        ListTag adjList = new ListTag();
        Set<BlockPos3i> seen = new HashSet<>();
        for (TerminalTargetResolver.AdjacentStationInfo info : comm.findAdjacentStations(level)) {
            seen.add(info.pos());
            CompoundTag entry = new CompoundTag();
            entry.putBoolean("port", info.type() == StationType.SMART_PORT);
            entry.putString("name", info.customName() == null ? "" : info.customName());
            entry.putInt("x", info.pos().x());
            entry.putInt("y", info.pos().y());
            entry.putInt("z", info.pos().z());
            adjList.add(entry);
        }
        for (RemoteStationTarget openTarget : comm.findAdjacentOpenStations(level)) {
            RemoteStationSnapshot snap = openTarget.snapshot();
            if (snap == null || !seen.add(snap.pos())) {
                continue;
            }
            CompoundTag entry = new CompoundTag();
            entry.putBoolean("port", false);
            entry.putString("name", snap.displayTitle());
            entry.putInt("x", snap.pos().x());
            entry.putInt("y", snap.pos().y());
            entry.putInt("z", snap.pos().z());
            adjList.add(entry);
        }
        tag.put(KEY_ADJACENT_LIST, adjList);
        writeExtraTelemetry(tag, level, comm);
    }

    /** Builds client-localized probe lines for a Communication Base Station from synced NBT data. */
    public static List<Component> readCommStationLines(CompoundTag tag) {
        if (tag == null || !TreraNbt.getBoolean(tag, KEY_PRESENT, false)) {
            return List.of();
        }
        boolean online = TreraNbt.getBoolean(tag, KEY_ONLINE, false);
        double eu = TreraNbt.getDouble(tag, KEY_EU, 0.0);
        double maxEu = TreraNbt.getDouble(tag, KEY_MAX_EU, LogisticsConstants.COMM_BASE_CAPACITY_EU);
        List<CompoundTag> adjEntries = TreraNbt.getCompoundList(tag, KEY_ADJACENT_LIST);
        List<Component> lines;
        if (!adjEntries.isEmpty()) {
            MutableComponent adjComp = Component.empty();
            for (int i = 0; i < adjEntries.size(); i++) {
                CompoundTag entry = adjEntries.get(i);
                if (i > 0) {
                    adjComp.append(Component.literal(", "));
                }
                String name = TreraNbt.getString(entry, "name", "");
                if (!name.isBlank()) {
                    adjComp.append(Component.literal(name));
                } else {
                    boolean isPort = TreraNbt.getBoolean(entry, "port", true);
                    String key = isPort ? "gui.trera.terminal.unnamed_port" : "gui.trera.terminal.unnamed_cargo";
                    adjComp.append(Component.translatable(
                            key,
                            TreraNbt.getInt(entry, "x", 0),
                            TreraNbt.getInt(entry, "y", 0),
                            TreraNbt.getInt(entry, "z", 0)
                    ));
                }
            }
            lines = new ArrayList<>(buildCommStationLines(online, eu, maxEu, adjComp));
        } else {
            String legacyAdjacent = TreraNbt.getString(tag, KEY_ADJACENT, "");
            lines = new ArrayList<>(buildCommStationLines(online, eu, maxEu, legacyAdjacent));
        }
        appendExtraTelemetry(tag, lines);
        return lines;
    }

    /**
     * Builds formatted status, FE energy (deduplicating raw EU which Machinera 3.0.0 already
     * renders for every {@code EuBuffer}), and adjacent station lines using a localized Component.
     */
    public static List<Component> buildCommStationLines(
            boolean online,
            double storedEu,
            double maxEu,
            Component adjacentComponent
    ) {
        Component statusLine = Component.translatable(
                online ? "probe.trera.comm.status_online" : "probe.trera.comm.status_offline"
        ).withStyle(online ? ChatFormatting.GREEN : ChatFormatting.RED);

        Component energyLine = Component.translatable(
                "probe.trera.comm.fe",
                EnergyUnits.euToFeFloor(storedEu),
                EnergyUnits.euToFeFloor(maxEu)
        ).withStyle(ChatFormatting.YELLOW);

        Component adjacentLine = adjacentComponent == null
                ? Component.translatable("probe.trera.comm.adjacent_none").withStyle(ChatFormatting.GRAY)
                : Component.translatable("probe.trera.comm.adjacent", adjacentComponent).withStyle(ChatFormatting.AQUA);

        return List.of(statusLine, energyLine, adjacentLine);
    }

    /** Builds formatted status, FE energy, and adjacent station lines directly from a string summary. */
    public static List<Component> buildCommStationLines(
            boolean online,
            double storedEu,
            double maxEu,
            String adjacentSummary
    ) {
        Component adj = (adjacentSummary == null || adjacentSummary.isBlank())
                ? null
                : Component.literal(adjacentSummary);
        return buildCommStationLines(online, storedEu, maxEu, adj);
    }

    /** Encodes live Smart Port or Cargo Station telemetry into {@code tag} on the server. */
    public static void writeStationData(
            CompoundTag tag,
            ServerLevel level,
            AbstractLogisticsStationBlockEntity station
    ) {
        tag.putBoolean(KEY_ST_PRESENT, true);
        tag.putBoolean(KEY_ST_IS_PORT, station instanceof SmartPortBlockEntity);
        tag.putDouble(KEY_ST_EU, station.getStoredEu());
        tag.putDouble(KEY_ST_MAX_EU, station.getMaxEu());
        tag.putInt(KEY_ST_TIER, station.getEvaluatedUpgrades().inputTier());
        tag.putInt(KEY_ST_PACKET, station.getEvaluatedUpgrades().packetLimitEu());
        tag.putBoolean(KEY_ST_CHUNK_ACTIVE, station.isChunkLoaderActive());
        tag.putBoolean(KEY_ST_HAS_CHUNK_UPG, station.getEvaluatedUpgrades().hasChunkLoader());
        tag.putString(KEY_ST_STATUS, station.getStatusKey());
        if (station instanceof SmartPortBlockEntity port) {
            tag.putBoolean(KEY_ST_BOAT_DOCKED, port.findDockedBoat(level).isPresent());
        } else if (station instanceof CargoStationBlockEntity cargo) {
            tag.putInt(KEY_ST_DRONES_READY, cargo.countReadyDrones());
            int maxRange = cargo.installedRfChipSpec().map(RfChipSpec::maxRange).orElse(0);
            tag.putInt(KEY_ST_RF_RANGE, maxRange);
        }
        writeExtraTelemetry(tag, level, station);
    }

    /** Builds client-localized probe lines for a Smart Port or Cargo Station from synced NBT data. */
    public static List<Component> readStationLines(CompoundTag tag) {
        if (tag == null || !TreraNbt.getBoolean(tag, KEY_ST_PRESENT, false)) {
            return List.of();
        }
        List<Component> lines = new ArrayList<>(buildStationLines(
                TreraNbt.getBoolean(tag, KEY_ST_IS_PORT, true),
                TreraNbt.getDouble(tag, KEY_ST_EU, 0.0),
                TreraNbt.getDouble(tag, KEY_ST_MAX_EU, LogisticsConstants.BASE_ENERGY_CAPACITY_EU),
                TreraNbt.getInt(tag, KEY_ST_TIER, LogisticsConstants.BASE_INPUT_TIER),
                TreraNbt.getInt(tag, KEY_ST_PACKET, LogisticsConstants.LV_PACKET_LIMIT_EU),
                TreraNbt.getBoolean(tag, KEY_ST_HAS_CHUNK_UPG, false),
                TreraNbt.getBoolean(tag, KEY_ST_CHUNK_ACTIVE, false),
                TreraNbt.getBoolean(tag, KEY_ST_BOAT_DOCKED, false),
                TreraNbt.getInt(tag, KEY_ST_DRONES_READY, 0),
                TreraNbt.getInt(tag, KEY_ST_RF_RANGE, 0),
                TreraNbt.getString(tag, KEY_ST_STATUS, "status.trera.ready")
        ));
        appendExtraTelemetry(tag, lines);
        return lines;
    }

    /** Builds live Smart Port or Cargo Station probe lines directly on the server (for TOP). */
    public static List<Component> buildStationLines(
            ServerLevel level,
            AbstractLogisticsStationBlockEntity station
    ) {
        boolean isPort = station instanceof SmartPortBlockEntity;
        boolean boatDocked = station instanceof SmartPortBlockEntity port && port.findDockedBoat(level).isPresent();
        int readyDrones = station instanceof CargoStationBlockEntity cargo ? cargo.countReadyDrones() : 0;
        int rfRange = station instanceof CargoStationBlockEntity cargo
                ? cargo.installedRfChipSpec().map(RfChipSpec::maxRange).orElse(0)
                : 0;
        return buildStationLines(
                isPort,
                station.getStoredEu(),
                station.getMaxEu(),
                station.getEvaluatedUpgrades().inputTier(),
                station.getEvaluatedUpgrades().packetLimitEu(),
                station.getEvaluatedUpgrades().hasChunkLoader(),
                station.isChunkLoaderActive(),
                boatDocked,
                readyDrones,
                rfRange,
                station.getStatusKey()
        );
    }

    private static List<Component> buildStationLines(
            boolean isPort,
            double storedEu,
            double maxEu,
            int tier,
            int packetLimit,
            boolean hasChunkUpgrade,
            boolean chunkActive,
            boolean boatDocked,
            int readyDrones,
            int rfRange,
            String statusKey
    ) {
        List<Component> lines = new ArrayList<>(4);
        // Raw EU is rendered automatically by Machinera 3.0.0's EuBuffer HUD provider; display tier/packet limit here.
        lines.add(Component.translatable(
                "probe.trera.station.tier",
                tier,
                packetLimit
        ).withStyle(ChatFormatting.YELLOW));

        if (isPort) {
            lines.add(Component.translatable(
                    boatDocked ? "gui.trera.berth_docked" : "gui.trera.berth_empty"
            ).withStyle(boatDocked ? ChatFormatting.GREEN : ChatFormatting.GRAY));
        } else {
            Component rfComp;
            if (rfRange == RfChipSpec.UNLIMITED_RANGE) {
                rfComp = Component.translatable("gui.trera.rf_range", "∞");
            } else if (rfRange > 0) {
                rfComp = Component.translatable("gui.trera.rf_range", rfRange);
            } else {
                rfComp = Component.translatable("gui.trera.rf_none");
            }
            lines.add(Component.translatable("gui.trera.flight_deck_ready", readyDrones)
                    .append(Component.literal(" | "))
                    .append(rfComp)
                    .withStyle(readyDrones > 0 && rfRange > 0 ? ChatFormatting.AQUA : ChatFormatting.GOLD));
        }

        if (hasChunkUpgrade || chunkActive) {
            lines.add(Component.translatable(
                    chunkActive ? "gui.trera.chunk_loader_active" : "gui.trera.chunk_loader_inactive"
            ).withStyle(chunkActive ? ChatFormatting.GREEN : ChatFormatting.RED));
        }

        String safeStatus = (statusKey == null || statusKey.isBlank()) ? "status.trera.ready" : statusKey;
        lines.add(Component.translatable("probe.trera.station.status", Component.translatable(safeStatus))
                .withStyle(safeStatus.contains(".failure.") ? ChatFormatting.RED : ChatFormatting.GRAY));
        return lines;
    }

    private static void writeExtraTelemetry(CompoundTag tag, ServerLevel level, BlockEntity be) {
        List<Component> extras = TreraTelemetryProvider.Registry.collectBlockLines(level, be.getBlockPos(), be);
        if (extras.isEmpty()) {
            return;
        }
        ListTag list = new ListTag();
        for (Component line : extras) {
            if (line == null) {
                continue;
            }
            String text = line.getString();
            if (!text.isBlank()) {
                CompoundTag entry = new CompoundTag();
                entry.putString("text", text);
                list.add(entry);
            }
        }
        if (!list.isEmpty()) {
            tag.put(KEY_EXTRA_LINES, list);
        }
    }

    private static void appendExtraTelemetry(CompoundTag tag, List<Component> target) {
        for (CompoundTag entry : TreraNbt.getCompoundList(tag, KEY_EXTRA_LINES)) {
            String text = TreraNbt.getString(entry, "text", "");
            if (!text.isBlank()) {
                target.add(Component.literal(text).withStyle(ChatFormatting.GRAY));
            }
        }
    }
}
