package com.transitera.trera.block;

import com.machinera.mhera.wrench.WrenchTarget;
import com.transitera.trera.TreraRegistries;
import com.transitera.trera.blockentity.AbstractLogisticsStationBlockEntity;
import com.transitera.trera.blockentity.CargoStationBlockEntity;
import com.transitera.trera.blockentity.EnergyStationBlockEntity;
import com.transitera.trera.platform.TreraNative;
import com.transitera.trera.platform.TreraStationBlockBase;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Cargo Station block ({@code trera:cargo_station}) with {@code active} property matching
 * {@code docs/DRONE_MODEL_UV.md}.
 */
public final class CargoStationBlock extends TreraStationBlockBase
        implements WrenchTarget, LogisticsPowerBlock {

    public static final BooleanProperty ACTIVE = AbstractLogisticsStationBlockEntity.ACTIVE;

    public CargoStationBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(ACTIVE, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(ACTIVE);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return this == TreraRegistries.ENERGY_STATION_BLOCK.get()
                ? new EnergyStationBlockEntity(pos, state) : new CargoStationBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level,
            BlockState state,
            BlockEntityType<T> type
    ) {
        if (!(level instanceof ServerLevel) || type != (this == TreraRegistries.ENERGY_STATION_BLOCK.get()
                ? TreraRegistries.ENERGY_STATION_BE.get() : TreraRegistries.CARGO_STATION_BE.get())) {
            return null;
        }
        return (lvl, pos, st, be) -> ((CargoStationBlockEntity) be).serverTick((ServerLevel) lvl);
    }

    @Override
    protected boolean handleUseWithItem(
            ItemStack stack,
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            InteractionHand hand,
            BlockHitResult hit
    ) {
        return TreraWrenchHelper.tryHandleWrench(this, false, stack, state, level, pos, player, hand);
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            BlockHitResult hit
    ) {
        if (level instanceof ServerLevel serverLevel
                && player instanceof ServerPlayer serverPlayer
                && level.getBlockEntity(pos) instanceof CargoStationBlockEntity station) {
            serverPlayer.openMenu(station, buf -> {
                buf.writeBlockPos(pos);
                buf.writeBoolean(false);
                buf.writeUtf("", 64);
            });
            TreraNative.sendToPlayer(serverPlayer, station.buildSyncPayload(serverLevel));
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    protected void onNeighborRedstoneChanged(BlockState state, Level level, BlockPos pos) {
        if (level instanceof ServerLevel serverLevel
                && level.getBlockEntity(pos) instanceof CargoStationBlockEntity station) {
            station.onRedstoneUpdate(serverLevel);
        }
    }

    @Override
    protected int computeAnalogOutputSignal(Level level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof AbstractLogisticsStationBlockEntity station) {
            return station.computeCargoComparatorSignal();
        }
        return 0;
    }
}
