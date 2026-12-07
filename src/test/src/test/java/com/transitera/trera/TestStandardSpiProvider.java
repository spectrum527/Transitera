package com.transitera.trera;

import com.transitera.trera.api.TransiteraExtensionContext;
import com.transitera.trera.api.TransiteraExtensionProvider;
import com.transitera.trera.api.catalog.RfChipSpec;
import com.transitera.trera.api.catalog.StationTypeSpec;

import java.util.Set;

/**
 * Standard-priority (priority 50) SPI test provider discovered via {@link java.util.ServiceLoader},
 * running after {@link TestHighPrioritySpiProvider} to verify deterministic priority sorting.
 */
public final class TestStandardSpiProvider implements TransiteraExtensionProvider {

    static final String PROVIDER_ID = "test:spi_standard";

    @Override
    public String providerId() {
        return PROVIDER_ID;
    }

    @Override
    public int priority() {
        return 50;
    }

    @Override
    public void register(TransiteraExtensionContext context) {
        TestHighPrioritySpiProvider.INVOCATION_LOG.add(PROVIDER_ID);
        // Runs after priority 10 provider, so it upgrades the shared SPI chip to 4096m
        context.rfChips().register(RfChipSpec.builder(
                        TestHighPrioritySpiProvider.SHARED_CHIP_ID,
                        TestHighPrioritySpiProvider.SHARED_CHIP_ID)
                .tierIndex(4)
                .maxRange(4096)
                .energyCostMultiplier(0.85)
                .build());
        context.stationTypes().register(StationTypeSpec.builder("test:sky_depot", "test:sky_depot")
                .displayTypeId("block.test.sky_depot")
                .maxBays(12)
                .supportedVehicleIds(Set.of("test:spi_courier"))
                .waterBerthRequired(false)
                .build());
    }
}
