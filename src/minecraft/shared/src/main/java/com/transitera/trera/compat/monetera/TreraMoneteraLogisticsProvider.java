package com.transitera.trera.compat.monetera;

import com.monetera.mnera.api.logistics.FreightQuote;
import com.monetera.mnera.api.logistics.FreightTariff;
import com.monetera.mnera.api.logistics.LogisticsPadBlueprint;
import com.monetera.mnera.api.logistics.LogisticsProvider;
import com.monetera.mnera.api.logistics.LogisticsStationInfo;
import com.monetera.mnera.api.logistics.ShipmentRequest;
import com.monetera.mnera.api.logistics.ShipmentResult;
import com.monetera.mnera.api.logistics.TransportMode;
import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.api.network.FreightQuoteResult;
import com.transitera.trera.api.network.NetworkDispatchOutcome;
import com.transitera.trera.api.network.NetworkDispatchRequest;
import com.transitera.trera.api.network.StationStatusView;
import com.transitera.trera.core.BlockPos3i;
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.core.StationType;
import com.transitera.trera.core.VehicleKind;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToIntFunction;

/**
 * Real Transitera ({@code trera}) implementation of Monetera's {@link LogisticsProvider} SPI.
 *
 * <p>Replaces Monetera's built-in block-scan fallback ({@code providerId = "trera:maritime_and_drone"},
 * {@code priority = 50}) with full unloaded-chunk station discovery, real RF-chip / waterway / FE
 * freight quotation, programmatic Smart Port &amp; Cargo Station dispatch via
 * {@link TransiteraApi#network()}, and village Smart Port / Cargo Station pad blueprints.
 */
public class TreraMoneteraLogisticsProvider implements LogisticsProvider {

    private final ToIntFunction<String> stackLimit;

    /** Supplies the loader's actual item registry to validate one trip before payment. */
    public TreraMoneteraLogisticsProvider(ToIntFunction<String> stackLimit) {
        this.stackLimit = java.util.Objects.requireNonNull(stackLimit);
    }

    public static final String PROVIDER_ID = "trera:maritime_and_drone";
    public static final int PRIORITY = 50;
    private static final int STATION_SEARCH_RADIUS = 64;

    private static final Set<TransportMode> MODES =
            EnumSet.of(TransportMode.MARITIME, TransportMode.AIR);

    private static final List<LogisticsPadBlueprint> PAD_BLUEPRINTS = List.of(
            new LogisticsPadBlueprint(
                    "trera:smart_port_dock",
                    PROVIDER_ID,
                    TransportMode.MARITIME,
                    2,
                    9,
                    9,
                    4,
                    true,
                    false,
                    1500L,
                    ""
            ),
            new LogisticsPadBlueprint(
                    "trera:cargo_drone_pad",
                    PROVIDER_ID,
                    TransportMode.AIR,
                    3,
                    7,
                    7,
                    3,
                    false,
                    true,
                    2500L,
                    ""
            )
    );

    @Override
    public String providerId() {
        return PROVIDER_ID;
    }

    @Override
    public int priority() {
        return PRIORITY;
    }

    @Override
    public Set<TransportMode> supportedModes() {
        return MODES;
    }

