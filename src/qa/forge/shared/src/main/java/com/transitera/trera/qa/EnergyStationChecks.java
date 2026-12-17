package com.transitera.trera.qa;

import com.machinera.mhera.access.MachineAccess.Channel;
import com.machinera.mhera.access.MachineAccess.Mode;
import com.machinera.mhera.access.MachineAccess;
import com.machinera.mhera.content.PowerGrid;
import com.machinera.mhera.power.EuItems;
import com.machinera.mhera.power.FeItems;
import com.transitera.trera.forge.TreraRegistries;
import com.transitera.trera.forge.block.EnergyStationBlockEntity;
import com.transitera.trera.forge.gui.CargoStationMenu;
import com.transitera.trera.forge.util.TreraCoords;
import com.transitera.trera.forge.world.LogisticsLevelManager;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.registries.ForgeRegistries;

/** Real Forge capability views, redstone pulses, discharge-funded return flight and world reload. */
final class EnergyStationChecks {
    private static final BlockPos ORIGIN = new BlockPos(-20, -58, -12);
    private static final BlockPos TARGET = new BlockPos(-16, -58, -12);
    private static final BlockPos PERSIST = new BlockPos(-38, -58, -110);

    private static EnergyStationBlockEntity place(ServerLevel level, BlockPos pos) {
        level.setBlockAndUpdate(pos, TreraRegistries.ENERGY_STATION_BLOCK.get().defaultBlockState());
        var station = (EnergyStationBlockEntity) level.getBlockEntity(pos);
        station.syncRegistry(level);
        return station;
    }

    private static ItemStack battery(long charge) {
        ItemStack stack = TreraQaHelpers.itemStack("mhera:re_battery", 1);
        EuItems.restoreEnergy(stack, charge);
        return stack;
    }

    private static ItemStack highRateBattery(long charge) {
        String id = ForgeRegistries.ITEMS.containsKey(ResourceLocation.tryParse("mhera:ternary_lithium_battery"))
                ? "mhera:ternary_lithium_battery" : "mhera:charging_lapotron_crystal";
        ItemStack stack = TreraQaHelpers.itemStack(id, 1);
        EuItems.restoreEnergy(stack, charge);
        return stack;
    }

    private static ItemStack ioUpgrades(int count) {
        return count == 0 ? ItemStack.EMPTY : TreraQaHelpers.itemStack("mhera:transformer_upgrade", count);
    }

    private static void verifyIo(ServerLevel level, EnergyStationBlockEntity station, TreraQaAssert checks) {
        long limit = PowerGrid.cableRating("uhv_cable");
        int slot = station.layout().upgrades;
        for (int count = 0; count <= 5; count++) {
            station.setItem(slot, ioUpgrades(Math.min(3, count)));
            station.setItem(slot + 1, ioUpgrades(Math.max(0, count - 3)));
            int tier = Math.min(4, count);
            long rate = 512L << (2 * tier);
            boolean portOk = station.maxReceive() == rate && station.maxExtract() == rate;
            var sync = station.buildSyncPacket(level);
            checks.check("energy.io.tier." + count, portOk && station.feCapacity() == limit
                    && sync.ioUpgrades() == tier && sync.inputLimit() == rate,
                    "cap=" + station.feCapacity() + ", rate=" + station.maxReceive() + ", sync=" + sync.inputLimit());
        }
        station.setItem(30, highRateBattery(limit * 2));
        station.setItem(0, highRateBattery(0));
        station.serverTick(level);
        long charged = FeItems.stored(station.getItem(0));
        long remaining = FeItems.stored(station.getItem(30));
        checks.check("energy.io.banks", charged == limit && remaining == limit && station.getStoredFe() == 0
                && station.getCapability(ForgeCapabilities.ENERGY, Direction.UP)
                        .orElseThrow(AssertionError::new).receiveEnergy(1, true) == 0, "charged=" + charged + ", remaining=" + remaining);
        station.clearContent();
        checks.check("energy.io.removed", station.maxReceive() == 512 && station.maxExtract() == 512,
                "rate=" + station.maxReceive());
    }

