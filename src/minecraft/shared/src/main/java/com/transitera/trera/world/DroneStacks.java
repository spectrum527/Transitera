package com.transitera.trera.world;

import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.api.catalog.VehicleSpecRegistry;
import com.transitera.trera.core.TransitRecord;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

/** Retains the original drone independently of the cargo, including during a rift transfer. */
public final class DroneStacks {
    private static final Map<TransitRecord, ItemStack> STACKS = new WeakHashMap<>();

    private DroneStacks() {}

    /** Keep the original compound on disk even if the addon is absent. */
    public static net.minecraft.nbt.CompoundTag stored(String payload) {
        return DroneCodec.tag(payload);
    }

    /** Serialize before payment. An unsupported item must remain in the bay. */
    public static String capture(ServerLevel level, ItemStack stack) {
        if (stack.getCount() != 1) return "";
        try {
            var data = DroneCodec.encode(level, stack);
            var restored = DroneCodec.decode(level, data);
            return restored.getCount() == 1 && DroneCodec.same(stack, restored) ? data : "";
        } catch (RuntimeException badPayload) {
            return "";
        }
    }

    private static ItemStack original(ServerLevel level, TransitRecord flight) {
        if (!flight.vehicleKind().isDrone()) return ItemStack.EMPTY;
        return STACKS.computeIfAbsent(flight, record -> {
            try {
                // Pre-upgrade records had no payload and only represented stock vehicles.
                if (record.vehicleTag().isEmpty()) {
                    if (record.vehicleId().equals(VehicleSpecRegistry.vehicleIdFor(record.vehicleKind()))) {
                        return DroneCodec.legacy(record.vehicleKind().itemId());
                    }
                    return TransiteraApi.vehicles().get(record.vehicleId())
                            .map(spec -> DroneCodec.legacy(spec.itemId())).orElse(ItemStack.EMPTY);
                }
                var stack = DroneCodec.decode(level, record.vehicleTag());
                return stack.getCount() == 1 ? stack : ItemStack.EMPTY;
            } catch (RuntimeException unavailable) {
                return ItemStack.EMPTY;
            }
        });
    }

    /** Server-thread check before ticking or releasing a reservation. */
    public static boolean available(ServerLevel level, TransitRecord flight) {
        return !original(level, flight).isEmpty();
    }

    /** Restore exactly one copy for the final docking or drop. */
    public static ItemStack restore(ServerLevel level, TransitRecord flight) {
        return original(level, flight).copy();
    }
}
