package com.transitera.trera.core;

import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.api.catalog.LogisticsConfig;
import com.transitera.trera.api.catalog.RfChipSpec;
import com.transitera.trera.api.catalog.VehicleSpec;
import com.transitera.trera.api.catalog.VehicleSpecRegistry;
import com.transitera.trera.api.routing.FreightCostContext;
import com.transitera.trera.api.routing.FreightCostPipeline;

import java.util.Objects;

/**
 * Calculates FE and single-use battery dispatch costs for boats and drones, and resolves
 * strict non-hybrid payment plans respecting station energy priority.
 */
public final class EnergyCostCalculator {

    private EnergyCostCalculator() {
    }

    /**
     * Result of computing a drone dispatch cost with RF chip and distance validation.
     *
     * @param cost    computed energy cost, or {@code null} if validation failed
     * @param failure dispatch failure reason, or {@code null} if validation succeeded
     */
    public record CostCalculation(EnergyCost cost, DispatchFailure failure) {

        /**
         * Returns {@code true} if cost calculation succeeded.
         *
         * @return {@code true} on success
         */
        public boolean isValid() {
            return cost != null && failure == null;
        }

        /**
         * Creates a successful calculation result.
         *
         * @param cost calculated cost
         * @return valid result
         */
        public static CostCalculation ok(EnergyCost cost) {
            return new CostCalculation(Objects.requireNonNull(cost, "cost"), null);
        }

        /**
         * Creates a failed calculation result.
         *
         * @param failure failure reason
         * @return failed result
         */
        public static CostCalculation fail(DispatchFailure failure) {
            return new CostCalculation(null, Objects.requireNonNull(failure, "failure"));
        }
    }

    /**
     * Returns the departure energy cost for an Electric Smart Cargo Boat.
     * One-way defaults to 3,000 FE or 2 single-use batteries; round-trip ({@code autoReturn = true})
     * doubles departure payment to 6,000 FE or 4 single-use batteries so return is prepaid.
     * Consults {@link LogisticsConfig} and {@link FreightCostPipeline}.
     *
     * @param autoReturn whether the boat will automatically return after unloading
     * @return required boat dispatch cost
     */
    public static EnergyCost boatCost(boolean autoReturn) {
        VehicleSpec boatSpec = TransiteraApi.vehicles().fromVehicleKind(VehicleKind.ELECTRIC_CARGO_BOAT);
        FreightCostContext ctx = FreightCostContext.builder(boatSpec)
                .autoReturn(autoReturn)
                .build();
        return boatCost(autoReturn, ctx);
    }

    /**
     * Computes the departure energy cost for a surface watercraft with explicit {@link FreightCostContext}
     * evaluated through {@link TransiteraApi#costPipeline()}.
     *
     * @param autoReturn whether the watercraft will automatically return after unloading
     * @param context    freight cost evaluation context
     * @return required watercraft dispatch cost
     */
    public static EnergyCost boatCost(boolean autoReturn, FreightCostContext context) {
        return boatCost(autoReturn, context, TransiteraApi.costPipeline());
    }

