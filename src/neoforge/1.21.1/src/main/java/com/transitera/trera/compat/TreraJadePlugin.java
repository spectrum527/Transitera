package com.transitera.trera.compat;

import com.transitera.trera.block.CargoStationBlock;
import com.transitera.trera.block.CommBaseStationBlock;
import com.transitera.trera.block.SmartPortBlock;
import com.transitera.trera.blockentity.AbstractLogisticsStationBlockEntity;
import com.transitera.trera.blockentity.CommBaseStationBlockEntity;
import com.transitera.trera.core.LogisticsConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.IBlockComponentProvider;
import snownee.jade.api.IServerDataProvider;
import snownee.jade.api.ITooltip;
import snownee.jade.api.IWailaClientRegistration;
import snownee.jade.api.IWailaCommonRegistration;
import snownee.jade.api.IWailaPlugin;
import snownee.jade.api.WailaPlugin;
import snownee.jade.api.config.IPluginConfig;

/**
 * NeoForge 1.21.1 Jade plugin syncing and rendering live Communication Base Station telemetry.
 */
@WailaPlugin
public final class TreraJadePlugin implements IWailaPlugin {

    private static final ResourceLocation UID = ResourceLocation.fromNamespaceAndPath(
            LogisticsConstants.MOD_ID,
            "comm_base_station"
    );
    private static final ResourceLocation STATION_UID = ResourceLocation.fromNamespaceAndPath(
            LogisticsConstants.MOD_ID,
            "station"
    );

    @Override
    public void register(IWailaCommonRegistration registration) {
        registration.registerBlockDataProvider(CommBaseStationProvider.INSTANCE, CommBaseStationBlockEntity.class);
        registration.registerBlockDataProvider(StationProvider.INSTANCE, AbstractLogisticsStationBlockEntity.class);
    }

    @Override
    public void registerClient(IWailaClientRegistration registration) {
        registration.registerBlockComponent(CommBaseStationProvider.INSTANCE, CommBaseStationBlock.class);
        registration.registerBlockComponent(StationProvider.INSTANCE, SmartPortBlock.class);
        registration.registerBlockComponent(StationProvider.INSTANCE, CargoStationBlock.class);
    }

    private enum StationProvider implements IBlockComponentProvider, IServerDataProvider<BlockAccessor> {
        INSTANCE;

        @Override
        public ResourceLocation getUid() {
            return STATION_UID;
        }

        @Override
        public void appendServerData(CompoundTag data, BlockAccessor accessor) {
            if (accessor.getLevel() instanceof ServerLevel serverLevel
                    && accessor.getBlockEntity() instanceof AbstractLogisticsStationBlockEntity station) {
                TreraProbeHelper.writeStationData(data, serverLevel, station);
            }
        }

        @Override
        public void appendTooltip(ITooltip tooltip, BlockAccessor accessor, IPluginConfig config) {
            for (Component line : TreraProbeHelper.readStationLines(accessor.getServerData())) {
                tooltip.add(line);
            }
        }
    }

    private enum CommBaseStationProvider implements IBlockComponentProvider, IServerDataProvider<BlockAccessor> {
        INSTANCE;

        @Override
        public ResourceLocation getUid() {
            return UID;
        }

        @Override
        public void appendServerData(CompoundTag data, BlockAccessor accessor) {
            if (accessor.getLevel() instanceof ServerLevel serverLevel
                    && accessor.getBlockEntity() instanceof CommBaseStationBlockEntity comm) {
                TreraProbeHelper.writeCommStationData(data, serverLevel, comm);
            }
        }

        @Override
        public void appendTooltip(ITooltip tooltip, BlockAccessor accessor, IPluginConfig config) {
            for (Component line : TreraProbeHelper.readCommStationLines(accessor.getServerData())) {
                tooltip.add(line);
            }
        }
    }
}
