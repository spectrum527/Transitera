package com.transitera.trera.api.catalog;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable open specification for a disposable battery/fuel item accepted in a station's
 * single-use battery slot.
 *
 * @param fuelId            canonical lowercase registration key
 * @param itemOrTagId       qualified item ID (e.g. {@code "mhera:single_use_battery"}) or {@code #tag} spec
 * @param isTag             {@code true} when matching by item tag
 * @param batteryEquivalent number of standard single-use battery credits provided per item ({@code >= 1})
 * @param euEquivalent      reference EU equivalent per item ({@code >= 0}, e.g. {@code 1500.0} for 1 standard battery)
 * @param metadata          immutable custom extension metadata map
 */
public record BatteryFuelSpec(
        String fuelId,
        String itemOrTagId,
        boolean isTag,
        int batteryEquivalent,
        double euEquivalent,
        Map<String, String> metadata
) {

    /** Reference EU equivalent of one standard {@code mhera:single_use_battery} credit. */
    public static final double DEFAULT_SINGLE_BATTERY_EU_EQUIVALENT = 1_500.0;

    /**
     * Compact constructor validating invariants and normalizing IDs.
     */
    public BatteryFuelSpec {
        fuelId = normalizeRequired(fuelId, "fuelId");
        itemOrTagId = normalizeRequired(itemOrTagId, "itemOrTagId");
        if (isTag && !itemOrTagId.startsWith("#")) {
            itemOrTagId = "#" + itemOrTagId;
        } else if (itemOrTagId.startsWith("#")) {
            isTag = true;
        }
        if (batteryEquivalent < 1) {
            throw new IllegalArgumentException("batteryEquivalent must be >= 1, got " + batteryEquivalent);
        }
        if (!Double.isFinite(euEquivalent) || euEquivalent < 0.0) {
            throw new IllegalArgumentException("euEquivalent must be finite and >= 0, got " + euEquivalent);
        }
        metadata = metadata == null || metadata.isEmpty()
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(metadata));
    }

    /** Convenience constructor for an exact item fuel with default metadata. */
    public static BatteryFuelSpec forItem(String itemId, int batteryEquivalent, double euEquivalent) {
        String norm = normalizeRequired(itemId, "itemId");
        if (norm.startsWith("#")) {
            throw new IllegalArgumentException("Use forTag for tag specs, got " + itemId);
        }
        return new BatteryFuelSpec(norm, norm, false, batteryEquivalent, euEquivalent, Map.of());
    }

    /** Convenience constructor for an exact item fuel scaling EU equivalent proportionally. */
    public static BatteryFuelSpec forItem(String itemId, int batteryEquivalent) {
        return forItem(itemId, batteryEquivalent, batteryEquivalent * DEFAULT_SINGLE_BATTERY_EU_EQUIVALENT);
    }

    /** Convenience constructor for an item tag fuel (e.g. {@code "#trera:single_use_batteries"}). */
    public static BatteryFuelSpec forTag(String tagId, int batteryEquivalent, double euEquivalent) {
        String norm = normalizeRequired(tagId, "tagId");
        String withHash = norm.startsWith("#") ? norm : "#" + norm;
        return new BatteryFuelSpec(withHash, withHash, true, batteryEquivalent, euEquivalent, Map.of());
    }

    /** Returns the tag identifier without a leading {@code '#'} prefix when {@link #isTag()} is {@code true}. */
    public String rawTagId() {
        return isTag && itemOrTagId.startsWith("#") ? itemOrTagId.substring(1) : itemOrTagId;
    }

    private static String normalizeRequired(String raw, String name) {
        Objects.requireNonNull(raw, name + " must not be null");
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return normalized;
    }
}
