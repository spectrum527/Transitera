package com.transitera.trera.forge.compat.monetera;

import com.monetera.mnera.api.MoneteraApi;

/** Forge entry point for the same carrier and dispatch logic used on NeoForge. */
public final class TreraMoneteraLogisticsProvider
        extends com.transitera.trera.compat.monetera.TreraMoneteraLogisticsProvider {
    private static final TreraMoneteraLogisticsProvider INSTANCE = new TreraMoneteraLogisticsProvider();

    private TreraMoneteraLogisticsProvider() {
        super(id -> {
            var key = net.minecraft.resources.ResourceLocation.tryParse(id);
            if (key == null) {
                return 0;
            }
            var item = net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(key);
            return item == null || item == net.minecraft.world.item.Items.AIR
                    ? 0 : item.getDefaultInstance().getMaxStackSize();
        });
    }

    /** Registers the dispatch-capable carrier, superseding any discovery-only fallback. */
    public static void registerWithMonetera() {
        MoneteraApi.logistics().register(INSTANCE);
    }

    /** Unregisters this carrier during a configuration reload. */
    public static void unregisterFromMonetera() {
        MoneteraApi.logistics().unregister(PROVIDER_ID);
    }
}
