package com.transitera.trera.world;

import com.machinera.mhera.access.MachineAccessTarget;
import com.machinera.mhera.energy.graph.EnergyGraph.Ports;
import com.machinera.mhera.platform.CapabilityFacade.Face;
import com.machinera.mhera.power.WorldPowerPort;
import java.util.Set;
import net.minecraft.world.level.Level;

/** Reversible FE endpoint. Machinera applies the player's six face settings to native and cable I/O. */
public interface EnergyStationPort extends WorldPowerPort, MachineAccessTarget {
    Ports BIDIRECTIONAL = new Ports(Set.of(Face.values()), Set.of(Face.values()), false);

    /** Level and pending flight costs belong to the live block entity. */
    Level getLevel();

    /** Battery and fare scheduling for this station. */
    BatteryBays batteries();

    @Override
    default Ports energyPorts() {
        return BIDIRECTIONAL;
    }

    @Override
    default long maxExtract() {
        return maxReceive();
    }

    @Override
    default double offer() {
        Level level = getLevel();
        return level == null || batteries().waitingForPower(level.getGameTime()) ? 0 : Math.min(feStored(), maxExtract());
    }
}
