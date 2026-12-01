package com.transitera.trera.item;

import com.transitera.trera.TreraRegistries;
import com.transitera.trera.entity.ElectricCargoBoatEntity;
import com.transitera.trera.platform.TreraTooltipItem;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.stats.Stats;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * NeoForge 26.x placement item for {@link ElectricCargoBoatEntity}.
 */
public final class ElectricCargoBoatItem extends TreraTooltipItem {

    public ElectricCargoBoatItem(Properties properties, List<String> tooltipKeys) {
        super(properties, tooltipKeys);
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        var hit = getPlayerPOVHitResult(level, player, ClipContext.Fluid.ANY);
        if (hit.getType() != HitResult.Type.BLOCK
                || !level.getFluidState(hit.getBlockPos()).is(FluidTags.WATER)) {
            return InteractionResult.PASS;
        }
        ElectricCargoBoatEntity boat = new ElectricCargoBoatEntity(
                TreraRegistries.ELECTRIC_CARGO_BOAT_ENTITY.get(),
                level
        );
        Vec3 loc = hit.getLocation();
        boat.setPos(loc.x, loc.y, loc.z);
        boat.setYRot(player.getYRot());
        if (!level.noCollision(boat, boat.getBoundingBox())) {
            return InteractionResult.FAIL;
        }
        if (level instanceof ServerLevel && level.addFreshEntity(boat)) {
            if (!player.isCreative()) {
                stack.shrink(1);
            }
            player.awardStat(Stats.ITEM_USED.get(this));
        }
        return InteractionResult.SUCCESS;
    }
}
