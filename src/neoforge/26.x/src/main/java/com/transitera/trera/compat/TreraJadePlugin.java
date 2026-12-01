package com.transitera.trera.compat;

import com.transitera.trera.block.CargoStationBlock;
import com.transitera.trera.block.CommBaseStationBlock;
import com.transitera.trera.block.SmartPortBlock;
import com.transitera.trera.blockentity.AbstractLogisticsStationBlockEntity;
import com.transitera.trera.blockentity.CommBaseStationBlockEntity;
import com.transitera.trera.core.LogisticsConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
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
 * NeoForge 26.x Jade plugin syncing and rendering live Communication Base Station telemetry.
 */
@WailaPlugin
public final class TreraJadePlugin implements IWailaPlugin {

    private static final Identifier UID = Identifier.fromNamespaceAndPath(
            LogisticsConstants.MOD_ID,
            "comm_base_station"
    );
    private static final Identifier STATION_UID = Identifier.fromNamespaceAndPath(
            LogisticsConstants.MOD_ID,
            "station"
    );

    @Override
    public void register(IWailaCommonRegistration registration) {
        registration.registerBlockDataProvider(
                CommBaseStationServerProvider.INSTANCE, CommBaseStationBlockEntity.class);
        registration.registerBlockDataProvider(
                StationServerProvider.INSTANCE, AbstractLogisticsStationBlockEntity.class);
    }

    @Override
    public void registerClient(IWailaClientRegistration registration) {
        registration.registerBlockComponent(
                CommBaseStationClientProvider.INSTANCE, CommBaseStationBlock.class);
        registration.registerBlockComponent(StationClientProvider.INSTANCE, SmartPortBlock.class);
        registration.registerBlockComponent(StationClientProvider.INSTANCE, CargoStationBlock.class);
    }

    private enum StationServerProvider implements IServerDataProvider<BlockAccessor> {
        INSTANCE;

        @Override
        public Identifier getUid() {
            return STATION_UID;
        }

        @Override
        public void appendServerData(CompoundTag data, BlockAccessor accessor) {
            if (accessor.getLevel() instanceof ServerLevel serverLevel
                    && accessor.getBlockEntity() instanceof AbstractLogisticsStationBlockEntity station) {
                TreraProbeHelper.writeStationData(data, serverLevel, station);
            }
        }
    }

    private enum StationClientProvider implements IBlockComponentProvider {
        INSTANCE;

        @Override
        public Identifier getUid() {
            return STATION_UID;
        }

        @Override
        public void appendTooltip(ITooltip tooltip, BlockAccessor accessor, IPluginConfig config) {
            for (Component line : TreraProbeHelper.readStationLines(accessor.getServerData())) {
                tooltip.add(line);
            }
        }
    }

    private enum CommBaseStationServerProvider implements IServerDataProvider<BlockAccessor> {
        INSTANCE;

        @Override
        public Identifier getUid() {
            return UID;
        }

        @Override
        public void appendServerData(CompoundTag data, BlockAccessor accessor) {
            if (accessor.getLevel() instanceof ServerLevel serverLevel
                    && accessor.getBlockEntity() instanceof CommBaseStationBlockEntity comm) {
                TreraProbeHelper.writeCommStationData(data, serverLevel, comm);
            }
        }
    }

    private enum CommBaseStationClientProvider implements IBlockComponentProvider {
        INSTANCE;

        @Override
        public Identifier getUid() {
            return UID;
        }

        @Override
        public void appendTooltip(ITooltip tooltip, BlockAccessor accessor, IPluginConfig config) {
            for (Component line : TreraProbeHelper.readCommStationLines(accessor.getServerData())) {
                tooltip.add(line);
            }
        }
    }
}