    @Override
    public List<LogisticsStationInfo> findStations(
            String dimensionId,
            com.monetera.mnera.village.BlockPos3i center,
            int radiusBlocks
    ) {
        if (dimensionId == null || dimensionId.isBlank() || center == null || radiusBlocks <= 0) {
            return List.of();
        }
        List<StationStatusView> views = TransiteraApi.network().findStationsWithinRadius(
                dimensionId,
                toTreraPos(center),
                radiusBlocks
        );
        if (views.isEmpty()) {
            return List.of();
        }
        int boatSlots = TransiteraApi.vehicles().fromVehicleKind(VehicleKind.ELECTRIC_CARGO_BOAT).cargoSlots();
        int heavyDroneSlots = TransiteraApi.vehicles().fromVehicleKind(VehicleKind.HEAVY_DRONE).cargoSlots();
        List<LogisticsStationInfo> out = new ArrayList<>(views.size());
        for (StationStatusView view : views) {
            // Trade shipments must never consume batteries reserved for the player's grid.
            if (view.legacyType() == StationType.ENERGY_STATION) continue;
            boolean isPort = view.legacyType() == StationType.SMART_PORT
                    || LogisticsConstants.SMART_PORT_ID.equals(view.stationTypeId());
            TransportMode mode = isPort ? TransportMode.MARITIME : TransportMode.AIR;
            int totalCap = isPort ? boatSlots : Math.max(LogisticsConstants.STATION_OUTBOUND_SLOTS, heavyDroneSlots);
            int availableCap = isPort
                    ? totalCap
                    : (view.maxBays() <= 0
                            ? totalCap
                            : (int) Math.round(totalCap * ((double) Math.max(0, view.dockedDrones()) / view.maxBays())));

            BlockPos3i pos = view.pos();
            String stationId = view.stationTypeId() + "@" + pos.x() + "," + pos.y() + "," + pos.z();
            String displayName = view.customName().isBlank() ? view.stationTypeId() : view.customName();

            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("blockId", view.stationTypeId());
            if (!view.customName().isBlank()) {
                metadata.put("stationName", view.customName());
            }
            metadata.put("maxBays", view.maxBays());
            metadata.put("dockedDrones", view.dockedDrones());
            metadata.put("freeBays", view.freeBays());
            if (!view.rfChipId().isBlank()) {
                metadata.put("rfChipId", view.rfChipId());
            }
            if (view.chunkLoaded()) {
                metadata.put("storedFe", view.storedFe());
                metadata.put("maxFe", view.maxFe());
            }

            out.add(new LogisticsStationInfo(
                    stationId,
                    PROVIDER_ID,
                    displayName,
                    view.dimensionId(),
                    toMoneteraPos(pos),
                    mode,
                    totalCap,
                    availableCap,
                    view.chunkLoaded(),
                    metadata
            ));
        }
        return out;
    }

    @Override
    public FreightQuote quoteFreight(ShipmentRequest request) {
        if (request == null) {
            return FreightQuote.undeliverable(PROVIDER_ID, "status.mnera.logistics.undeliverable");
        }
        ResolvedRoute route = selectBestRoute(request);
        if (route == null) {
            return FreightQuote.undeliverable(PROVIDER_ID, "status.mnera.logistics.no_station");
        }
        return route.quote();
    }

    @Override
    public ShipmentResult dispatchShipment(ShipmentRequest request) {
        if (request == null) {
            return ShipmentResult.rejected("status.mnera.logistics.rejected");
        }
        ResolvedRoute route = selectBestRoute(request);
        if (route == null) {
            return ShipmentResult.rejected("status.mnera.logistics.no_station");
        }
        FreightQuote quote = route.quote();
        if (!quote.deliverable()) {
            return ShipmentResult.rejected(quote.reasonKey());
        }
        if (!request.withinBudget(quote.freightCostUc())) {
            return ShipmentResult.rejected("status.mnera.logistics.over_budget");
        }

        NetworkDispatchRequest dispatchReq = NetworkDispatchRequest.builder(
                        request.dimensionId(),
                        route.origin().pos()
                )
                .targetPos(route.destination().pos())
                .vehicleId(route.treraQuote().vehicleId())
                .autoReturn(false)
                .ignoreRedstone(true)
                .remoteTriggered(true)
                .requesterId("mnera:" + request.shipmentId())
                .build();

        NetworkDispatchOutcome outcome = TransiteraApi.network().dispatch(dispatchReq);
        if (outcome.success()) {
            long eta = outcome.transit().estimatedTicksRemaining() > 0
                    ? outcome.transit().estimatedTicksRemaining()
                    : quote.estimatedTransitTicks();
            return ShipmentResult.accepted(outcome.transitId().toString(), quote.freightCostUc(), quote.estimatedEnergyFe(), eta);
        }

        String reasonKey = outcome.failureKey().isBlank()
                ? "status.mnera.logistics.rejected"
                : outcome.failureKey();
        return ShipmentResult.rejected(reasonKey);
    }

