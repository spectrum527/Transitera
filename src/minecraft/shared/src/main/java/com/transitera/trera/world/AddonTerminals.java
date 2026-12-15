package com.transitera.trera.world;

import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.api.remote.RemoteStationAction;
import com.transitera.trera.api.remote.RemoteStationRegistry.TerminalTarget;
import com.transitera.trera.api.remote.RemoteStationSnapshot;
import com.transitera.trera.core.BlockPos3i;
import com.transitera.trera.core.CommBinding;
import com.transitera.trera.core.DispatchFailure;
import com.transitera.trera.core.EnergyUnits;
import com.transitera.trera.core.RemoteDisconnectReason;
import com.transitera.trera.core.TerminalTargetEntry;
import com.transitera.trera.core.TerminalTargetResolver;
import com.transitera.trera.core.TerminalTargetResolver.OpenCommProbeResult;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Server-thread relay for third-party menus. Never grants a distance bypass to a local menu. */
public final class AddonTerminals {
    private static final Map<ServerPlayer, Session> SESSIONS = new WeakHashMap<>();

    private AddonTerminals() {}

    private record Session(String dimension, BlockPos comm, BlockPos station, String terminalId,
            String type, WeakReference<BlockEntity> host, boolean hasHost, WeakReference<AbstractContainerMenu> menu) {}

    record Terminal(long storedFe, Runnable pay) {}

    private static BlockPos3i core(BlockPos pos) {
        return new BlockPos3i(pos.getX(), pos.getY(), pos.getZ());
    }

    /** Both loader families use the same resolver, including for native stations. */
    public static List<TerminalTargetEntry> entries(ServerLevel level, ServerPlayer player, List<CommBinding> bindings) {
        return TerminalTargetResolver.resolveOpen(TerminalPlatform.dimension(level), core(player.blockPosition()),
                bindings, binding -> {
                    var pos = binding.pos();
                    var comm = new BlockPos(pos.x(), pos.y(), pos.z());
                    if (!TerminalPlatform.ticking(level, comm)) return OpenCommProbeResult.unloaded();
                    var online = TerminalPlatform.online(level, comm);
                    if (online == null) return OpenCommProbeResult.missing();
                    List<RemoteStationSnapshot> stations = new ArrayList<>(6);
                    for (var direction : Direction.values()) {
                        var target = resolve(level, player, comm.relative(direction));
                        if (target != null) stations.add(target.snapshot());
                    }
                    return OpenCommProbeResult.present(online, stations);
                }).stream().map(TerminalTargetResolver.OpenTerminalTargetEntry::toTerminalEntry).toList();
    }

    private static TerminalTarget resolve(ServerLevel level, ServerPlayer player, BlockPos station) {
        if (!TerminalPlatform.ticking(level, station)) return null;
        var host = level.getBlockEntity(station);
        if (host != null && host.isRemoved()) return null;
        return TransiteraApi.remoteStations().terminalTarget(TerminalPlatform.dimension(level), core(station),
                TerminalPlatform.blockId(level, station), host, player.getUUID().toString()).orElse(null);
    }

    private static TerminalTarget authorized(ServerLevel level, ServerPlayer player, BlockPos comm, BlockPos station) {
        if (player.isSpectator() || !TerminalTargetResolver.areFaceAdjacent(core(comm), core(station))
                || !TerminalPlatform.ticking(level, comm) || !Boolean.TRUE.equals(TerminalPlatform.online(level, comm))) {
            return null;
        }
        var target = resolve(level, player, station);
        return target != null && target.snapshot().online() ? target : null;
    }

