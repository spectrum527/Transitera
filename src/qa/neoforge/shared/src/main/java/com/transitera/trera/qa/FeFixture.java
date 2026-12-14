package com.transitera.trera.qa;

import com.transitera.trera.blockentity.AbstractLogisticsStationBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Initializes a fixture through the version's real world-save loader. */
final class FeFixture {
    static void set(BlockEntity entity, long fe) {
        QaPlatform.restoreEnergy(entity, fe);
    }

    static void add(AbstractLogisticsStationBlockEntity entity, long fe) {
        set(entity, Math.min(entity.getMaxFe(), entity.getStoredFe() + fe));
    }
}
