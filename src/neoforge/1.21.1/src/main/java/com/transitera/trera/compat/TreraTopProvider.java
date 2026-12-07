package com.transitera.trera.compat;

import com.transitera.trera.blockentity.AbstractLogisticsStationBlockEntity;
import com.transitera.trera.blockentity.CommBaseStationBlockEntity;
import com.transitera.trera.core.LogisticsConstants;
import java.util.function.Function;
import mcjty.theoneprobe.api.IProbeHitData;
import mcjty.theoneprobe.api.IProbeInfo;
import mcjty.theoneprobe.api.IProbeInfoProvider;
import mcjty.theoneprobe.api.ITheOneProbe;
import mcjty.theoneprobe.api.ProbeMode;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * NeoForge 1.21.1 The One Probe provider displaying live Communication Base Station
 * online/offline status, EU/FE energy reading, and adjacent logistics stations.
 */
public final class TreraTopProvider implements IProbeInfoProvider {

    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(
            LogisticsConstants.MOD_ID,
            "comm_base_station"
    );

    /** IMC callback supplier consumed by The One Probe when {@code theoneprobe} is loaded. */
    public static Function<ITheOneProbe, Void> createCallback() {
        return probe -> {
            probe.registerProvider(new TreraTopProvider());
            return null;
        };
    }

    @Override
    public ResourceLocation getID() {
        return ID;
    }

    @Override
    public void addProbeInfo(
            ProbeMode mode,
            IProbeInfo info,
            Player player,
            Level level,
            BlockState state,
            IProbeHitData data
    ) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }
        if (serverLevel.getBlockEntity(data.getPos()) instanceof CommBaseStationBlockEntity comm) {
            for (Component line : TreraProbeHelper.buildCommStationLines(
                    comm.isOnline(),
                    comm.getStoredEu(),
                    comm.getMaxEu(),
                    comm.formatAdjacentComponent(serverLevel)
            )) {
                info.mcText(line);
            }
            for (Component extra : TreraTelemetryProvider.Registry.collectBlockLines(serverLevel, data.getPos(), comm)) {
                info.mcText(extra);
            }
        } else if (serverLevel.getBlockEntity(data.getPos()) instanceof AbstractLogisticsStationBlockEntity station) {
            for (Component line : TreraProbeHelper.buildStationLines(serverLevel, station)) {
                info.mcText(line);
            }
            for (Component extra : TreraTelemetryProvider.Registry.collectBlockLines(serverLevel, data.getPos(), station)) {
                info.mcText(extra);
            }
        }
    }
}