    /** Only an authenticated, bound terminal can open an opted-in third-party station. */
    public static boolean open(ServerLevel level, ServerPlayer player, BlockPos comm, BlockPos station, String id) {
        if (id == null || id.isBlank() || TerminalPlatform.find(level, player, id, comm) == null) return false;
        var target = authorized(level, player, comm, station);
        if (target == null) return false;
        var before = player.containerMenu;
        var host = level.getBlockEntity(station);
        var action = new RemoteStationAction(RemoteStationAction.ACTION_OPEN_UI,
                player.getUUID().toString(), Map.of());
        var result = target.perform(action);
        if (player.containerMenu != before && player.containerMenu != player.inventoryMenu) {
            if (result.success()) {
                SESSIONS.put(player, new Session(TerminalPlatform.dimension(level), comm.immutable(), station.immutable(),
                        id, target.snapshot().stationTypeId(), new WeakReference<>(host), host != null,
                        new WeakReference<>(player.containerMenu)));
            } else {
                player.closeContainer();
            }
        }
        if (!result.statusKey().isBlank()) TerminalPlatform.notify(player, result.statusKey());
        return true; // The adapter handled this request. Never try a second action.
    }

    private record Access(TerminalTarget target, Terminal terminal) {}

    private static Access access(ServerLevel level, ServerPlayer player, Session session) {
        if (!session.dimension().equals(TerminalPlatform.dimension(level))) return null;
        var terminal = TerminalPlatform.find(level, player, session.terminalId(), session.comm());
        if (terminal == null) return null;
        var target = authorized(level, player, session.comm(), session.station());
        if (target == null || !session.type().equals(target.snapshot().stationTypeId())) return null;
        var host = level.getBlockEntity(session.station());
        if (session.hasHost() != (host != null) || session.host().get() != host) return null;
        return new Access(target, terminal);
    }

    /** Translate a bounded native coordinate command to the open API parameters. */
    public static Map<String, String> coordinates(BlockPos target) {
        return target == null ? Map.of("clear", "true")
                : Map.of("x", String.valueOf(target.getX()), "y", String.valueOf(target.getY()),
                        "z", String.valueOf(target.getZ()));
    }

    /** Restrict commands to the exact menu, current host and live binding that opened it. */
    public static boolean command(ServerLevel level, ServerPlayer player, BlockPos pos, String actionId,
                                  Map<String, String> parameters) {
        var session = SESSIONS.get(player);
        if (session == null || session.menu().get() != player.containerMenu || !session.station().equals(pos)) {
            return false;
        }
        var access = access(level, player, session);
        if (access == null || !player.containerMenu.stillValid(player)) {
            disconnect(player);
            return true;
        }
        if (actionId == null) return true;
        boolean dispatch = RemoteStationAction.ACTION_DISPATCH.equals(actionId) && !player.isCreative();
        if (dispatch && !EnergyUnits.canAffordTerminalDispatch(access.terminal().storedFe())) {
            TerminalPlatform.notify(player, DispatchFailure.TERMINAL_INSUFFICIENT_ENERGY.translationKey());
            return true;
        }
        var result = access.target().perform(new RemoteStationAction(actionId, player.getUUID().toString(),
                RemoteStationAction.ACTION_SET_TARGET.equals(actionId) ? parameters : Map.of()));
        if (dispatch && result.success() && result.consumeTerminalEnergy()) access.terminal().pay().run();
        if (!result.statusKey().isBlank()) TerminalPlatform.notify(player, result.statusKey());
        return true;
    }

    /** End remote access on terminal, permission, dimension, station, power or chunk loss. */
    public static void tick(ServerLevel level) {
        if (SESSIONS.isEmpty()) return;
        for (var player : level.players()) {
            var session = SESSIONS.get(player);
            if (session == null) continue;
            if (player.containerMenu != session.menu().get()) SESSIONS.remove(player);
            else if (access(level, player, session) == null) disconnect(player);
        }
    }

    private static void disconnect(ServerPlayer player) {
        SESSIONS.remove(player);
        player.closeContainer();
        TerminalPlatform.notify(player, RemoteDisconnectReason.STATION_MISSING.translationKey());
    }
}
