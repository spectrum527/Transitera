package com.transitera.trera;

import com.transitera.trera.api.TransiteraExtensionContext;
import com.transitera.trera.api.TransiteraExtensionProvider;
import com.transitera.trera.api.catalog.RfChipSpec;
import com.transitera.trera.api.catalog.VehicleSpec;
import com.transitera.trera.api.event.DispatchEvent;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * High-priority (priority 10) SPI test provider discovered via {@link java.util.ServiceLoader}.
 */
public final class TestHighPrioritySpiProvider implements TransiteraExtensionProvider {

    static final String PROVIDER_ID = "test:spi_high_priority";
    static final String SHARED_CHIP_ID = "test:spi_shared_chip";
    static final List<String> INVOCATION_LOG = new CopyOnWriteArrayList<>();
    static final AtomicInteger DISPATCH_PRE_CALLS = new AtomicInteger();

    static void resetLog() {
        INVOCATION_LOG.clear();
        DISPATCH_PRE_CALLS.set(0);
    }

    @Override
    public String providerId() {
        return PROVIDER_ID;
    }

    @Override
    public int priority() {
        return 10;
    }

    @Override
    public void register(TransiteraExtensionContext context) {
        INVOCATION_LOG.add(PROVIDER_ID);
        context.rfChips().register(RfChipSpec.builder(SHARED_CHIP_ID, SHARED_CHIP_ID)
                .tierIndex(4)
                .maxRange(2048)
                .energyCostMultiplier(0.95)
                .build());
        context.vehicles().register(VehicleSpec.builder("test:spi_courier", "test:spi_courier", "trera:cargo_station")
                .cargoSlots(18)
                .baseSpeed(1.10)
                .energyMultiplier(0.9)
                .airborne(true)
                .build());
        context.subscribe(DispatchEvent.Pre.class, event -> DISPATCH_PRE_CALLS.incrementAndGet());
    }
}
