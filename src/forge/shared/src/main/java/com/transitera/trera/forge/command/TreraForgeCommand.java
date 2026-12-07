package com.transitera.trera.forge.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.api.network.NetworkDispatchOutcome;
import com.transitera.trera.api.network.NetworkDispatchRequest;
import com.transitera.trera.api.network.StationStatusView;
import com.transitera.trera.api.network.TransitStatusView;
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.forge.ForgeCompat;
import com.transitera.trera.forge.block.AbstractLogisticsStationBlockEntity;
import com.transitera.trera.forge.data.TreraDataLoader;
import com.transitera.trera.forge.util.TreraCoords;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

/**
 * Shared Forge {@code /trera} diagnostic and administrative command suite:
 * {@code /trera status}, {@code /trera stations}, {@code /trera transits}, {@code /trera reload} (OP),
 * and {@code /trera dispatch <x> <y> <z>} (OP).
 */
public final class TreraForgeCommand {

    private TreraForgeCommand() {
    }

    /** Registers {@code /trera} and all addon subcommands on {@code dispatcher}. */
    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal(LogisticsConstants.MOD_ID)
                .then(Commands.literal("status")
                        .executes(ctx -> executeStatus(ctx.getSource())))
                .then(Commands.literal("stations")
                        .executes(ctx -> executeStations(ctx.getSource())))
                .then(Commands.literal("transits")
                        .executes(ctx -> executeTransits(ctx.getSource())))
                .then(Commands.literal("reload")
                        .requires(src -> src.hasPermission(2))
                        .executes(ctx -> executeReload(ctx.getSource())))
                .then(Commands.literal("dispatch")
                        .requires(src -> src.hasPermission(2))
                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .executes(ctx -> executeDispatch(
                                        ctx.getSource(),
                                        BlockPosArgument.getLoadedBlockPos(ctx, "pos")
                                ))));

        TreraCommandRegistry.applyAll(root);
        dispatcher.register(root);
    }

    private static int executeStatus(CommandSourceStack source) {
        int dims = TransiteraApi.network().registeredDimensions().size();
        int stations = TransiteraApi.network().listAllStations().size();
        int transits = TransiteraApi.network().listAllActiveTransits().size();
        int extensions = TransiteraApi.loadedExtensionIds().size();
        ForgeCompat.sendCommandSuccess(
                source,
                Component.translatable(
                        "command.trera.status",
                        TransiteraApi.API_VERSION,
                        dims,
                        stations,
                        transits,
                        extensions
                ),
                false
        );
        return 1;
    }

    private static int executeStations(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        String dimId = level.dimension().location().toString();
        List<StationStatusView> stations = TransiteraApi.network().listStations(dimId);
        if (stations.isEmpty()) {
            ForgeCompat.sendCommandSuccess(source, Component.translatable("command.trera.stations.empty", dimId), false);
            return 0;
        }
        ForgeCompat.sendCommandSuccess(
                source,
                Component.translatable("command.trera.stations.header", dimId, stations.size()),
                false
        );
        for (StationStatusView view : stations) {
            String detail;
            if (view.maxBays() > 0) {
                detail = "bays=" + view.dockedDrones() + "/" + view.maxBays()
                        + (view.chunkLoaded() ? " [loaded]" : " [unloaded]");
            } else {
                detail = (view.waterBerthPos() != null ? "berth=yes" : "berth=no")
                        + (view.chunkLoaded() ? " [loaded]" : " [unloaded]");
            }
            ForgeCompat.sendCommandSuccess(
                    source,
                    Component.translatable(
                            "command.trera.stations.entry",
                            view.stationTypeId(),
                            view.displayName(),
                            view.pos().x(),
                            view.pos().y(),
                            view.pos().z(),
                            detail
                    ),
                    false
            );
        }
        return stations.size();
    }

    private static int executeTransits(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        String dimId = level.dimension().location().toString();
        List<TransitStatusView> transits = TransiteraApi.network().listActiveTransits(dimId);
        if (transits.isEmpty()) {
            ForgeCompat.sendCommandSuccess(source, Component.translatable("command.trera.transits.empty", dimId), false);
            return 0;
        }
        ForgeCompat.sendCommandSuccess(
                source,
                Component.translatable("command.trera.transits.header", dimId, transits.size()),
                false
        );
        for (TransitStatusView view : transits) {
            String shortId = view.transitId().toString().substring(0, 8);
            String originStr = "(" + view.originPos().x() + ", " + view.originPos().y() + ", " + view.originPos().z() + ")";
            String targetStr = "(" + view.targetPos().x() + ", " + view.targetPos().y() + ", " + view.targetPos().z() + ")";
            ForgeCompat.sendCommandSuccess(
                    source,
                    Component.translatable(
                            "command.trera.transits.entry",
                            shortId,
                            view.vehicleId(),
                            view.phase().name(),
                            originStr,
                            targetStr,
                            view.estimatedTicksRemaining()
                    ),
                    false
            );
        }
        return transits.size();
    }

    private static int executeReload(CommandSourceStack source) {
        TreraDataLoader.reloadFrom(source.getServer().getResourceManager());
        ForgeCompat.sendCommandSuccess(
                source,
                Component.translatable(
                        "command.trera.reload.ok",
                        TransiteraApi.vehicles().all().size(),
                        TransiteraApi.rfChips().all().size(),
                        TransiteraApi.upgrades().all().size(),
                        TransiteraApi.loadedExtensionIds().size()
                ),
                true
        );
        return 1;
    }

    private static int executeDispatch(CommandSourceStack source, BlockPos pos) {
        ServerLevel level = source.getLevel();
        if (!level.isLoaded(pos) || !(level.getBlockEntity(pos) instanceof AbstractLogisticsStationBlockEntity)) {
            source.sendFailure(Component.translatable(
                    "command.trera.station_not_found",
                    pos.getX(),
                    pos.getY(),
                    pos.getZ()
            ));
            return 0;
        }
        String dimId = level.dimension().location().toString();
        NetworkDispatchRequest request = NetworkDispatchRequest.builder(dimId, TreraCoords.toCore(pos))
                .ignoreRedstone(true)
                .remoteTriggered(true)
                .requesterId("command")
                .build();
        NetworkDispatchOutcome outcome = TransiteraApi.network().dispatch(request);
        if (outcome.success()) {
            String shortId = outcome.transitId().toString().substring(0, 8);
            ForgeCompat.sendCommandSuccess(
                    source,
                    Component.translatable(
                            "command.trera.dispatch.ok",
                            pos.getX(),
                            pos.getY(),
                            pos.getZ(),
                            shortId
                    ),
                    true
            );
            return 1;
        }
        Component reason = outcome.failureKey().isBlank()
                ? Component.literal(outcome.message().isBlank() ? "failed" : outcome.message())
                : Component.translatable(outcome.failureKey());
        source.sendFailure(Component.translatable(
                "command.trera.dispatch.fail",
                pos.getX(),
                pos.getY(),
                pos.getZ(),
                reason
        ));
        return 0;
    }
}
