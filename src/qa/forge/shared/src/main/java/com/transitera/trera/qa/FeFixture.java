package com.transitera.trera.qa;

import net.minecraft.world.level.block.entity.BlockEntity;

/** Stages a saved FE balance for a test, without adding a production energy setter. */
final class FeFixture {
    static void set(BlockEntity entity, double fe) {
        var tag = entity.saveWithFullMetadata();
        tag.putLong("fe", (long) fe);
        if (tag.contains("Online")) {
            tag.putBoolean("Online", fe >= 8);
        }
        entity.load(tag);
        entity.setChanged();
    }
}
