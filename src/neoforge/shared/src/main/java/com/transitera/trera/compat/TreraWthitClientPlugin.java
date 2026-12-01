package com.transitera.trera.compat;

import com.transitera.trera.block.CargoStationBlock;
import com.transitera.trera.block.CommBaseStationBlock;
import com.transitera.trera.block.SmartPortBlock;
import mcp.mobius.waila.api.IBlockAccessor;
import mcp.mobius.waila.api.IBlockComponentProvider;
import mcp.mobius.waila.api.IClientRegistrar;
import mcp.mobius.waila.api.IPluginConfig;
import mcp.mobius.waila.api.ITooltip;
import mcp.mobius.waila.api.IWailaClientPlugin;
import net.minecraft.network.chat.Component;

/**
 * Shared NeoForge WTHIT client plugin rendering Communication Base Station, Smart Port,
 * and Cargo Station telemetry across 1.21.1, 26.1.2, and 26.2.
 */
public final class TreraWthitClientPlugin implements IWailaClientPlugin {

    @Override
    public void register(IClientRegistrar registrar) {
        registrar.body(CommBaseStationComponentProvider.INSTANCE, CommBaseStationBlock.class);
        registrar.body(StationComponentProvider.INSTANCE, SmartPortBlock.class);
        registrar.body(StationComponentProvider.INSTANCE, CargoStationBlock.class);
    }

    private enum CommBaseStationComponentProvider implements IBlockComponentProvider {
        INSTANCE;

        @Override
        public void appendBody(ITooltip tooltip, IBlockAccessor accessor, IPluginConfig config) {
            for (Component line : TreraProbeHelper.readCommStationLines(accessor.getData().raw())) {
                tooltip.addLine(line);
            }
        }
    }

    private enum StationComponentProvider implements IBlockComponentProvider {
        INSTANCE;

        @Override
        public void appendBody(ITooltip tooltip, IBlockAccessor accessor, IPluginConfig config) {
            for (Component line : TreraProbeHelper.readStationLines(accessor.getData().raw())) {
                tooltip.addLine(line);
            }
        }
    }
}
