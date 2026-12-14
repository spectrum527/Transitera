import com.monetera.mnera.api.logistics.CargoItem;
import com.monetera.mnera.api.logistics.ShipmentRequest;
import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.api.network.*;
import com.transitera.trera.compat.monetera.TreraMoneteraLogisticsProvider;
import com.transitera.trera.core.*;
import java.util.*;

/** Runs against a paired set of production JARs with an in-memory port and navigable channel. */
public final class FreightContract implements LogisticsNetworkBackend {
    private final StationRegistry registry = new StationRegistry(dimensionId());
    private final VirtualTransitEngine engine = new VirtualTransitEngine(registry);
    private final BlockPos3i origin = new BlockPos3i(0, 62, 0);
    private final BlockPos3i target = new BlockPos3i(80, 62, 0);
    private long fe = 57_600;
    private int batteries = 2;
    private boolean docked = true;
    private int calls;
    private boolean launchBlocked;
    private final WaterGrid water = new WaterGrid() {
        public boolean isNavigableWater(int x, int y, int z) {
            return y == 62 && x >= 0 && x <= 80 && Math.abs(z) <= 3;
        }
        public boolean isPassableHeadroom(int x, int y, int z) {
            return y == 63;
        }
    };

    private FreightContract() {
        registry.register(origin, StationType.SMART_PORT, "West", new BlockPos3i(1, 62, 0));
        registry.register(target, StationType.SMART_PORT, "East", new BlockPos3i(79, 62, 0));
        TransiteraApi.network().registerBackend(this);
    }

    public String dimensionId() { return "minecraft:overworld"; }
    public StationRegistry stationRegistry() { return registry; }
    public VirtualTransitEngine transitEngine() { return engine; }

    public Optional<StationStatusView> getStation(BlockPos3i pos) {
        return registry.get(pos).map(entry -> new StationStatusView(
                dimensionId(), pos, StationType.SMART_PORT.blockId(), StationType.SMART_PORT,
                entry.customName(), entry.waterBerthPos(), 0, 0, 0, 0, true, fe, 57_600L,
                "", null, false, Map.of("trera:ready_vehicle",
                        docked && pos.equals(origin) ? "trera:electric_cargo_boat" : "",
                        "trera:batteries", Integer.toString(batteries))));
    }

    public NetworkDispatchOutcome dispatch(NetworkDispatchRequest request) {
        calls++;
        var result = engine.dispatchBoat(new VirtualTransitEngine.BoatDispatchRequest(
                UUID.randomUUID(), request.originPos(), request.targetPos(), request.autoReturn(),
                true, docked && !launchBlocked, false, UpgradeSummary.EMPTY, fe, batteries,
                EnergyPriority.FE_FIRST, water, null), request.remoteTriggered());
        if (!result.isSuccess()) return NetworkDispatchOutcome.fail(result.failure());
        fe -= result.payment().feToSpend();
        batteries -= result.payment().batteriesToSpend();
        docked = false;
        return NetworkDispatchOutcome.ok(
                TransitStatusView.fromTransitRecord(dimensionId(), result.transit()), result.payment());
    }

    private ShipmentRequest request(int count, long budget) {
        return new ShipmentRequest("port-order", null, dimensionId(),
                new com.monetera.mnera.village.BlockPos3i(0, 62, 0),
                new com.monetera.mnera.village.BlockPos3i(80, 62, 0), null, null, null,
                List.of(new CargoItem("minecraft:iron_ingot", count)), budget, 0);
    }

    private static void require(boolean value, String reason) {
        if (!value) throw new AssertionError(reason);
    }

    public static void main(String[] args) {
        var blocked = new FreightContract();
        blocked.launchBlocked = true;
        var guarded = new TreraMoneteraLogisticsProvider(id -> 64);
        var refused = guarded.dispatchShipment(blocked.request(64, 15));
        require(!refused.accepted() && refused.trackingId().isEmpty()
                && refused.chargedFreightUc() == 0 && blocked.calls == 1
                && blocked.fe == 57_600 && blocked.batteries == 2
                && blocked.engine.activeTransits().isEmpty(), "failed launch changed state");
        for (int count : new int[] {1, 64, 65, 640}) {
            for (boolean battery : new boolean[] {false, true}) {
                var backend = new FreightContract();
                if (battery) backend.fe = 1;
                var provider = new TreraMoneteraLogisticsProvider(id -> 64);
                var order = backend.request(count, 15);
                var quote = provider.quoteFreight(order);
                require(quote.deliverable() && quote.estimatedEnergyFe() == 12_000
                        && quote.freightCostUc() == 15, "invalid quote " + quote);
                require(!provider.dispatchShipment(backend.request(count, 14)).accepted(),
                        "low budget accepted");
                require(!provider.dispatchShipment(backend.request(54 * 64 + 1, 15)).accepted(),
                        "overload accepted");
                require(backend.calls == 0, "invalid dispatch reached the backend");
                var result = provider.dispatchShipment(order);
                require(result.accepted() && result.estimatedEnergyFe() == 12_000
                        && result.chargedFreightUc() == 15, "dispatch failed " + result);
                require(!provider.dispatchShipment(order).accepted(), "missing boat accepted");
                require(backend.calls == 1 && backend.engine.activeTransits().size() == 1,
                        "more than one transit");
                require(backend.fe == (battery ? 1 : 45_600) && backend.batteries == (battery ? 0 : 2),
                        "unexpected payment");
            }
        }
    }
}
