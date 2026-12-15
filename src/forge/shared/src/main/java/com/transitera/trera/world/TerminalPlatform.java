package com.transitera.trera.world;

import com.transitera.trera.core.EnergyUnits;
import com.transitera.trera.forge.block.CommBaseStationBlockEntity;
import com.transitera.trera.forge.item.OperationTerminalItem;
import com.transitera.trera.forge.util.TerminalSessionService;
import com.transitera.trera.forge.util.TreraCoords;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/** Small version bridge for the server-side terminal relay. */
final class TerminalPlatform {
    private TerminalPlatform() {}

    static String dimension(ServerLevel level) {
        return level.dimension().location().toString();
    }

    static String blockId(ServerLevel level, BlockPos pos) {
        return TreraCoords.blockId(level.getBlockState(pos).getBlock());
    }

    static boolean ticking(ServerLevel level, BlockPos pos) {
        return TerminalSessionService.isChunkLoadedAndTicking(level, pos);
    }

    static Boolean online(ServerLevel level, BlockPos pos) {
        if (!(level.getBlockEntity(pos) instanceof CommBaseStationBlockEntity comm) || comm.isRemoved()) return null;
        return comm.isOnline();
    }

    static AddonTerminals.Terminal find(ServerLevel level, ServerPlayer player, String id, BlockPos comm) {
        var found = TerminalSessionService.findTerminal(player, id);
        if (found == null || !OperationTerminalItem.isBoundTo(found.stack(), dimension(level), comm)) return null;
        var stack = found.stack();
        return new AddonTerminals.Terminal(OperationTerminalItem.getStoredFe(stack), () -> {
            long fe = OperationTerminalItem.getStoredFe(stack);
            OperationTerminalItem.setStoredFe(stack, EnergyUnits.deductTerminalDispatch(fe));
            found.markDirty();
        });
    }

    static void notify(ServerPlayer player, String key) {
        player.displayClientMessage(Component.translatable(key), true);
    }
}
