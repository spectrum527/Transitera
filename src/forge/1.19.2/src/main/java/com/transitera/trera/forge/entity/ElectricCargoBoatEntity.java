package com.transitera.trera.forge.entity;

import javax.annotation.Nullable;
import net.minecraft.network.protocol.Packet;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.level.Level;
import net.minecraftforge.network.NetworkHooks;

/**
 * Forge 1.19.2 concrete {@link AbstractElectricCargoBoatEntity} bridging 1.19.2 boat variant,
 * controlling passenger, rider positioning, and spawn packet signatures.
 */
public class ElectricCargoBoatEntity extends AbstractElectricCargoBoatEntity {

    public ElectricCargoBoatEntity(EntityType<? extends Boat> type, Level level) {
        super(type, level);
        this.setType(Boat.Type.OAK);
    }

    @Override
    protected void repositionPassenger(Entity passenger) {
        this.positionRider(passenger);
    }

    @Override
    @Nullable
    public Entity getControllingPassenger() {
        return isAutonomousTransit() ? null : super.getControllingPassenger();
    }

    @Override
    public Packet<?> getAddEntityPacket() {
        return NetworkHooks.getEntitySpawningPacket(this);
    }
}
