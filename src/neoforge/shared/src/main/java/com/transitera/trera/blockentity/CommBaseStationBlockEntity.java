package com.transitera.trera.blockentity;

import com.transitera.trera.TreraRegistries;
import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.api.remote.RemoteStationSnapshot;
import com.transitera.trera.api.remote.RemoteStationTarget;
import com.transitera.trera.block.CommBaseStationBlock;
import com.transitera.trera.core.BlockPos3i;
import com.transitera.trera.core.EnergyUnits;
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.core.FeInput;
import com.transitera.trera.core.StationType;
import com.transitera.trera.core.TerminalTargetResolver;
import com.transitera.trera.platform.TreraNative;
import com.transitera.trera.platform.TreraNbt;
import com.transitera.trera.platform.TreraStationBlockEntityBase;
import com.transitera.trera.world.LogisticsSavedData;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Communication relay powered by a shared 128 FE/t input on its six faces. */
public final class CommBaseStationBlockEntity extends TreraStationBlockEntityBase {

    private static final NonNullList<ItemStack> EMPTY_INVENTORY = NonNullList.withSize(0, ItemStack.EMPTY);

    private long storedFe;
    private final FeInput input = new FeInput(() -> storedFe, amount -> storedFe = amount,
            () -> LogisticsConstants.COMM_BASE_CAPACITY_FE, () -> LogisticsConstants.COMM_BASE_INPUT_FE_PER_TICK);
    /** All six faces delegate to one ledger and one transaction journal. */
    public final TreraNative.FePort fePort = new TreraNative.FePort(input, this);
    private boolean online = false;
    private boolean removalProcessed = false;

    public CommBaseStationBlockEntity(BlockPos pos, BlockState state) {
        super(TreraRegistries.COMM_BASE_STATION_BE.get(), pos, state);
    }

    @Override
    protected NonNullList<ItemStack> inventoryItems() {
        return EMPTY_INVENTORY;
    }

    @Override
    protected void onBeforeRemove(ServerLevel level, BlockPos pos) {
        if (removalProcessed) {
            return;
        }
        removalProcessed = true;
    }

    private static double standbyFePerTick() {
        return TransiteraApi.config().commBaseStandbyFePerTick();
    }

    /** Server tick draining standby power and synchronizing the {@code active} blockstate. */
    public void serverTick(ServerLevel level) {
        long standby = EnergyUnits.wholeFe(standbyFePerTick());
        if (storedFe >= standby) {
            storedFe = Math.max(0L, storedFe - standby);
            online = true;
            setChanged();
        } else {
            online = false;
        }

        BlockState state = getBlockState();
        if (!isRemoved()
                && state.hasProperty(CommBaseStationBlock.ACTIVE)
                && state.getValue(CommBaseStationBlock.ACTIVE) != online) {
            level.setBlock(worldPosition, state.setValue(CommBaseStationBlock.ACTIVE, online), Block.UPDATE_CLIENTS);
        }
    }

    /**
     * Returns {@code true} when this Communication Base Station is actively powered and online
     * (either paid standby this tick or freshly supplied with at least one standby tick of FE).
     */
    public boolean isOnline() {
        return !isRemoved()
                && (online || storedFe >= standbyFePerTick());
    }

    /** Returns the stored FE in the internal buffer ({@code 0..4,000}). */
    public int getStoredFe() { return EnergyUnits.display(storedFe); }

    public int getMaxFe() { return LogisticsConstants.COMM_BASE_CAPACITY_FE; }

    /** Scans all 6 face-adjacent positions in entity-ticking chunks for live Smart Ports and Cargo Stations. */
    public List<TerminalTargetResolver.AdjacentStationInfo> findAdjacentStations(ServerLevel level) {
        List<TerminalTargetResolver.AdjacentStationInfo> result = new ArrayList<>();
        for (Direction dir : Direction.values()) {
            BlockPos adjPos = worldPosition.relative(dir);
            int cx = adjPos.getX() >> 4;
            int cz = adjPos.getZ() >> 4;
            if (!level.hasChunk(cx, cz) || !TreraNative.isChunkEntityTicking(level, cx, cz)) {
                continue;
            }
            if (level.getBlockEntity(adjPos) instanceof AbstractLogisticsStationBlockEntity station
                    && !station.isRemoved()) {
                result.add(new TerminalTargetResolver.AdjacentStationInfo(
                        LogisticsSavedData.toPos3i(adjPos),
                        station.stationType(),
                        station.getStationName()
                ));
            }
        }
        return result;
    }