    @Override
    public List<LogisticsPadBlueprint> padBlueprints() {
        return PAD_BLUEPRINTS;
    }

    private record ResolvedRoute(
            StationStatusView origin,
            StationStatusView destination,
            FreightQuoteResult treraQuote,
            FreightQuote quote
    ) {
    }

    private ResolvedRoute selectBestRoute(ShipmentRequest request) {
        String dim = request.dimensionId();
        List<StationStatusView> origins = TransiteraApi.network().findStationsWithinRadius(
                dim,
                toTreraPos(request.originPos()),
                STATION_SEARCH_RADIUS
        );
        List<StationStatusView> dests = TransiteraApi.network().findStationsWithinRadius(
                dim,
                toTreraPos(request.destinationPos()),
                STATION_SEARCH_RADIUS
        );
        if (origins.isEmpty() || dests.isEmpty()) {
            return null;
        }

        // A request is dispatched atomically. Never multiply a trip price by the number of stacks.
        ResolvedRoute best = null;
        for (StationStatusView origin : origins) {
            if (!origin.chunkLoaded() || origin.legacyType() == StationType.ENERGY_STATION) {
                continue;
            }
            String vehicleId = origin.metadata().get("trera:ready_vehicle");
            if (vehicleId == null || vehicleId.isBlank()) {
                continue;
            }
            var vehicle = TransiteraApi.vehicles().get(vehicleId).orElse(null);
            if (vehicle == null || !request.fitsSingleTrip(vehicle.cargoSlots(), stackLimit)) {
                continue;
            }
            if (vehicle.airborne() && origin.rfChipId().isBlank()) {
                continue;
            }
            for (StationStatusView dest : dests) {
                if (origin.pos().equals(dest.pos())) {
                    continue;
                }
                if (vehicle.airborne() ? dest.freeBays() <= 0
                        : (origin.waterBerthPos() == null || dest.waterBerthPos() == null)) {
                    continue;
                }
                if (origin.legacyType() != dest.legacyType()) {
                    continue;
                }
                FreightQuoteResult treraQuote = TransiteraApi.network().quoteFreight(
                        dim,
                        origin.pos(),
                        dest.pos(),
                        vehicleId,
                        false
                );
                if (!treraQuote.deliverable() || treraQuote.energyCost() == null) {
                    continue;
                }
                TransportMode mode = origin.legacyType() == StationType.SMART_PORT
                        ? TransportMode.MARITIME
                        : TransportMode.AIR;
                long energyFe = treraQuote.energyCost().feCost();
                if (origin.storedFe() < energyFe &&
                        Integer.parseInt(origin.metadata().getOrDefault("trera:batteries", "0"))
                                < treraQuote.energyCost().batteryCost()) {
                    continue;
                }
                long costUc = FreightTariff.oneWayUc(energyFe);
                long etaTicks = Math.max(1L, treraQuote.estimatedOneWayTicks());
                FreightQuote moneteraQuote = FreightQuote.deliverable(
                        PROVIDER_ID,
                        mode,
                        costUc,
                        energyFe,
                        etaTicks
                );
                if (best == null
                        || costUc < best.quote().freightCostUc()
                        || (costUc == best.quote().freightCostUc()
                                && etaTicks < best.quote().estimatedTransitTicks())) {
                    best = new ResolvedRoute(origin, dest, treraQuote, moneteraQuote);
                }
            }
        }
        return best;
    }

    private static BlockPos3i toTreraPos(com.monetera.mnera.village.BlockPos3i pos) {
        return new BlockPos3i(pos.x(), pos.y(), pos.z());
    }

    private static com.monetera.mnera.village.BlockPos3i toMoneteraPos(BlockPos3i pos) {
        return new com.monetera.mnera.village.BlockPos3i(pos.x(), pos.y(), pos.z());
    }
}
