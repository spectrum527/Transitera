package com.transitera.trera.forge.entity;

import javax.annotation.Nullable;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.level.Level;
import net.minecraftforge.network.NetworkHooks;

/**
 * Forge 1.20.1 concrete {@link AbstractElectricCargoBoatEntity} bridging 1.20.1 boat variant,
 * {@link LivingEntity} controlling passenger, {@link Entity.MoveFunction} rider positioning, and
 * typed {@link ClientGamePacketListener} spawn packet signatures.
 */
public class ElectricCargoBoatEntity extends AbstractElectricCargoBoatEntity {

    public ElectricCargoBoatEntity(EntityType<? extends Boat> type, Level level) {
        super(type, level);
        this.setVariant(Boat.Type.OAK);
    }

    @Override
    protected void repositionPassenger(Entity passenger) {
        this.positionRider(passenger, Entity::setPos);
    }

    @Override
    @Nullable
    public LivingEntity getControllingPassenger() {
        return isAutonomousTransit() ? null : super.getControllingPassenger();
    }

    @Override
    public Packet<ClientGamePacketListener> getAddEntityPacket() {
        return NetworkHooks.getEntitySpawningPacket(this);
    }
}
