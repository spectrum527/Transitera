package com.transitera.trera.api;

import com.transitera.trera.api.catalog.BatteryFuelRegistry;
import com.transitera.trera.api.catalog.LogisticsConfig;
import com.transitera.trera.api.catalog.LogisticsUpgradeRegistry;
import com.transitera.trera.api.catalog.RfChipRegistry;
import com.transitera.trera.api.catalog.StationTypeRegistry;
import com.transitera.trera.api.catalog.VehicleSpecRegistry;
import com.transitera.trera.api.event.LogisticsEvent;
import com.transitera.trera.api.event.LogisticsEventBus;
import com.transitera.trera.api.network.LogisticsNetworkApi;
import com.transitera.trera.api.remote.RemoteStationRegistry;
import com.transitera.trera.api.routing.FreightCostPipeline;
import com.transitera.trera.api.routing.NavigableFluidRegistry;
import com.transitera.trera.api.routing.RoutePlannerRegistry;
import com.transitera.trera.api.routing.TrafficPolicyRegistry;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Registration context supplied to {@link TransiteraExtensionProvider#register(TransiteraExtensionContext)},
 * exposing all four layers of Transitera's autonomous logistics API.
 */
public interface TransiteraExtensionContext {

    /** Shared global context delegating to {@link TransiteraApi}'s singleton registries. */
    TransiteraExtensionContext GLOBAL = new GlobalContext();

    /** @return vehicle specification registry */
    VehicleSpecRegistry vehicles();

    /** @return station type specification registry */
    StationTypeRegistry stationTypes();

    /** @return RF / quantum chip registry */
    RfChipRegistry rfChips();

    /** @return machine upgrade registry */
    LogisticsUpgradeRegistry upgrades();

    /** @return disposable battery fuel registry */
    BatteryFuelRegistry batteryFuels();

    /** @return two-phase logistics lifecycle event bus */
    LogisticsEventBus events();

    /** @return composable freight cost modifier pipeline */
    FreightCostPipeline costPipeline();

    /** @return navigable waterway fluid registry */
    NavigableFluidRegistry navigableFluids();

    /** @return custom route planner and airspace no-fly zone registry */
    RoutePlannerRegistry routes();

    /** @return traffic collision/priority policy registry */
    TrafficPolicyRegistry traffic();

    /** @return open remote station adapter and target registry */
    RemoteStationRegistry remoteStations();

    /** @return cross-dimension autonomous logistics network API */
    LogisticsNetworkApi network();

    /** @return active runtime {@link LogisticsConfig} */
    LogisticsConfig config();

    /**
     * Subscribes a lifecycle listener at default priority {@code 0}. When called on the context
     * supplied to a {@link TransiteraExtensionProvider}, subscriptions are automatically tracked
     * and cleanly unsubscribed prior to {@link TransiteraExtensions#reloadAll()} re-application.
     */
    default <T extends LogisticsEvent> LogisticsEventBus.Subscription subscribe(
            Class<T> eventType,
            Consumer<T> listener
    ) {
        return subscribe(eventType, 0, listener);
    }

    /**
     * Subscribes a lifecycle listener at {@code priority} (lower values run earlier). When called
     * on the context supplied to a {@link TransiteraExtensionProvider}, subscriptions are tracked
     * for reload-safe cleanup.
     */
    default <T extends LogisticsEvent> LogisticsEventBus.Subscription subscribe(
            Class<T> eventType,
            int priority,
            Consumer<T> listener
    ) {
        return events().subscribe(eventType, priority, listener);
    }

    /**
     * Package-private helper creating a subscription-tracking context delegating to {@link #GLOBAL}.
     */
    static TransiteraExtensionContext trackingSubscriptions(
            List<LogisticsEventBus.Subscription> sink
    ) {
        Objects.requireNonNull(sink, "sink");
        return new TrackingContext(GLOBAL, sink);
    }

    final class GlobalContext implements TransiteraExtensionContext {
        @Override
        public VehicleSpecRegistry vehicles() {
            return TransiteraApi.vehicles();
        }

        @Override
        public StationTypeRegistry stationTypes() {
            return TransiteraApi.stationTypes();
        }

        @Override
        public RfChipRegistry rfChips() {
            return TransiteraApi.rfChips();
        }

        @Override
        public LogisticsUpgradeRegistry upgrades() {
            return TransiteraApi.upgrades();
        }

        @Override
        public BatteryFuelRegistry batteryFuels() {
            return TransiteraApi.batteryFuels();
        }

        @Override
        public LogisticsEventBus events() {
            return TransiteraApi.events();
        }

        @Override
        public FreightCostPipeline costPipeline() {
            return TransiteraApi.costPipeline();
        }

        @Override
        public NavigableFluidRegistry navigableFluids() {
            return TransiteraApi.navigableFluids();
        }

        @Override
        public RoutePlannerRegistry routes() {
            return TransiteraApi.routes();
        }

        @Override
        public TrafficPolicyRegistry traffic() {
            return TransiteraApi.traffic();
        }

        @Override
        public RemoteStationRegistry remoteStations() {
            return TransiteraApi.remoteStations();
        }

        @Override
        public LogisticsNetworkApi network() {
            return TransiteraApi.network();
        }

        @Override
        public LogisticsConfig config() {
            return TransiteraApi.config();
        }
    }

    final class TrackingContext implements TransiteraExtensionContext {
        private final TransiteraExtensionContext delegate;
        private final List<LogisticsEventBus.Subscription> subscriptions;

        private TrackingContext(
                TransiteraExtensionContext delegate,
                List<LogisticsEventBus.Subscription> subscriptions
        ) {
            this.delegate = delegate;
            this.subscriptions = subscriptions;
        }

        @Override
        public VehicleSpecRegistry vehicles() {
            return delegate.vehicles();
        }

        @Override
        public StationTypeRegistry stationTypes() {
            return delegate.stationTypes();
        }

        @Override
        public RfChipRegistry rfChips() {
            return delegate.rfChips();
        }

        @Override
        public LogisticsUpgradeRegistry upgrades() {
            return delegate.upgrades();
        }

        @Override
        public BatteryFuelRegistry batteryFuels() {
            return delegate.batteryFuels();
        }

        @Override
        public LogisticsEventBus events() {
            return delegate.events();
        }

        @Override
        public FreightCostPipeline costPipeline() {
            return delegate.costPipeline();
        }

        @Override
        public NavigableFluidRegistry navigableFluids() {
            return delegate.navigableFluids();
        }

        @Override
        public RoutePlannerRegistry routes() {
            return delegate.routes();
        }

        @Override
        public TrafficPolicyRegistry traffic() {
            return delegate.traffic();
        }

        @Override
        public RemoteStationRegistry remoteStations() {
            return delegate.remoteStations();
        }

        @Override
        public LogisticsNetworkApi network() {
            return delegate.network();
        }

        @Override
        public LogisticsConfig config() {
            return delegate.config();
        }

        @Override
        public <T extends LogisticsEvent> LogisticsEventBus.Subscription subscribe(
                Class<T> eventType,
                int priority,
                Consumer<T> listener
        ) {
            LogisticsEventBus.Subscription sub = delegate.events().subscribe(eventType, priority, listener);
            synchronized (subscriptions) {
                subscriptions.add(sub);
            }
            return sub;
        }
    }
}