    /**
     * Scans all 6 face-adjacent positions in entity-ticking chunks for both native stations and
     * third-party {@link RemoteStationTarget}s resolved via {@link TransiteraApi#remoteStations()}.
     */
    public List<RemoteStationTarget> findAdjacentOpenStations(ServerLevel level) {
        List<RemoteStationTarget> result = new ArrayList<>();
        String dimId = TreraNative.dimensionId(level);
        for (Direction dir : Direction.values()) {
            BlockPos adjPos = worldPosition.relative(dir);
            int cx = adjPos.getX() >> 4;
            int cz = adjPos.getZ() >> 4;
            if (!level.hasChunk(cx, cz) || !TreraNative.isChunkEntityTicking(level, cx, cz)) {
                continue;
            }
            BlockEntity be = level.getBlockEntity(adjPos);
            if (be != null && be.isRemoved()) {
                continue;
            }
            String blockId = TreraNative.blockId(level.getBlockState(adjPos));
            Optional<RemoteStationTarget> resolved = TransiteraApi.remoteStations().resolve(
                    dimId,
                    LogisticsSavedData.toPos3i(adjPos),
                    blockId,
                    be
            );
            resolved.ifPresent(result::add);
        }
        return result;
    }

    /**
     * Builds a client-localized {@link Component} summarizing all adjacent logistics stations
     * (native and open third-party {@link RemoteStationTarget}s), or {@code null} if none are adjacent.
     */
    public Component formatAdjacentComponent(ServerLevel level) {
        List<TerminalTargetResolver.AdjacentStationInfo> stations = findAdjacentStations(level);
        List<RemoteStationTarget> openTargets = findAdjacentOpenStations(level);
        if (stations.isEmpty() && openTargets.isEmpty()) {
            return null;
        }
        Set<BlockPos3i> seen = new HashSet<>();
        MutableComponent combined = Component.empty();
        int count = 0;
        for (TerminalTargetResolver.AdjacentStationInfo info : stations) {
            seen.add(info.pos());
            if (count++ > 0) {
                combined.append(Component.literal(", "));
            }
            if (info.customName() != null && !info.customName().isBlank()) {
                combined.append(Component.literal(info.customName()));
            } else {
                String key = info.type() == StationType.SMART_PORT
                        ? "gui.trera.terminal.unnamed_port"
                        : "gui.trera.terminal.unnamed_cargo";
                combined.append(Component.translatable(
                        key, info.pos().x(), info.pos().y(), info.pos().z()
                ));
            }
        }
        for (RemoteStationTarget target : openTargets) {
            RemoteStationSnapshot snap = target.snapshot();
            if (snap == null || !seen.add(snap.pos())) {
                continue;
            }
            if (count++ > 0) {
                combined.append(Component.literal(", "));
            }
            combined.append(Component.literal(snap.displayTitle()));
        }
        return count == 0 ? null : combined;
    }

    /** Formats a comma-separated summary of adjacent logistics station names, or empty string if none. */
    public String formatAdjacentSummary(ServerLevel level) {
        Component comp = formatAdjacentComponent(level);
        return comp == null ? "" : comp.getString();
    }

    // --- Persistence ---

    @Override
    protected void saveStationTag(CompoundTag tag) {
        tag.putLong("fe", storedFe);
        tag.putBoolean("online", online);
    }

    @Override
    protected void loadStationTag(CompoundTag tag) {
        this.storedFe = Math.max(0L, TreraNbt.getLong(tag, "fe", 0L));
        this.online = TreraNbt.getBoolean(tag, "online", false);
    }

    @Override
    protected void saveClientSyncTag(CompoundTag tag) {
    }

    @Override
    protected void loadClientSyncTag(CompoundTag tag) {
    }
}
