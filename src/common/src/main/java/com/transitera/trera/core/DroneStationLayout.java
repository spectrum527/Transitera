package com.transitera.trera.core;

/** Shared inventory indices and panel coordinates for the two drone terminals. */
public enum DroneStationLayout {
    CARGO(9, 190, 172),
    ENERGY(10, 206, 188);

    public final int columns;
    public final int storageX;
    public final int swapX;
    public final int zoneSize;
    public final int chip;
    public final int bays;
    public final int fuel;
    public final int upgrades;
    public final int machineSlots;

    DroneStationLayout(int columns, int storageX, int swapX) {
        this.columns = columns;
        this.storageX = storageX;
        this.swapX = swapX;
        zoneSize = columns * 3;
        chip = zoneSize * 2;
        bays = chip + 1;
        fuel = bays + LogisticsConstants.CARGO_STATION_DRONE_BAYS;
        upgrades = fuel + 1;
        machineSlots = upgrades + LogisticsConstants.MACHINE_UPGRADE_SLOTS;
    }

    /** Item position in either three-row grid. */
    public int cargoX(int slot) {
        return (slot < zoneSize ? 8 : storageX) + slot % columns * 18;
    }

    /** Both grids share the same row origins. */
    public int cargoY(int slot) {
        return 87 + (slot % zoneSize) / columns * 18;
    }

    /** The energy station keeps its four upgrade sockets below the wider discharge bank. */
    public int upgradeX(int index) {
        return this == ENERGY ? 306 + index % 2 * 18 : 363;
    }

    /** Item y-coordinate of an upgrade socket. */
    public int upgradeY(int index) {
        return this == ENERGY ? 180 + index / 2 * 18 : 102 + index * 18;
    }
}
