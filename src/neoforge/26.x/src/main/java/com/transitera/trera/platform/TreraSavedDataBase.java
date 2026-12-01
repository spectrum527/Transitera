package com.transitera.trera.platform;

import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.world.LogisticsSavedData;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * NeoForge 26.x SavedData persistence bridge using {@link SavedDataType} and {@link CompoundTag#CODEC}.
 */
public abstract class TreraSavedDataBase extends SavedData {

    private static final SavedDataType<LogisticsSavedData> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(LogisticsConstants.MOD_ID, "logistics"),
            level -> new LogisticsSavedData(TreraNative.dimensionId(level)),
            level -> {
                String dimId = TreraNative.dimensionId(level);
                HolderLookup.Provider registries = level.registryAccess();
                return CompoundTag.CODEC.xmap(
                        tag -> LogisticsSavedData.loadFromTag(tag, registries, dimId),
                        data -> data.saveToTag(registries)
                );
            }
    );

    /** Retrieves or creates the per-dimension {@link LogisticsSavedData} for {@code level}. */
    public static LogisticsSavedData getOrCreate(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(TYPE);
    }

    /** Serializes this saved data instance into a CompoundTag. */
    protected abstract CompoundTag saveToTag(HolderLookup.Provider registries);
}
