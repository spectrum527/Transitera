package com.transitera.trera.forge.network;

import com.transitera.trera.core.BlockPos3i;
import com.transitera.trera.core.CommStationStatus;
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.core.StationType;
import com.transitera.trera.core.TerminalTargetEntry;
import com.transitera.trera.forge.client.TreraClientHandlers;
import com.transitera.trera.forge.util.TreraCoords;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

/**
 * Server-to-client synchronization packet carrying live Operation Terminal energy, binding count,
 * and resolved target station rows. Strictly client-safe via {@link DistExecutor}.
 */
public record S2CTerminalSyncPacket(
        String terminalId,
        boolean openScreen,
        long storedFe,
        long maxFe,
        int boundCount,
        List<TerminalTargetEntry> entries
) {

    private static final int MAX_WIRE_ENTRIES = LogisticsConstants.TERMINAL_MAX_BINDINGS * 6;

    public S2CTerminalSyncPacket {
        terminalId = terminalId == null ? "" : terminalId;
        entries = entries == null ? List.of() : List.copyOf(entries);
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeUtf(terminalId, 64);
        buf.writeBoolean(openScreen);
        buf.writeVarLong(storedFe);
        buf.writeVarLong(maxFe);
        buf.writeVarInt(boundCount);

        int count = Math.min(entries.size(), MAX_WIRE_ENTRIES);
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            TerminalTargetEntry entry = entries.get(i);
            buf.writeBlockPos(TreraCoords.toMc(entry.commPos()));
            buf.writeUtf(entry.dimensionId(), 128);
            buf.writeBoolean(entry.hasStation());
            if (entry.hasStation()) {
                buf.writeBlockPos(TreraCoords.toMc(entry.stationPos()));
                buf.writeVarInt(entry.external() ? -1 : entry.stationType().ordinal());
            }
            buf.writeUtf(entry.stationName(), 64);
            buf.writeVarInt(entry.status().ordinal());
            buf.writeVarInt(entry.distance());
        }
    }

    public static S2CTerminalSyncPacket decode(FriendlyByteBuf buf) {
        String terminalId = buf.readUtf(64);
        boolean openScreen = buf.readBoolean();
        long storedFe = buf.readVarLong();
        long maxFe = buf.readVarLong();
        int boundCount = buf.readVarInt();

        int count = Math.min(Math.max(0, buf.readVarInt()), MAX_WIRE_ENTRIES);
        List<TerminalTargetEntry> entries = new ArrayList<>(count);
        StationType[] stationTypes = StationType.values();
        for (int i = 0; i < count; i++) {
            BlockPos3i commPos = TreraCoords.toCore(buf.readBlockPos());
            String dimId = buf.readUtf(128);
            boolean hasStation = buf.readBoolean();
            BlockPos3i stationPos = null;
            StationType stationType = null;
            if (hasStation) {
                stationPos = TreraCoords.toCore(buf.readBlockPos());
                int typeOrd = buf.readVarInt();
                stationType = (typeOrd >= 0 && typeOrd < stationTypes.length)
                        ? stationTypes[typeOrd]
                        : typeOrd == -1 ? null : StationType.SMART_PORT;
            }
            String stationName = buf.readUtf(64);
            CommStationStatus status = CommStationStatus.fromOrdinal(buf.readVarInt());
            int distance = Math.max(-1, buf.readVarInt());
            entries.add(new TerminalTargetEntry(
                    commPos,
                    dimId.isBlank() ? "minecraft:overworld" : dimId,
                    hasStation,
                    stationPos,
                    stationType,
                    stationName,
                    status,
                    distance, hasStation && stationType == null
            ));
        }
        return new S2CTerminalSyncPacket(terminalId, openScreen, storedFe, maxFe, boundCount, entries);
    }

    public static void handle(S2CTerminalSyncPacket packet, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT,
                () -> () -> TreraClientHandlers.handleTerminalSync(packet)
        ));
        ctx.setPacketHandled(true);
    }
}
