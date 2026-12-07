package com.transitera.trera.forge.compat.monetera;

import com.monetera.mnera.api.MoneteraApi;
import com.monetera.mnera.api.logistics.FreightQuote;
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
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.core.StationType;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Isolated Monetera ({@code mnera >= 3.0.0}) {@link LogisticsProvider} implementation delegating
 * station discovery (including unloaded chunks), freight quoting, village logistics pad blueprints,
 * and autonomous maritime/drone dispatch to {@link TransiteraApi#network()}.
 *
 * <p>Loaded exclusively via {@link TreraMoneteraBridge} when {@code mnera} is present at runtime.
 */
public final class TreraMoneteraLogisticsProvider implements LogisticsProvider {

    public static final String PROVIDER_ID = "trera:maritime_and_drone";
    public static final int PRIORITY = 50;

    private static final int STATION_MATCH_RADIUS_BLOCKS = 96;
    private static final double EU_PER_UC = 200.0;
    private static final Set<TransportMode> MODES =
            Set.copyOf(EnumSet.of(TransportMode.MARITIME, TransportMode.AIR));

    private static final List<LogisticsPadBlueprint> PAD_BLUEPRINTS = List.of(
            new LogisticsPadBlueprint(
                    "trera:smart_port_dock",
                    PROVIDER_ID,
                    TransportMode.MARITIME,
                    2,
                    7,
                    7,
                    2,
                    true,
                    false,
                    1200L,
                    LogisticsConstants.SMART_PORT_ID
            ),
            new LogisticsPadBlueprint(
                    "trera:cargo_drone_pad",
                    PROVIDER_ID,
                    TransportMode.AIR,
                    3,
                    5,
                    5,
                    3,
                    false,
                    true,
                    1800L,
                    LogisticsConstants.CARGO_STATION_ID
            )
    );

    public static final TreraMoneteraLogisticsProvider INSTANCE = new TreraMoneteraLogisticsProvider();

    private TreraMoneteraLogisticsProvider() {
    }

    /** Registers this provider into {@link MoneteraApi#logistics()}. */
    public static void registerWithMonetera() {
        MoneteraApi.logistics().register(INSTANCE);
    }

    /** Unregisters this provider from {@link MoneteraApi#logistics()}. */
    public static void unregisterFromMonetera() {
        MoneteraApi.logistics().unregister(PROVIDER_ID);
    }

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
        if (dimensionId == null || dimensionId.isBlank() || center == null || radiusBlocks < 0) {
            return List.of();
        }
        List<StationStatusView> views = TransiteraApi.network()
                .findStationsWithinRadius(dimensionId, toTreraPos(center), radiusBlocks);
        if (views.isEmpty()) {
            return List.of();
        }
        List<LogisticsStationInfo> out = new ArrayList<>(views.size());
        for (StationStatusView view : views) {
            out.add(toMoneteraStation(view));
        }
        return List.copyOf(out);
    }

    @Override
    public FreightQuote quoteFreight(ShipmentRequest request) {
        if (request == null) {
            return FreightQuote.undeliverable(PROVIDER_ID, "status.mnera.logistics.undeliverable");
        }
        MatchedRoute match = findBestCompatiblePair(request);
        if (match == null) {
            return FreightQuote.undeliverable(PROVIDER_ID, "status.trera.failure.target_not_found");
        }
        FreightQuoteResult quote = match.quote();
        if (!quote.deliverable()) {
            String key = quote.failure() != null
                    ? quote.failure().translationKey()
                    : "status.mnera.logistics.undeliverable";
            return FreightQuote.undeliverable(PROVIDER_ID, key);
        }
        double eu = quote.energyCost().euCost();
        long ucCost = euToUc(eu);
        TransportMode mode = match.origin().legacyType() == StationType.SMART_PORT
                ? TransportMode.MARITIME
                : TransportMode.AIR;
        return FreightQuote.deliverable(
                PROVIDER_ID,
                mode,
                ucCost,
                Math.max(0L, Math.round(eu)),
                quote.estimatedOneWayTicks()
        );
    }

    @Override
    public ShipmentResult dispatchShipment(ShipmentRequest request) {
        if (request == null) {
            return ShipmentResult.rejected("status.mnera.logistics.rejected");
        }
        MatchedRoute match = findBestCompatiblePair(request);
        if (match == null || !match.quote().deliverable()) {
            String key = (match != null && match.quote().failure() != null)
                    ? match.quote().failure().translationKey()
                    : "status.trera.failure.target_not_found";
            return ShipmentResult.rejected(key);
        }
        long ucCost = euToUc(match.quote().energyCost().euCost());
        if (ucCost > request.maxFreightBudgetUc()) {
            return ShipmentResult.rejected("status.mnera.logistics.over_budget");
        }

        NetworkDispatchRequest dispatchReq = NetworkDispatchRequest.builder(
                        request.dimensionId(),
                        match.origin().pos()
                )
                .targetPos(match.destination().pos())
                .vehicleId(match.quote().vehicleId())
                .ignoreRedstone(true)
                .remoteTriggered(true)
                .requesterId("mnera:" + request.shipmentId())
                .build();
        NetworkDispatchOutcome outcome = TransiteraApi.network().dispatch(dispatchReq);
        if (!outcome.success()) {
            String key = !outcome.failureKey().isBlank()
                    ? outcome.failureKey()
                    : (outcome.failure() != null
                            ? outcome.failure().translationKey()
                            : "status.mnera.logistics.rejected");
            return ShipmentResult.rejected(key);
        }
        return ShipmentResult.accepted(
                outcome.transitId().toString(),
                ucCost,
                match.quote().estimatedOneWayTicks()
        );
    }

    @Override
    public List<LogisticsPadBlueprint> padBlueprints() {
        return PAD_BLUEPRINTS;
    }

    private record MatchedRoute(
            StationStatusView origin,
            StationStatusView destination,
            FreightQuoteResult quote
    ) {
    }

    private static MatchedRoute findBestCompatiblePair(ShipmentRequest request) {
        String dim = request.dimensionId();
        List<StationStatusView> origins = TransiteraApi.network().findStationsWithinRadius(
                dim, toTreraPos(request.originPos()), STATION_MATCH_RADIUS_BLOCKS);
        List<StationStatusView> dests = TransiteraApi.network().findStationsWithinRadius(
                dim, toTreraPos(request.destinationPos()), STATION_MATCH_RADIUS_BLOCKS);
        if (origins.isEmpty() || dests.isEmpty()) {
            return null;
        }

        MatchedRoute best = null;
        for (StationStatusView origin : origins) {
            for (StationStatusView dest : dests) {
                if (origin.pos().equals(dest.pos())) {
                    continue;
                }
                if (origin.legacyType() == null || origin.legacyType() != dest.legacyType()) {
                    continue;
                }
                FreightQuoteResult quote = TransiteraApi.network().quoteFreight(
                        dim, origin.pos(), dest.pos(), null, false);
                if (!quote.deliverable()) {
                    continue;
                }
                if (best == null || quote.energyCost().euCost() < best.quote().energyCost().euCost()) {
                    best = new MatchedRoute(origin, dest, quote);
                }
            }
        }
        return best;
    }

    private static LogisticsStationInfo toMoneteraStation(StationStatusView view) {
        boolean isPort = view.legacyType() == StationType.SMART_PORT;
        TransportMode mode = isPort ? TransportMode.MARITIME : TransportMode.AIR;
        int totalCap = isPort
                ? LogisticsConstants.BOAT_CARGO_SLOTS
                : Math.max(1, view.maxBays()) * LogisticsConstants.STANDARD_DRONE_CARGO_SLOTS;
        int availCap = isPort
                ? LogisticsConstants.BOAT_CARGO_SLOTS
                : Math.max(0, view.freeBays()) * LogisticsConstants.STANDARD_DRONE_CARGO_SLOTS;
        String stationId = view.stationTypeId() + "@"
                + view.pos().x() + "," + view.pos().y() + "," + view.pos().z();
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("stationTypeId", view.stationTypeId());
        meta.put("maxBays", view.maxBays());
        meta.put("freeBays", view.freeBays());
        meta.put("dockedDrones", view.dockedDrones());
        if (!view.rfChipId().isBlank()) {
            meta.put("rfChipId", view.rfChipId());
        }
        if (view.waterBerthPos() != null) {
            meta.put("hasWaterBerth", true);
        }
        return new LogisticsStationInfo(
                stationId,
                PROVIDER_ID,
                view.displayName(),
                view.dimensionId(),
                toMoneteraPos(view.pos()),
                mode,
                totalCap,
                availCap,
                view.chunkLoaded(),
                meta
        );
    }

    private static long euToUc(double eu) {
        if (!Double.isFinite(eu) || eu <= 0.0) {
            return 1L;
        }
        return Math.max(1L, Math.round(eu / EU_PER_UC));
    }

    private static com.transitera.trera.core.BlockPos3i toTreraPos(com.monetera.mnera.village.BlockPos3i pos) {
        return new com.transitera.trera.core.BlockPos3i(pos.x(), pos.y(), pos.z());
    }

    private static com.monetera.mnera.village.BlockPos3i toMoneteraPos(com.transitera.trera.core.BlockPos3i pos) {
        return new com.monetera.mnera.village.BlockPos3i(pos.x(), pos.y(), pos.z());
    }
}