    static void setup(ServerLevel level, Player player, TreraQaAssert qa) {
        var station = place(level, ORIGIN);
        verifyIo(level, place(level, TARGET), qa);
        var menu = new CargoStationMenu(71, player.getInventory(), station);
        var remote = new CargoStationMenu(72, player.getInventory(), station, ORIGIN.north(), "test");
        qa.check("energy.menu", menu.slots.size() == 108 && station.getContainerSize() == 72
                && menu.showsAccessPanel() && !remote.showsAccessPanel()
                && !remote.getSlot(59).mayPlace(battery(1)) && !remote.getSlot(59).mayPickup(player),
                "layout and remote protection");
        for (String id : List.of("re_battery", "advanced_re_battery", "energy_crystal", "lapotron_crystal",
                "lead_acid_battery", "lithium_iron_phosphate_battery", "ternary_lithium_battery")) {
            if (!ForgeRegistries.ITEMS.containsKey(ResourceLocation.tryParse("mhera:" + id))) continue;
            ItemStack cell = TreraQaHelpers.itemStack("mhera:" + id, 1);
            qa.check("energy.battery." + id, station.canPlaceItem(29, cell) && station.canPlaceItem(59, cell)
                    && FeItems.charge(cell, 100) == 100 && FeItems.discharge(cell, 100) == 100, id);
        }
        player.getInventory().setItem(9, TreraQaHelpers.itemStack("mhera:re_battery", 32));
        menu.quickMoveStack(player, 72);
        qa.check("energy.shift_split", station.getItem(29).getCount() == 1 && station.getItem(30).isEmpty()
                && player.getInventory().getItem(9).getCount() == 2, "30 single cells");
        player.getInventory().clearContent();
        station.clearContent();
        var inventory = station.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.SOUTH).orElseThrow(AssertionError::new);
        var tool = TreraQaHelpers.itemStack("mhera:electric_wrench", 1);
        qa.check("energy.sided_slots", inventory.getSlots() == 61 && !menu.getSlot(0).mayPlace(tool)
                && !inventory.insertItem(0, tool, false).isEmpty()
                && !inventory.insertItem(30, battery(0), false).isEmpty()
                && inventory.insertItem(29, TreraQaHelpers.itemStack("mhera:re_battery", 5), true).getCount() == 4
                && station.getItem(29).isEmpty()
                && inventory.insertItem(29, TreraQaHelpers.itemStack("mhera:re_battery", 5), false).getCount() == 4
                && !inventory.insertItem(29, battery(0), false).isEmpty()
                && station.getItem(29).getCount() == 1, "battery sockets and fuel");
        var cached = station.getCapability(ForgeCapabilities.ENERGY, Direction.UP).orElseThrow(AssertionError::new);
        qa.check("energy.side_masks", MachineAccess.set(station, Channel.ENERGY, 0, Mode.INPUT.ordinal())
                && MachineAccess.set(station, Channel.ENERGY, 1, Mode.OUTPUT.ordinal())
                && MachineAccess.set(station, Channel.ENERGY, 4, Mode.BLOCKED.ordinal())
                && MachineAccess.set(station, Channel.ITEM, 5, Mode.BLOCKED.ordinal())
                && !inventory.insertItem(1, battery(0), false).isEmpty()
                && !station.getCapability(ForgeCapabilities.ENERGY, Direction.NORTH).isPresent(), "blocked faces");
        var down = station.getCapability(ForgeCapabilities.ENERGY, Direction.DOWN).orElseThrow(AssertionError::new);
        qa.check("energy.sided_fe", !cached.canExtract() && cached.receiveEnergy(1000, true) == 512
                && station.getStoredFe() == 0 && cached.receiveEnergy(1000, false) == 512
                && down.receiveEnergy(1, false) == 0 && cached.extractEnergy(1, false) == 0
                && down.extractEnergy(412, false) == 412, "simulated + committed");
        station.setItem(59, battery(500));
        station.setItem(0, new ItemStack(Items.DIRT));
        qa.check("energy.non_battery", station.getItem(0).isEmpty(), "direct placement rejected");
    }

    static void launch(ServerLevel level, TreraQaAssert qa) {
        var station = (EnergyStationBlockEntity) level.getBlockEntity(ORIGIN);
        long charged = FeItems.stored(station.getItem(29));
        long left = FeItems.stored(station.getItem(59));
        qa.check("energy.both_banks", charged > 0 && left < 500
                && charged + left + station.getStoredFe() == 600, charged + "/" + left + "/" + station.getStoredFe());
        station.clearContent();
        FeFixture.set(station, 20000);
        station.setTargetPos(TARGET);
        station.setItem(60, TreraQaHelpers.itemStack("trera:rf_chip_1", 1));
        station.setItem(61, TreraQaHelpers.itemStack("trera:transport_drone", 1));
        station.setItem(0, battery(250));
        level.setBlockAndUpdate(ORIGIN.north(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        qa.check("energy.no_full_no_fare", station.getStoredFe() == 20000 && station.getDockedBayMask() == 1
                && station.getStatusKey().equals("status.trera.failure.no_battery_cargo"), station.getStatusKey());
        level.setBlockAndUpdate(ORIGIN.north(), Blocks.AIR.defaultBlockState());
        station.setAutoReturn(true);
        station.setItem(29, battery(40000));
        station.setItem(66, TreraQaHelpers.itemStack("trera:transport_drone", 1));
        level.setBlockAndUpdate(ORIGIN.north(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        qa.check("energy.redstone_only_full", station.getItem(29).isEmpty() && FeItems.stored(station.getItem(0)) == 250
                && station.getDockedBayMask() == 32 && station.getStoredFe() == 16800, station.getStatusKey());
        level.setBlockAndUpdate(ORIGIN.north(), Blocks.AIR.defaultBlockState());
        station.setAutoReturn(false);
        station.setItem(1, battery(0));
        qa.check("energy.manual_partial_and_empty", station.tryDispatch(level, true)
                && station.getItem(0).isEmpty() && station.getItem(1).isEmpty()
                && station.getStoredFe() == 13600, station.getStatusKey());
    }

    static boolean inFlight(ServerLevel level) {
        return LogisticsLevelManager.activeTransits(level).stream().anyMatch(record ->
                record.originPos().equals(TreraCoords.toCore(ORIGIN))
                        || record.originPos().equals(TreraCoords.toCore(TARGET)));
    }

    static void verifyDelivery(ServerLevel level, TreraQaAssert qa) {
        var station = (EnergyStationBlockEntity) level.getBlockEntity(TARGET);
        long total = station.getStoredFe();
        int cells = 0;
        for (int i = 30; i < 60; i++) {
            if (!station.getItem(i).isEmpty()) cells++;
            total += FeItems.stored(station.getItem(i));
        }
        var home = (EnergyStationBlockEntity) level.getBlockEntity(ORIGIN);
        qa.check("energy.return_paid_by_delivery", cells == 3 && total == 40250 - 3200 && station.getStoredFe() > 0
                && Integer.bitCount(station.getDockedBayMask()) == 1 && Integer.bitCount(home.getDockedBayMask()) == 1,
                "cells=" + cells + ", FE=" + total + ", masks=" + station.getDockedBayMask() + "/" + home.getDockedBayMask());
    }

    static void write(ServerLevel level) {
        var station = place(level, PERSIST);
        FeFixture.set(station, 1234);
        station.setItem(29, battery(40000));
        station.setItem(59, battery(0));
        station.setItem(66, TreraQaHelpers.itemStack("trera:transport_drone", 1));
        MachineAccess.set(station, Channel.ENERGY, 2, Mode.OUTPUT.ordinal());
    }

    static void read(ServerLevel level, TreraQaAssert qa) {
        var station = (EnergyStationBlockEntity) level.getBlockEntity(PERSIST);
        qa.check("energy.cold_restart", station != null && station.getStoredFe() == 1234
                && FeItems.stored(station.getItem(29)) == 40000 && !station.getItem(59).isEmpty()
                && station.getDockedBayMask() == 32 && MachineAccess.packed(station, Channel.ENERGY) == 32,
                "battery banks, drone and side modes");
    }
}
