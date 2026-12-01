package com.transitera.trera.client;

import com.transitera.trera.network.TerminalSyncPayload;
import net.minecraft.client.Minecraft;

/**
 * Isolated client-only packet dispatch helpers (never loaded on dedicated servers).
 */
public final class TreraClientHandlers {

    private TreraClientHandlers() {
    }

    /** Opens or refreshes the Operation Terminal Selection GUI with fresh server data. */
    public static void handleTerminalSync(TerminalSyncPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (TreraScreenAccess.currentScreen(mc) instanceof OperationTerminalScreen screen) {
            screen.applySync(payload);
        } else if (payload.openScreen()) {
            TreraScreenAccess.setScreen(mc, new OperationTerminalScreen(payload));
        }
    }
}
