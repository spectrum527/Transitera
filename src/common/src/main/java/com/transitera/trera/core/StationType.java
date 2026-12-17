package com.transitera.trera.core;

import java.util.Optional;

/**
 * Logistics station block categories supported by Transitera.
 */
public enum StationType {

    /** Waterway Smart Port dispatching Electric Smart Cargo Boats. */
    SMART_PORT(LogisticsConstants.SMART_PORT_ID, 0),

    /** Airway Cargo Station dispatching Standard and Heavy Transport Drones. */
    CARGO_STATION(LogisticsConstants.CARGO_STATION_ID, LogisticsConstants.CARGO_STATION_DRONE_BAYS),

    /** Battery transport has its own routes, with the same drones and landing rules. */
    ENERGY_STATION(LogisticsConstants.ENERGY_STATION_ID, LogisticsConstants.CARGO_STATION_DRONE_BAYS);

    private final String blockId;
    private final int maxDroneBays;

    StationType(String blockId, int maxDroneBays) {
        this.blockId = blockId;
        this.maxDroneBays = maxDroneBays;
    }

    /**
     * Returns the canonical qualified block registry ID for this station type.
     *
     * @return block registry ID
     */
    public String blockId() {
        return blockId;
    }

    /**
     * Returns the maximum number of physical drone landing bays on this station type.
     *
     * @return {@code 6} for both drone terminals, {@code 0} for {@link #SMART_PORT}
     */
    public int maxDroneBays() {
        return maxDroneBays;
    }

    /** Initial buffer size before storage upgrades. */
    public int baseCapacityFe() {
        return this == ENERGY_STATION
                ? LogisticsConstants.ENERGY_STATION_CAPACITY_FE : LogisticsConstants.BASE_ENERGY_CAPACITY_FE;
    }

    /** Combined rate across all faces, applied independently to input and output. */
    public int ioFePerTick(int upgradeCount) {
        int count = Math.max(0, Math.min(upgradeCount, LogisticsConstants.MAX_IO_UPGRADES));
        int base = this == ENERGY_STATION
                ? LogisticsConstants.ENERGY_STATION_BASE_IO_FE_PER_TICK : LogisticsConstants.BASE_INPUT_FE_PER_TICK;
        return base << (2 * count);
    }

    /** Localized fallback used by the operation terminal and communication probes. */
    public String unnamedKey() {
        return switch (this) {
            case SMART_PORT -> "gui.trera.terminal.unnamed_port";
            case CARGO_STATION -> "gui.trera.terminal.unnamed_cargo";
            case ENERGY_STATION -> "gui.trera.terminal.unnamed_energy";
        };
    }

    /** Both aerial station types can reserve and park drones. */
    public boolean isDroneStation() {
        return maxDroneBays > 0;
    }

    /**
     * Returns whether this station type can dispatch and receive the specified vehicle kind.
     *
     * @param kind vehicle kind
     * @return {@code true} if compatible
     */
    public boolean supportsVehicle(VehicleKind kind) {
        if (kind == null) {
            return false;
        }
        return kind.isDrone() == isDroneStation();
    }

    /**
     * Looks up a station type by its canonical qualified block ID.
     *
     * @param blockId qualified block ID
     * @return matching station type, or empty if unrecognized
     */
    public static Optional<StationType> fromBlockId(String blockId) {
        if (blockId == null) {
            return Optional.empty();
        }
        for (StationType type : values()) {
            if (type.blockId.equals(blockId)) {
                return Optional.of(type);
            }
        }
        return Optional.empty();
    }
}
