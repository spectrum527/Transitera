package com.transitera.trera.forge.mixin;

import com.machinera.mhera.forge.content.CableBlock;
import com.transitera.trera.forge.block.LogisticsPowerBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Allows Machinera cables to visually connect arms to Transitera powered stations.
 */
@Mixin(value = CableBlock.class, remap = false)
public class CableBlockMixin {

    @Inject(method = "connects", at = @At("RETURN"), cancellable = true, remap = false)
    private void trera$connectsToLogisticsPowerBlock(
            BlockState state,
            BlockState neighbor,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (!cir.getReturnValueZ() && neighbor.getBlock() instanceof LogisticsPowerBlock) {
            cir.setReturnValue(true);
        }
    }
}
