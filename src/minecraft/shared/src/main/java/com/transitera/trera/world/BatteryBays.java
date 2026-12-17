package com.transitera.trera.world;

import com.machinera.mhera.content.PortableEquipment;
import com.machinera.mhera.power.FeItems;
import com.machinera.mhera.power.FeTransfer;
import com.machinera.mhera.world.MachineAutomation;
import com.transitera.trera.core.DroneStationLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Battery inventory rules shared by both loaders, including unloaded-flight cargo. */
public final class BatteryBays {
    private static final int SIZE = DroneStationLayout.ENERGY.zoneSize;
    private static final Set<String> BATTERIES = PortableEquipment.CATALOG.stream()
            .filter(item -> item.kind == PortableEquipment.Kind.BATTERY
                    || item.kind == PortableEquipment.Kind.CHARGER)
            .map(item -> "mhera:" + item.path)
            .collect(Collectors.toUnmodifiableSet());

    private long returnThrough = Long.MIN_VALUE;
    private boolean savingForDeparture;

    /** An unpaid return is retried each tick. Do not let a constant load drain the arriving cells first. */
    public void requestReturnPower(ServerLevel level) {
        returnThrough = level.getGameTime() + 1;
    }

    /** Hold power only while a flight is waiting, including the next station tick. */
    public boolean waitingForPower(long gameTime) {
        return savingForDeparture || gameTime <= returnThrough;
    }

    /** Only a failed automatic launch should postpone further battery charging. */
    public void waitForDeparture(boolean waiting) {
        savingForDeparture = waiting;
    }

    /** Reserve one empty battery socket even when a pipe offers a stack of identical cells. */
    public static ItemStack insertOne(ItemStack stack, Function<ItemStack, ItemStack> insert) {
        if (stack.getCount() <= 1) return insert.apply(stack);
        ItemStack one = stack.copy();
        one.setCount(1);
        if (!insert.apply(one).isEmpty()) return stack;
        ItemStack remainder = stack.copy();
        remainder.shrink(1);
        return remainder;
    }

    /** Resolve the installed Machinera catalog at runtime. Wearables and tools also expose FE. */
    public static boolean accepts(ItemStack stack) {
        return !stack.isEmpty() && BATTERIES.contains(MachineAutomation.id(stack));
    }

    /** Counts finished batteries in the synced client inventory without a second network message. */
    public static String progress(Container inventory, boolean charging) {
        int finished = 0;
        int present = 0;
        for (int i = 0; i < SIZE; i++) {
            ItemStack stack = inventory.getItem((charging ? 0 : SIZE) + i);
            if (stack.isEmpty()) continue;
            present++;
            if (charging ? FeItems.full(stack) : FeItems.stored(stack) == 0) finished++;
        }
        return finished + " / " + present;
    }

    /** Feed the station first, then use the shared per-tick output allowance to charge cargo. */
    public <T extends BlockEntity & EnergyStationPort> void tick(T station, List<ItemStack> items, boolean triggered) {
        if (savingForDeparture && (!triggered || select(items, 1, false).isEmpty())) {
            savingForDeparture = false;
        }
        long input = Math.min(station.maxReceive(), station.feCapacity() - station.feStored());
        for (int i = SIZE; i < SIZE * 2 && input > 0; i++) {
            ItemStack battery = items.get(i);
            if (battery.getCount() == 1 && accepts(battery)) {
                input -= FeTransfer.discharge(station, battery, input);
            }
        }
        if (waitingForPower(station.getLevel().getGameTime())) {
            return;
        }
        long output = Math.min(station.maxExtract(), station.feStored());
        for (int i = 0; i < SIZE && output > 0; i++) {
            ItemStack battery = items.get(i);
            if (battery.getCount() == 1 && accepts(battery)) {
                output -= FeTransfer.charge(station, battery, output);
            }
        }
    }

    /** Preserve excess and incompatible cargo for the existing unload retry path. */
    public static List<ItemStack> unload(List<ItemStack> items, List<ItemStack> cargo) {
        List<ItemStack> overflow = new ArrayList<>();
        int next = SIZE;
        for (ItemStack stack : cargo) {
            if (stack.isEmpty()) continue;
            ItemStack left = stack.copy();
            if (accepts(left)) {
                while (!left.isEmpty() && next < SIZE * 2) {
                    if (items.get(next).isEmpty()) items.set(next, left.split(1));
                    next++;
                }
            }
            if (!left.isEmpty()) overflow.add(left);
        }
        return overflow;
    }

    /** Select before booking a landing bay or debiting the fare. Redstone skips partial batteries. */
    public static List<Integer> select(List<ItemStack> items, int capacity, boolean manual) {
        List<Integer> slots = new ArrayList<>();
        for (int i = 0; i < SIZE && slots.size() < capacity; i++) {
            ItemStack stack = items.get(i);
            if (stack.getCount() == 1 && accepts(stack) && (manual || FeItems.full(stack))) {
                slots.add(i);
            }
        }
        return slots;
    }

    /** Move exactly the selected batteries, keeping charge components and custom data intact. */
    public static List<ItemStack> take(List<ItemStack> items, List<Integer> slots) {
        List<ItemStack> cargo = new ArrayList<>(slots.size());
        for (int slot : slots) cargo.add(items.set(slot, ItemStack.EMPTY));
        return cargo;
    }
}
