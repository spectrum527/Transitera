package com.transitera.trera.world;

import com.transitera.trera.blockentity.CommBaseStationBlockEntity;
import com.transitera.trera.item.OperationTerminalItem;
import com.transitera.trera.item.TerminalLocator;
import com.transitera.trera.platform.TreraNative;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/** Small version bridge for the server-side terminal relay. */
final class TerminalPlatform {
    private TerminalPlatform() {}

    static String dimension(ServerLevel level) {
        return TreraNative.dimensionId(level);
    }

    static String blockId(ServerLevel level, BlockPos pos) {
        return TreraNative.blockId(level.getBlockState(pos));
    }

    static boolean ticking(ServerLevel level, BlockPos pos) {
        int x = pos.getX() >> 4;
        int z = pos.getZ() >> 4;
        return level.hasChunk(x, z) && TreraNative.isChunkEntityTicking(level, x, z);
    }

    static Boolean online(ServerLevel level, BlockPos pos) {
        if (!(level.getBlockEntity(pos) instanceof CommBaseStationBlockEntity comm) || comm.isRemoved()) return null;
        return comm.isOnline();
    }

    static AddonTerminals.Terminal find(ServerLevel level, ServerPlayer player, String id, BlockPos comm) {
        var found = TerminalLocator.findTerminalById(player, id).orElse(null);
        if (found == null || !OperationTerminalItem.isBoundTo(found.stack(), dimension(level), comm)) return null;
        var stack = found.stack();
        return new AddonTerminals.Terminal(OperationTerminalItem.getStoredFe(stack), () -> {
            OperationTerminalItem.deductDispatchCost(stack);
            found.markChanged().run();
        });
    }

    static void notify(ServerPlayer player, String key) {
        TreraNative.sendActionBar(player, Component.translatable(key));
    }
}
