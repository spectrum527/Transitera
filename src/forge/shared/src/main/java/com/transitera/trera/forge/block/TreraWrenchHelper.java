package com.transitera.trera.forge.block;

import com.transitera.trera.forge.util.TreraCoords;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

/**
 * Handles third-party wrench interactions ({@code #forge:tools/wrench}, {@code #forge:tools/wrenches},
 * {@code #forge:wrenches}) on Transitera Forge 1.19.2 blocks while excluding Machinera's own wrenches so Machinera's
 * {@link com.machinera.mhera.wrench.WrenchTarget} never double-triggers.
 */
public final class TreraWrenchHelper {

    private TreraWrenchHelper() {
    }

    /**
     * Attempts to handle a third-party wrench right-click on an Transitera block:
     * <ul>
     *   <li>Sneak-right-click: losslessly dismantles the block, drops its block item, and damages
     *       the wrench by 1 point if damageable (non-creative).</li>
     *   <li>Normal right-click on a rotatable block ({@link SmartPortBlock}): rotates horizontal
     *       facing clockwise 90 degrees, refreshes its water berth, and damages the wrench by 1
     *       point if damageable (non-creative).</li>
     *   <li>Normal right-click on a non-rotatable Transitera block: consumes the click without opening GUI.</li>
     * </ul>
     *
     * @return {@code true} if {@code stack} is a third-party wrench and the interaction was handled
     */
    public static boolean tryHandleWrench(
            Block block,
            boolean rotatable,
            ItemStack stack,
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            InteractionHand hand
    ) {
        if (!TreraCoords.isThirdPartyWrench(stack)) {
            return false;
        }
        if (level instanceof ServerLevel serverLevel) {
            if (player.isShiftKeyDown()) {
                if (serverLevel.destroyBlock(pos, false, player)) {
                    Block.popResource(serverLevel, pos, new ItemStack(block));
                    damageWrench(stack, player, hand);
                }
            } else if (rotatable) {
                BlockState rotated = state.rotate(Rotation.CLOCKWISE_90);
                if (!rotated.equals(state)) {
                    serverLevel.setBlock(pos, rotated, Block.UPDATE_ALL);
                    if (serverLevel.getBlockEntity(pos) instanceof SmartPortBlockEntity port) {
                        port.refreshWaterBerth(serverLevel, rotated.getValue(SmartPortBlock.FACING));
                        port.syncRegistry(serverLevel);
                    }
                    damageWrench(stack, player, hand);
                }
            }
        }
        return true;
    }

    /**
     * Low-priority fallback listener for sneak-right-click wrench dismantling when a third-party
     * wrench does not override {@code doesSneakBypassUse} and Machinera did not already cancel the event.
     */
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        Player player = event.getEntity();
        if (player == null || !player.isShiftKeyDown()) {
            return;
        }
        ItemStack held = event.getItemStack();
        if (!TreraCoords.isThirdPartyWrench(held)) {
            return;
        }
        Level level = event.getLevel();
        BlockPos pos = event.getPos();
        BlockState state = level.getBlockState(pos);
        Block block = state.getBlock();
        if (!(block instanceof LogisticsPowerBlock)) {
            return;
        }
        boolean rotatable = block instanceof SmartPortBlock;
        if (tryHandleWrench(block, rotatable, held, state, level, pos, player, event.getHand())) {
            event.setCancellationResult(InteractionResult.sidedSuccess(level.isClientSide));
            event.setCanceled(true);
        }
    }

    private static void damageWrench(ItemStack stack, Player player, InteractionHand hand) {
        if (player != null && !player.getAbilities().instabuild && stack.isDamageableItem()) {
            stack.hurtAndBreak(1, player, p -> p.broadcastBreakEvent(hand));
        }
    }
}
