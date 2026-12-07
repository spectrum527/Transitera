package com.transitera.trera.forge.entity;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraftforge.network.NetworkHooks;

/**
 * Forge 1.20.1 concrete {@link AbstractCargoDroneEntity} adapting {@link #getAddEntityPacket()}.
 */
public class CargoDroneEntity extends AbstractCargoDroneEntity {

    public CargoDroneEntity(EntityType<?> type, Level level) {
        super(type, level);
    }

    @Override
    public Packet<ClientGamePacketListener> getAddEntityPacket() {
        return NetworkHooks.getEntitySpawningPacket(this);
    }
}
