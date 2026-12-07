package com.transitera.trera.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.api.network.NetworkDispatchOutcome;
import com.transitera.trera.api.network.NetworkDispatchRequest;
import com.transitera.trera.api.network.StationStatusView;
import com.transitera.trera.api.network.TransitStatusView;
import com.transitera.trera.core.BlockPos3i;
import com.transitera.trera.platform.TreraNative;
import com.transitera.trera.world.LogisticsSavedData;
import com.transitera.trera.world.TreraDataLoader;
import java.util.List;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * Administrative &amp; diagnostic {@code /trera} command suite for inspecting Transitera status,
 * stations, active transits, reloading datapack/config layers, and dispatching stations.
 * Extensible via {@link TreraCommandRegistry}.
 */
public final class TreraCommands {

    private TreraCommands() {
    }

    /** Subscribes {@code /trera} command registration on the NeoForge game event bus. */
    public static void install(IEventBus gameBus) {
        gameBus.addListener(RegisterCommandsEvent.class, event -> register(event.getDispatcher()));
    }

    private static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("trera")
                .then(Commands.literal("status")
                        .executes(ctx -> cmdStatus(ctx.getSource())))
                .then(Commands.literal("stations")
                        .executes(ctx -> cmdStations(ctx.getSource())))
                .then(Commands.literal("transits")
                        .executes(ctx -> cmdTransits(ctx.getSource())))
                .then(Commands.literal("reload")
                        .requires(TreraNative::hasOpPermission)
                        .executes(ctx -> cmdReload(ctx.getSource())))
                .then(Commands.literal("dispatch")
                        .requires(TreraNative::hasOpPermission)
                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .executes(ctx -> cmdDispatch(
                                        ctx.getSource(),
                                        BlockPosArgument.getBlockPos(ctx, "pos")
                                ))));

        TreraCommandRegistry.applyAll(root);
        dispatcher.register(root);
    }

    private static int cmdStatus(CommandSourceStack source) {
        int dims = TransiteraApi.network().registeredDimensions().size();
        int stations = TransiteraApi.network().listAllStations().size();
        int transits = TransiteraApi.network().listAllActiveTransits().size();
        int extensions = TransiteraApi.loadedExtensionIds().size();
        source.sendSuccess(
                () -> Component.translatable(
                        "command.trera.status",
                        TransiteraApi.API_VERSION,
                        dims,
                        stations,
                        transits,
                        extensions
                ).withStyle(ChatFormatting.AQUA),
                false
        );
        return 1;
    }

    private static int cmdStations(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        String dimId = TreraNative.dimensionId(level);
        List<StationStatusView> stations = TransiteraApi.network().listStations(dimId);
        if (stations.isEmpty()) {
            source.sendSuccess(
                    () -> Component.translatable("command.trera.stations.empty", dimId)
                            .withStyle(ChatFormatting.GRAY),
                    false
            );
            return 0;
        }
        source.sendSuccess(
                () -> Component.translatable("command.trera.stations.header", dimId, stations.size())
                        .withStyle(ChatFormatting.GOLD),
                false
        );
        for (StationStatusView view : stations) {
            String name = view.customName().isBlank() ? "-" : view.customName();
            String detail = formatStationDetail(view);
            BlockPos3i pos = view.pos();
            source.sendSuccess(
                    () -> Component.translatable(
                            "command.trera.stations.entry",
                            view.stationTypeId(),
                            name,
                            pos.x(),
                            pos.y(),
                            pos.z(),
                            detail
                    ).withStyle(view.chunkLoaded() ? ChatFormatting.WHITE : ChatFormatting.GRAY),
                    false
            );
        }
        return stations.size();
    }

    private static int cmdTransits(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        String dimId = TreraNative.dimensionId(level);
        List<TransitStatusView> transits = TransiteraApi.network().listActiveTransits(dimId);
        if (transits.isEmpty()) {
            source.sendSuccess(
                    () -> Component.translatable("command.trera.transits.empty", dimId)
                            .withStyle(ChatFormatting.GRAY),
                    false
            );
            return 0;
        }
        source.sendSuccess(
                () -> Component.translatable("command.trera.transits.header", dimId, transits.size())
                        .withStyle(ChatFormatting.GOLD),
                false
        );
        for (TransitStatusView view : transits) {
            String shortId = shortUuid(view.transitId());
            String originStr = formatPos(view.originPos());
            String targetStr = formatPos(view.targetPos());
            source.sendSuccess(
                    () -> Component.translatable(
                            "command.trera.transits.entry",
                            shortId,
                            view.vehicleId(),
                            view.phase().name(),
                            originStr,
                            targetStr,
                            view.estimatedTicksRemaining()
                    ).withStyle(ChatFormatting.AQUA),
                    false
            );
        }
        return transits.size();
    }

    private static int cmdReload(CommandSourceStack source) {
        TreraDataLoader.reloadAllLayers();
        int vehicles = TransiteraApi.vehicles().all().size();
        int chips = TransiteraApi.rfChips().all().size();
        int upgrades = TransiteraApi.upgrades().all().size();
        int extensions = TransiteraApi.loadedExtensionIds().size();
        source.sendSuccess(
                () -> Component.translatable(
                        "command.trera.reload.ok",
                        vehicles,
                        chips,
                        upgrades,
                        extensions
                ).withStyle(ChatFormatting.GREEN),
                true
        );
        return 1;
    }

    private static int cmdDispatch(CommandSourceStack source, BlockPos pos) {
        ServerLevel level = source.getLevel();
        String dimId = TreraNative.dimensionId(level);
        BlockPos3i origin = LogisticsSavedData.toPos3i(pos);
        if (TransiteraApi.network().getStation(dimId, origin).isEmpty()) {
            source.sendFailure(Component.translatable(
                    "command.trera.station_not_found",
                    pos.getX(),
                    pos.getY(),
                    pos.getZ()
            ));
            return 0;
        }

        NetworkDispatchRequest request = NetworkDispatchRequest.builder(dimId, origin)
                .ignoreRedstone(true)
                .remoteTriggered(true)
                .requesterId("command")
                .build();
        NetworkDispatchOutcome outcome = TransiteraApi.network().dispatch(request);
        if (outcome.success()) {
            String shortId = shortUuid(outcome.transitId());
            source.sendSuccess(
                    () -> Component.translatable(
                            "command.trera.dispatch.ok",
                            pos.getX(),
                            pos.getY(),
                            pos.getZ(),
                            shortId
                    ).withStyle(ChatFormatting.GREEN),
                    true
            );
            return 1;
        }

        String key = outcome.failureKey().isBlank() ? "status.trera.failure.no_vehicle" : outcome.failureKey();
        Component reason = Component.translatable(key);
        source.sendFailure(Component.translatable(
                "command.trera.dispatch.fail",
                pos.getX(),
                pos.getY(),
                pos.getZ(),
                reason
        ));
        return 0;
    }

    private static String formatStationDetail(StationStatusView view) {
        StringBuilder sb = new StringBuilder();
        if (view.chunkLoaded()) {
            sb.append("loaded EU=")
                    .append(Math.round(view.storedEu()))
                    .append("/")
                    .append(Math.round(view.maxEu()));
        } else {
            sb.append("unloaded");
        }
        if (view.maxBays() > 0) {
            sb.append(" bays=").append(view.dockedDrones()).append("/").append(view.maxBays());
        }
        if (!view.rfChipId().isBlank()) {
            sb.append(" rf=").append(view.rfChipId());
        }
        return sb.toString();
    }

    private static String formatPos(BlockPos3i pos) {
        return pos.x() + "," + pos.y() + "," + pos.z();
    }

    private static String shortUuid(UUID id) {
        if (id == null) {
            return "-";
        }
        String raw = id.toString();
        return raw.length() >= 8 ? raw.substring(0, 8) : raw;
    }
}
