package com.transitera.trera.world;

import com.transitera.trera.core.StationType;
import com.transitera.trera.progress.ProgressPlatform;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/** Player-initiated departures only. Automated dispatch has no player to credit. */
public final class DispatchProgress {
    private DispatchProgress() {}

    /** Called after a successful launch and any remote terminal payment. */
    public static void record(ServerPlayer player, ServerLevel level, StationType type,
                              String destination, boolean remote) {
        if (type == StationType.SMART_PORT) {
            ProgressPlatform.award(player, "sailing", "dispatched");
        } else if (type == StationType.CARGO_STATION) {
            ProgressPlatform.award(player, "flying", "dispatched");
            if (!destination.isEmpty() && !destination.equals(TerminalPlatform.dimension(level))) {
                ProgressPlatform.award(player, "rift", "dispatched");
            }
        }
        if (remote) ProgressPlatform.award(player, "remote", "dispatched");
    }
}
