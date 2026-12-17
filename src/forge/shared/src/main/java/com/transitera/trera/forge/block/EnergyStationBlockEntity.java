package com.transitera.trera.forge.block;

import com.machinera.mhera.power.EraMachineSupport;
import com.machinera.mhera.power.NativeEnergy;
import com.transitera.trera.core.DroneStationLayout;
import com.transitera.trera.core.StationType;
import com.transitera.trera.forge.TreraRegistries;
import com.transitera.trera.world.BatteryBays;
import com.transitera.trera.world.EnergyStationPort;
import java.util.EnumMap;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.energy.IEnergyStorage;

/** Six drone bays and two banks of 30 rechargeable batteries sharing the station's FE buffer. */
public final class EnergyStationBlockEntity extends CargoStationBlockEntity implements EnergyStationPort {
    private final EraMachineSupport network = new EraMachineSupport();
    private final BatteryBays batteries = new BatteryBays();

    @Override
    public BatteryBays batteries() {
        return batteries;
    }

    /** Creates a battery-only terminal with a separate persistent inventory layout. */
    public EnergyStationBlockEntity(BlockPos pos, BlockState state) {
        super(TreraRegistries.ENERGY_STATION_BE.get(), pos, state, DroneStationLayout.ENERGY);
    }

    @Override
    public DroneStationLayout layout() {
        return DroneStationLayout.ENERGY;
    }

    @Override
    public StationType stationType() {
        return StationType.ENERGY_STATION;
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel) network.connect(this);
    }

    @Override
    public void setRemoved() {
        network.disconnect(this);
        super.setRemoved();
    }

    @Override
    public void onChunkUnloaded() {
        network.disconnect(this);
        super.onChunkUnloaded();
    }

    @Override
    protected void tickPower(ServerLevel level, boolean triggered) {
        network.markTicked(level);
        batteries.tick(this, items, triggered);
    }

    @Override
    public boolean ranThisTick(ServerLevel level) {
        return network.ranThisTick(this, level);
    }

    @Override
    public long feStored() {
        return storedFe;
    }

    @Override
    public long feCapacity() {
        return maxCapacityFe();
    }

    @Override
    public long maxReceive() {
        return getEvaluatedUpgrades().inputFePerTick();
    }

    @Override
    public double receive(double offered) {
        long accepted = Math.max(0, Math.min((long) offered, feCapacity() - storedFe));
        if (accepted > 0) {
            storedFe += accepted;
            setChanged();
        }
        return accepted;
    }

    @Override
    public double draw(double requested) {
        long drawn = Math.max(0, Math.min((long) requested, storedFe));
        if (drawn > 0) {
            storedFe -= drawn;
            setChanged();
        }
        return drawn;
    }

    @Override
    public List<ItemStack> unloadIncomingCargo(ServerLevel level, List<ItemStack> incoming) {
        List<ItemStack> overflow = BatteryBays.unload(items, incoming);
        setChanged();
        return overflow;
    }

    private final EnumMap<Direction, LazyOptional<IEnergyStorage>> ports = new EnumMap<>(Direction.class);

    @Override
    public <T> LazyOptional<T> getCapability(Capability<T> cap, Direction side) {
        if (cap == ForgeCapabilities.ENERGY) {
            if (side == null || isRemoved()) return LazyOptional.empty();
            return ports.computeIfAbsent(side, face -> {
                IEnergyStorage view = NativeEnergy.port(this, face);
                return view == null ? LazyOptional.empty() : LazyOptional.of(() -> view);
            }).cast();
        }
        if (cap == ForgeCapabilities.ITEM_HANDLER && side == null) return LazyOptional.empty();
        return super.getCapability(cap, side);
    }

    @Override
    public void invalidateMachinePorts() {
        ports.values().forEach(LazyOptional::invalidate);
        ports.clear();
    }

    @Override
    public void invalidateCaps() {
        invalidateMachinePorts();
        super.invalidateCaps();
    }
}