    /**
     * Computes the departure energy cost for a surface watercraft through an explicit {@link FreightCostPipeline}.
     *
     * @param autoReturn whether the watercraft will automatically return after unloading
     * @param context    freight cost evaluation context
     * @param pipeline   cost modifier pipeline
     * @return required watercraft dispatch cost
     */
    public static EnergyCost boatCost(
            boolean autoReturn,
            FreightCostContext context,
            FreightCostPipeline pipeline
    ) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(pipeline, "pipeline");
        LogisticsConfig cfg = TransiteraApi.config();
        int tripFactor = autoReturn ? 2 : 1;
        double vehicleMult = context.vehicleSpec() != null ? context.vehicleSpec().energyMultiplier() : 1.0;
        EnergyCost base = new EnergyCost(
                cfg.defaultBoatOneWayFe() * tripFactor,
                cfg.defaultBoatOneWayBatteries() * tripFactor
        );
        EnergyCost scaledForVehicle = vehicleMult == 1.0
                ? base
                : FreightCostPipeline.scaleCost(base, vehicleMult);
        return pipeline.evaluate(context, scaledForVehicle);
    }

    /**
     * Computes a single-leg drone flight energy cost by actual Manhattan distance and drone variant,
     * independent of RF chip validation (useful for target-side auto-return payment and UI previews).
     *
     * @param kind              drone vehicle kind ({@link VehicleKind#STANDARD_DRONE} or {@link VehicleKind#HEAVY_DRONE})
     * @param manhattanDistance Manhattan distance in {@code [0, 1024]}
     * @return energy cost for one flight leg
     * @throws IllegalArgumentException if {@code kind} is not a drone or {@code manhattanDistance} is out of {@code [0, 1024]}
     */
    public static EnergyCost droneDistanceCost(VehicleKind kind, int manhattanDistance) {
        Objects.requireNonNull(kind, "kind");
        if (!kind.isDrone()) {
            throw new IllegalArgumentException("Expected a drone VehicleKind, got " + kind);
        }
        if (manhattanDistance < 0 || manhattanDistance > LogisticsConstants.DRONE_RANGE_BAND_3) {
            throw new IllegalArgumentException(
                    "Drone manhattanDistance must be within [0, "
                            + LogisticsConstants.DRONE_RANGE_BAND_3 + "], got " + manhattanDistance
            );
        }
        VehicleSpec spec = TransiteraApi.vehicles().fromVehicleKind(kind);
        FreightCostContext ctx = FreightCostContext.builder(spec)
                .manhattanDistance(manhattanDistance)
                .build();
        return TransiteraApi.costPipeline().evaluate(ctx, rawDroneDistanceCost(spec, manhattanDistance));
    }

    /**
     * Computes a single-leg airborne vehicle energy cost for an open {@link VehicleSpec} and any
     * non-negative {@code manhattanDistance} (including extended ranges {@code > 1024} unlocked by
     * custom Tier IV+ or unlimited {@link RfChipSpec}s).
     *
     * <p>Distances {@code <= 256}, {@code <= 512}, and {@code <= 1024} follow the canonical three
     * bands; each additional 1024-block band above 1024 adds {@code 0.5 * droneBand3Fe} FE and
     * {@code +3} base single-use batteries before applying {@link VehicleSpec#energyMultiplier()}
     * and {@link FreightCostPipeline}.
     *
     * @param vehicle           airborne vehicle specification
     * @param manhattanDistance non-negative 3D Manhattan distance
     * @return single-leg energy cost evaluated through {@link TransiteraApi#costPipeline()}
     */
    public static EnergyCost droneDistanceCost(VehicleSpec vehicle, int manhattanDistance) {
        Objects.requireNonNull(vehicle, "vehicle");
        if (!vehicle.airborne()) {
            throw new IllegalArgumentException("Expected an airborne VehicleSpec, got " + vehicle.vehicleId());
        }
        if (manhattanDistance < 0) {
            throw new IllegalArgumentException("manhattanDistance must be >= 0, got " + manhattanDistance);
        }
        FreightCostContext ctx = FreightCostContext.builder(vehicle)
                .manhattanDistance(manhattanDistance)
                .build();
        return TransiteraApi.costPipeline().evaluate(ctx, rawDroneDistanceCost(vehicle, manhattanDistance));
    }

    /** One rift crossing pays twice the third band, regardless of either dimension's coordinates. */
    static EnergyCost riftCost(FreightCostContext context, FreightCostPipeline pipeline) {
        EnergyCost base = rawDroneDistanceCost(context.vehicleSpec(), LogisticsConstants.DRONE_RANGE_BAND_3);
        return pipeline.evaluate(context, FreightCostPipeline.scaleCost(base, 2.0));
    }

    private static EnergyCost rawDroneDistanceCost(VehicleSpec vehicle, int manhattanDistance) {
        LogisticsConfig cfg = TransiteraApi.config();
        double baseFe;
        int baseBatteries;
        if (manhattanDistance <= LogisticsConstants.DRONE_RANGE_BAND_1) {
            baseFe = cfg.droneBand1Fe();
            baseBatteries = LogisticsConstants.DRONE_BAND_1_BATTERIES;
        } else if (manhattanDistance <= LogisticsConstants.DRONE_RANGE_BAND_2) {
            baseFe = cfg.droneBand2Fe();
            baseBatteries = LogisticsConstants.DRONE_BAND_2_BATTERIES;
        } else if (manhattanDistance <= LogisticsConstants.DRONE_RANGE_BAND_3) {
            baseFe = cfg.droneBand3Fe();
            baseBatteries = LogisticsConstants.DRONE_BAND_3_BATTERIES;
        } else {
            int extraBands = ((manhattanDistance - LogisticsConstants.DRONE_RANGE_BAND_3 - 1)
                    / LogisticsConstants.DRONE_RANGE_BAND_3) + 1;
            baseFe = cfg.droneBand3Fe() + extraBands * (cfg.droneBand3Fe() * 0.5);
            baseBatteries = LogisticsConstants.DRONE_BAND_3_BATTERIES + extraBands * 3;
        }

        double multiplier = vehicle.energyMultiplier();
        if (multiplier == 1.0) {
            return new EnergyCost(baseFe, baseBatteries);
        }
        return FreightCostPipeline.scaleCost(new EnergyCost(baseFe, baseBatteries), multiplier);
    }

    /**
     * Validates RF chip installation, range, and drone kind, then computes the single-leg drone
     * dispatch cost for {@code manhattanDistance}. Note that drone auto-return does NOT double
     * origin payment; return flights are paid separately at the target station using the same bands.
     *
     * @param kind              drone vehicle kind
     * @param manhattanDistance actual 3D Manhattan distance between origin and target
     * @param chip              installed RF chip tier at the dispatching station
     * @return calculation result containing either the {@link EnergyCost} or a {@link DispatchFailure}
     */
    public static CostCalculation droneCost(VehicleKind kind, int manhattanDistance, RfChipTier chip) {
        if (kind == null || !kind.isDrone()) {
            return CostCalculation.fail(DispatchFailure.INVALID_VEHICLE_FOR_STATION);
        }
        if (chip == null || !chip.isInstalled()) {
            return CostCalculation.fail(DispatchFailure.NO_RF_CHIP);
        }
        if (manhattanDistance < 0) {
            throw new IllegalArgumentException("manhattanDistance must be >= 0, got " + manhattanDistance);
        }
        RfChipSpec chipSpec = TransiteraApi.rfChips().fromTier(chip).orElse(null);
        if (chipSpec == null || !chipSpec.canReach(manhattanDistance)) {
            return CostCalculation.fail(DispatchFailure.OUT_OF_RF_RANGE);
        }
        VehicleSpec vehicleSpec = TransiteraApi.vehicles().fromVehicleKind(kind);
        FreightCostContext ctx = FreightCostContext.builder(vehicleSpec)
                .manhattanDistance(manhattanDistance)
                .rfChip(chipSpec)
                .build();
        return droneCost(vehicleSpec, manhattanDistance, chipSpec, ctx);
    }

    /**
     * Validates an open {@link RfChipSpec} and built-in drone {@link VehicleKind}, computing the
     * single-leg dispatch cost via {@link TransiteraApi#costPipeline()}.
     *
     * @param kind              drone vehicle kind
     * @param manhattanDistance 3D Manhattan distance
     * @param chip              installed RF chip specification (nullable -> {@link DispatchFailure#NO_RF_CHIP})
     * @return cost calculation result
     */
    public static CostCalculation droneCost(VehicleKind kind, int manhattanDistance, RfChipSpec chip) {
        if (kind == null || !kind.isDrone()) {
            return CostCalculation.fail(DispatchFailure.INVALID_VEHICLE_FOR_STATION);
        }
        VehicleSpec spec = TransiteraApi.vehicles().fromVehicleKind(kind);
        FreightCostContext ctx = FreightCostContext.builder(spec)
                .manhattanDistance(Math.max(0, manhattanDistance))
                .rfChip(chip)
                .build();
        return droneCost(spec, manhattanDistance, chip, ctx);
    }

    /**
     * Validates an open {@link VehicleSpec} and {@link RfChipSpec}, evaluating the final single-leg
     * drone cost through {@link TransiteraApi#costPipeline()}.
     *
     * @param vehicle           airborne vehicle spec
     * @param manhattanDistance non-negative 3D Manhattan distance
     * @param chip              installed RF chip spec (nullable -> {@link DispatchFailure#NO_RF_CHIP})
     * @param context           freight cost evaluation context (nullable -> synthesized)
     * @return cost calculation result
     */
    public static CostCalculation droneCost(
            VehicleSpec vehicle,
            int manhattanDistance,
            RfChipSpec chip,
            FreightCostContext context
    ) {
        return droneCost(vehicle, manhattanDistance, chip, context, TransiteraApi.costPipeline());
    }

    /**
     * Validates an open {@link VehicleSpec} and {@link RfChipSpec}, evaluating through an explicit
     * {@link FreightCostPipeline}.
     */
    public static CostCalculation droneCost(
            VehicleSpec vehicle,
            int manhattanDistance,
            RfChipSpec chip,
            FreightCostContext context,
            FreightCostPipeline pipeline
    ) {
        Objects.requireNonNull(pipeline, "pipeline");
        if (vehicle == null || !vehicle.airborne()) {
            return CostCalculation.fail(DispatchFailure.INVALID_VEHICLE_FOR_STATION);
        }
        if (chip == null) {
            return CostCalculation.fail(DispatchFailure.NO_RF_CHIP);
        }
        if (manhattanDistance < 0) {
            throw new IllegalArgumentException("manhattanDistance must be >= 0, got " + manhattanDistance);
        }
        if (!chip.canReach(manhattanDistance)) {
            return CostCalculation.fail(DispatchFailure.OUT_OF_RF_RANGE);
        }
        FreightCostContext effectiveCtx = context != null
                ? context
                : FreightCostContext.builder(vehicle)
                        .manhattanDistance(manhattanDistance)
                        .rfChip(chip)
                        .build();
        EnergyCost finalCost = pipeline.evaluate(effectiveCtx, rawDroneDistanceCost(vehicle, manhattanDistance));
        return CostCalculation.ok(finalCost);
    }

    /**
     * Validates positions, open {@link VehicleSpec}, and {@link RfChipSpec}, then computes the
     * single-leg drone dispatch cost between {@code origin} and {@code target}.
     */
    public static CostCalculation droneCost(
            VehicleSpec vehicle,
            BlockPos3i origin,
            BlockPos3i target,
            RfChipSpec chip,
            FreightCostContext context
    ) {
        Objects.requireNonNull(origin, "origin");
        if (target == null) {
            return CostCalculation.fail(DispatchFailure.NO_TARGET);
        }
        if (origin.equals(target)) {
            return CostCalculation.fail(DispatchFailure.SAME_STATION);
        }
        int distance = origin.manhattanDistance(target);
        FreightCostContext effectiveCtx = context != null
                ? context
                : FreightCostContext.builder(vehicle != null ? vehicle.vehicleId() : VehicleSpecRegistry.STANDARD_DRONE_ID)
                        .vehicleSpec(vehicle)
                        .endpoints(origin, target)
                        .rfChip(chip)
                        .build();
        return droneCost(vehicle, distance, chip, effectiveCtx);
    }

    /**
     * General-purpose freight cost quotation helper evaluating either a watercraft or an airborne
     * vehicle through {@link TransiteraApi#costPipeline()}.
     *
     * @param context freight cost context
     * @return evaluated {@link EnergyCost}
     */
    public static EnergyCost quoteCost(FreightCostContext context) {
        return quoteCost(context, TransiteraApi.costPipeline());
    }

    /**
     * General-purpose freight cost quotation helper evaluating through an explicit {@link FreightCostPipeline}.
     */
    public static EnergyCost quoteCost(FreightCostContext context, FreightCostPipeline pipeline) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(pipeline, "pipeline");
        VehicleSpec spec = context.vehicleSpec();
        if (spec == null && !context.vehicleId().isEmpty()) {
            spec = TransiteraApi.vehicles().get(context.vehicleId()).orElse(null);
        }
        if (spec == null || !spec.airborne()) {
            return boatCost(context.autoReturn() && !context.returnLeg(), context, pipeline);
        }
        return pipeline.evaluate(context, rawDroneDistanceCost(spec, context.manhattanDistance()));
    }

    /**
     * Validates positions, RF chip installation, and Manhattan range, then computes the single-leg
     * drone dispatch cost between {@code origin} and {@code target}.
     *
     * @param kind   drone vehicle kind
     * @param origin origin Cargo Station position
     * @param target target Cargo Station position
     * @param chip   installed RF chip tier at {@code origin}
     * @return calculation result containing either the {@link EnergyCost} or a {@link DispatchFailure}
     */
    public static CostCalculation droneCost(
            VehicleKind kind,
            BlockPos3i origin,
            BlockPos3i target,
            RfChipTier chip
    ) {
        Objects.requireNonNull(origin, "origin");
        if (target == null) {
            return CostCalculation.fail(DispatchFailure.NO_TARGET);
        }
        if (origin.equals(target)) {
            return CostCalculation.fail(DispatchFailure.SAME_STATION);
        }
        return droneCost(kind, origin.manhattanDistance(target), chip);
    }

    /**
     * Resolves a strict non-hybrid payment plan for {@code cost} using the station's available
     * FE buffer, single-use battery count, and {@link EnergyPriority}.
     * <p>
     * Checks the preferred source first; if it cannot cover the entire cost on its own, checks
     * the alternate source. Never performs a partial hybrid debit combining FE and batteries.
     *
     * @param cost               required dispatch cost
     * @param availableFe        station's current stored FE
     * @param availableBatteries station's current count of {@code mhera:single_use_battery}
     * @param priority           preferred payment source
     * @return resolved {@link PaymentPlan}
     */
    public static PaymentPlan resolvePayment(
            EnergyCost cost,
            double availableFe,
            int availableBatteries,
            EnergyPriority priority
    ) {
        Objects.requireNonNull(cost, "cost");
        Objects.requireNonNull(priority, "priority");

        boolean canPayFe = availableFe >= cost.feCost();
        boolean canPayBattery = availableBatteries >= cost.batteryCost();

        if (priority == EnergyPriority.FE_FIRST) {
            if (canPayFe) {
                return PaymentPlan.fe(cost.feCost());
            }
            if (canPayBattery) {
                return PaymentPlan.battery(cost.batteryCost());
            }
            return PaymentPlan.INSUFFICIENT;
        } else {
            if (canPayBattery) {
                return PaymentPlan.battery(cost.batteryCost());
            }
            if (canPayFe) {
                return PaymentPlan.fe(cost.feCost());
            }
            return PaymentPlan.INSUFFICIENT;
        }
    }
}
