package com.transitera.trera.api;

/**
 * Precedence layers governing all open registries in Transitera's Four-Layer Autonomous Logistics API.
 *
 * <p>Higher-precedence layers override lower-precedence layers for the same canonical key:
 * {@code BUILT_IN < SPI_API < DATAPACK < CONFIG}.
 *
 * <p>During a server {@code /reload} or {@code /trera reload}, {@link #DATAPACK} and {@link #CONFIG}
 * layers are cleared and reloaded while {@link #BUILT_IN} and {@link #SPI_API} registrations persist.
 */
public enum RegistrationLayer {

    /** Hardcoded Transitera built-in defaults (lowest precedence). */
    BUILT_IN(0, false),

    /** Registrations contributed by Java SPI providers or runtime mod API calls. */
    SPI_API(1, false),

    /** Entries loaded from datapacks (cleared and re-applied on {@code /reload}). */
    DATAPACK(2, true),

    /** Entries loaded from server/modpack config files (highest precedence, reloadable). */
    CONFIG(3, true);

    private final int precedence;
    private final boolean reloadable;

    RegistrationLayer(int precedence, boolean reloadable) {
        this.precedence = precedence;
        this.reloadable = reloadable;
    }

    /**
     * Returns the numeric precedence of this layer (higher values override lower values).
     *
     * @return precedence in {@code [0, 3]}
     */
    public int precedence() {
        return precedence;
    }

    /**
     * Returns {@code true} if this layer is cleared during {@code /reload} ({@link #DATAPACK} or {@link #CONFIG}).
     *
     * @return {@code true} when cleared on datapack reload
     */
    public boolean isReloadable() {
        return reloadable;
    }
}
