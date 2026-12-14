package com.transitera.trera.forge.block;

import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.api.remote.RemoteStationSnapshot;
import com.transitera.trera.api.remote.RemoteStationTarget;
import com.transitera.trera.core.EnergyUnits;
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.core.FeInput;
import com.transitera.trera.core.StationType;
import com.transitera.trera.core.TerminalTargetResolver;
import com.transitera.trera.forge.TreraRegistries;
import com.transitera.trera.forge.util.TreraCoords;
import com.transitera.trera.forge.util.TerminalSessionService;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.energy.IEnergyStorage;

/** Communication relay powered by a shared 128 FE/t input on its six faces. */
public class CommBaseStationBlockEntity extends BlockEntity {


    private long storedFe;
    private final FeInput input = new FeInput(() -> storedFe, amount -> storedFe = amount,
            () -> LogisticsConstants.COMM_BASE_CAPACITY_FE, () -> LogisticsConstants.COMM_BASE_INPUT_FE_PER_TICK);
    private LazyOptional<IEnergyStorage> energyCap = LazyOptional.of(this::createEnergyStorage);
    private boolean online = false;


    public CommBaseStationBlockEntity(BlockPos pos, BlockState state) {
        super(TreraRegistries.COMM_BASE_STATION_BE.get(), pos, state);
    }

    // --- Lifecycle ---

    @Override
    public void invalidateCaps() {
        super.invalidateCaps();
        this.energyCap.invalidate();
    }

    @Override
    public void reviveCaps() {
        super.reviveCaps();
        this.energyCap = LazyOptional.of(this::createEnergyStorage);
    }

    @Override
    public <T> LazyOptional<T> getCapability(Capability<T> cap, @Nullable Direction side) {
        if (!this.remove && cap == ForgeCapabilities.ENERGY && side != null) {
            return this.energyCap.cast();
        }
        return super.getCapability(cap, side);
    }

    // --- Server Tick ---

    /** Authoritative server-side standby drain and online/ACTIVE state synchronization. */
    public void serverTick(ServerLevel level) {

        long standbyDrain = EnergyUnits.wholeFe(TransiteraApi.config().commBaseStandbyFePerTick());
        if (this.storedFe >= standbyDrain) {
            this.storedFe = Math.max(0L, this.storedFe - standbyDrain);
            this.online = true;
            setChanged();
        } else {
            this.online = false;
        }

        syncActiveBlockState(level);
    }

    private void syncActiveBlockState(ServerLevel level) {
        BlockState state = getBlockState();
        if (state.hasProperty(CommBaseStationBlock.ACTIVE)
                && state.getValue(CommBaseStationBlock.ACTIVE) != this.online) {
            level.setBlock(
                    this.worldPosition,
                    state.setValue(CommBaseStationBlock.ACTIVE, this.online),
                    Block.UPDATE_CLIENTS
            );
        }
    }

    // --- Adjacency ---

    /**
     * Scans all 6 block faces ({@link Direction#values()}) without forcing unloaded chunks to load,
     * returning metadata for every face-adjacent {@link SmartPortBlockEntity} and {@link CargoStationBlockEntity}.
     */
    public List<TerminalTargetResolver.AdjacentStationInfo> findAdjacentStations(ServerLevel level) {
        List<TerminalTargetResolver.AdjacentStationInfo> found = new ArrayList<>(6);
        for (Direction dir : Direction.values()) {
            BlockPos neighborPos = this.worldPosition.relative(dir);
            if (!TerminalSessionService.isChunkLoadedAndTicking(level, neighborPos)) {
                continue;
            }
            BlockEntity be = level.getBlockEntity(neighborPos);
            if (be instanceof SmartPortBlockEntity port) {
                found.add(new TerminalTargetResolver.AdjacentStationInfo(
                        TreraCoords.toCore(neighborPos),
                        StationType.SMART_PORT,
                        port.getStationName()
                ));
            } else if (be instanceof CargoStationBlockEntity cargo) {
                found.add(new TerminalTargetResolver.AdjacentStationInfo(
                        TreraCoords.toCore(neighborPos),
                        StationType.CARGO_STATION,
                        cargo.getStationName()
                ));
            }
        }
        return List.copyOf(found);
    }

    /**
     * Scans all 6 block faces without forcing unloaded chunks to load, resolving both native
     * Transitera stations and any third-party {@link RemoteStationTarget} / registered
     * {@link com.transitera.trera.api.remote.RemoteStationAdapter} via {@link TransiteraApi#remoteStations()}.
     */
    public List<RemoteStationSnapshot> findAdjacentOpenStations(ServerLevel level) {
        String dimId = level.dimension().location().toString();
        List<RemoteStationSnapshot> found = new ArrayList<>(6);
        for (Direction dir : Direction.values()) {
            BlockPos neighborPos = this.worldPosition.relative(dir);
            if (!TerminalSessionService.isChunkLoadedAndTicking(level, neighborPos)) {
                continue;
            }
            BlockState state = level.getBlockState(neighborPos);
            BlockEntity be = level.getBlockEntity(neighborPos);
            String blockId = TreraCoords.blockId(state.getBlock());
            Optional<RemoteStationTarget> target = TransiteraApi.remoteStations().resolve(
                    dimId,
                    TreraCoords.toCore(neighborPos),
                    blockId,
                    be
            );
            if (target.isPresent()) {
                RemoteStationSnapshot snap = target.get().snapshot();
                if (snap != null) {
                    found.add(snap);
                }
            }
        }
        return List.copyOf(found);
    }

    // --- Energy Accessors ---

    /** Returns current stored FE in {@code [0, COMM_BASE_CAPACITY_FE]}. */
    public long getStoredFe() {
        return this.storedFe;
    }

    /** Returns maximum FE capacity ({@value LogisticsConstants#COMM_BASE_CAPACITY_FE}). */
    public long maxCapacityFe() {
        return LogisticsConstants.COMM_BASE_CAPACITY_FE;
    }

    /**
     * Returns {@code true} when this Communication Base Station is actively powered online
     * (either ran its last tick powered or holds at least one standby tick of FE).
     */
    public boolean isOnline() {
        long standbyDrain = EnergyUnits.wholeFe(TransiteraApi.config().commBaseStandbyFePerTick());
        return this.online || (this.storedFe >= standbyDrain);
    }

    private IEnergyStorage createEnergyStorage() {
        return new IEnergyStorage() {
            @Override
            public int receiveEnergy(int offered, boolean simulate) {
                if (isRemoved() || !(level instanceof ServerLevel server)) {
                    return 0;
                }
                int accepted = input.receive(server.getGameTime(), offered, simulate);
                if (!simulate && accepted > 0) {
                    setChanged();
                }
                return accepted;
            }

            @Override public int extractEnergy(int amount, boolean simulate) { return 0; }
            @Override public int getEnergyStored() { return EnergyUnits.display(input.stored()); }
            @Override public int getMaxEnergyStored() { return EnergyUnits.display(input.capacity()); }
            @Override public boolean canExtract() { return false; }
            @Override public boolean canReceive() { return !isRemoved(); }
        };
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putLong("fe", storedFe);
        tag.putBoolean("Online", this.online);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        this.storedFe = Math.max(0L, tag.getLong("fe"));
        this.online = tag.getBoolean("Online");
    }
}
