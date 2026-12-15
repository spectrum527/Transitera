package com.transitera.trera.entity;

import com.transitera.trera.core.DroneAnimation;
import com.transitera.trera.world.DroneLinks;
import com.transitera.trera.core.VehicleKind;
import com.transitera.trera.platform.TreraNative;
import com.transitera.trera.platform.TreraNbt;
import com.transitera.trera.world.LogisticsLevelManager;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Airborne autonomous Cargo Drone entity ({@code trera:cargo_drone}) supporting both
 * {@code STANDARD} and {@code HEAVY} variants, synchronized cleanly with {@link LogisticsLevelManager}.
 */
public final class CargoDroneEntity extends CargoDroneBase {

    private static final EntityDataAccessor<Float> DATA_DEPLOYMENT =
            SynchedEntityData.defineId(CargoDroneEntity.class, EntityDataSerializers.FLOAT);
    private final DroneAnimation animation = new DroneAnimation();

    /** Synchronized pad clearance blend survives entity re-materialization mid-flight. */
    public void setDeployment(float deployment) {
        entityData.set(DATA_DEPLOYMENT, deployment);
    }

    /** Interpolated pose for the current render frame. */
    public DroneAnimation.Pose flightPose(float partialTick) {
        return animation.pose(partialTick, getYRot(), isHeavy());
    }

    private static final EntityDataAccessor<Boolean> DATA_HEAVY =
            SynchedEntityData.defineId(CargoDroneEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_AIRBORNE =
            SynchedEntityData.defineId(CargoDroneEntity.class, EntityDataSerializers.BOOLEAN);

    private UUID transitId;
    private boolean dematerializing = false;

    public CargoDroneEntity(EntityType<CargoDroneEntity> type, Level level) {
        super(type, level);
        this.noPhysics = true;
        this.setNoGravity(true);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_HEAVY, false);
        builder.define(DATA_DEPLOYMENT, 0.0F);
        builder.define(DATA_AIRBORNE, true);
    }

    /** Returns {@code true} if this drone is the armored Heavy Transport Drone variant. */
    public boolean isHeavy() {
        return entityData.get(DATA_HEAVY);
    }

    /** Sets whether this drone uses the heavy variant. */
    public void setHeavy(boolean heavy) {
        entityData.set(DATA_HEAVY, heavy);
    }

    /** Returns {@code true} if this drone's rotors should spin at full flight speed. */
    public boolean isAirborne() {
        return entityData.get(DATA_AIRBORNE);
    }

    /** Sets whether this drone is currently airborne. */
    public void setAirborne(boolean airborne) {
        entityData.set(DATA_AIRBORNE, airborne);
    }

    /** Returns the active transit UUID driving this drone, or {@code null} if unbound. */
    public UUID getTransitId() {
        return transitId;
    }

    /** Configures transit identity, variant, and airborne state in one call. */
    public void configureTransit(UUID transitId, boolean heavy, boolean airborne) {
        this.transitId = transitId;
        setHeavy(heavy);
        setAirborne(airborne);
    }

    /** Marks clean dematerialization so removing the entity never drops its drone item or cargo. */
    public void setDematerializing(boolean dematerializing) {
        this.dematerializing = dematerializing;
    }

    @Override
    public boolean isPickable() {
        return !isAirborne();
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public void tick() {
        super.tick();
        this.noPhysics = true;
        if (TreraNative.isClientSide(level())) {
            interpolateFlight();
            animation.tick(entityData.get(DATA_DEPLOYMENT), Math.hypot(getX() - xo, getZ() - zo), isHeavy());
        } else if (tickCount > 20 && level() instanceof ServerLevel serverLevel) {
            if (transitId == null
                    || DroneLinks.owner(serverLevel, transitId, other -> LogisticsLevelManager.getData(other).engine()) == null) {
                // Clean up orphaned drone entity whose transit already completed across a chunk reload
                setDematerializing(true);
                discard();
            }
        }
    }

    @Override
    protected boolean handleDroneHurt(ServerLevel level, DamageSource source, float amount) {
        if (dematerializing || isRemoved()) {
            return false;
        }
        // Only allow creative players or void/kill commands to destroy an active airborne drone
        boolean creativeBreaker = source.getEntity() instanceof Player player && player.isCreative();
        if (!creativeBreaker && amount < 1000.0F) {
            return false;
        }
        if (transitId != null) {
            ServerLevel owner = DroneLinks.owner(level, transitId, other -> LogisticsLevelManager.getData(other).engine());
            if (owner == null) {
                discard();
                return false;
            }
            var flight = LogisticsLevelManager.getData(owner).engine().getTransit(transitId).orElse(null);
            if (flight == null || !LogisticsLevelManager.getData(owner).cargoAvailable(transitId)) return false;
            var original = com.transitera.trera.world.DroneStacks.restore(owner, flight);
            if (original.isEmpty()) return false;
            List<ItemStack> cargo = LogisticsLevelManager.cancelAndTakeCargo(owner, transitId);
            for (ItemStack stack : cargo) {
                if (!stack.isEmpty()) {
                    Containers.dropItemStack(level, getX(), getY(), getZ(), stack);
                }
            }
            if (!creativeBreaker) {
                TreraNative.spawnAtLocation(this, level, original);
            }
            transitId = null;
        }
        discard();
        return true;
    }

    @Override
    protected void writeDroneMeta(CompoundTag tag) {
        tag.putBoolean("heavy", isHeavy());
        tag.putBoolean("airborne", isAirborne());
        if (transitId != null) {
            tag.putString("transitId", transitId.toString());
        }
    }

    @Override
    protected void readDroneMeta(CompoundTag tag) {
        setHeavy(TreraNbt.getBoolean(tag, "heavy", false));
        setAirborne(TreraNbt.getBoolean(tag, "airborne", true));
        String idStr = TreraNbt.getString(tag, "transitId", "");
        if (!idStr.isEmpty()) {
            try {
                this.transitId = UUID.fromString(idStr);
            } catch (IllegalArgumentException ignored) {
                this.transitId = null;
            }
        }
    }
}
