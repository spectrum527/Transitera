package com.transitera.trera;

import com.transitera.trera.core.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Native FE regression coverage, including odd-sized requests and transactional input. */
class EnergyUnitsTest {
    @Test
    void communicationEquipmentUsesNativeRatesAndBalances() {
        assertEquals(16_000, LogisticsConstants.COMM_BASE_CAPACITY_FE);
        assertEquals(128, LogisticsConstants.COMM_BASE_INPUT_FE_PER_TICK);
        assertEquals(8, LogisticsConstants.COMM_BASE_STANDBY_FE_PER_TICK);
        assertEquals(40_000, LogisticsConstants.TERMINAL_CAPACITY_FE);
        assertEquals(128, LogisticsConstants.TERMINAL_INPUT_FE_PER_TICK);
        assertEquals(400, LogisticsConstants.TERMINAL_DISPATCH_COST_FE);
    }

    @Test
    void oldPlatformQueriesSaturateWithoutChangingTheLedger() {
        assertEquals(0, EnergyUnits.display(-1));
        assertEquals(0, EnergyUnits.display(0));
        assertEquals(1, EnergyUnits.display(1));
        assertEquals(3, EnergyUnits.display(3));
        assertEquals(Integer.MAX_VALUE, EnergyUnits.display(Long.MAX_VALUE));
    }

    @Test
    void configurationRoundingCannotWrapOrAcceptInvalidEnergy() {
        assertEquals(0L, EnergyUnits.wholeFe(0));
        assertEquals(1L, EnergyUnits.wholeFe(0.25));
        assertEquals(4L, EnergyUnits.wholeFe(4.0));
        assertEquals(5L, EnergyUnits.wholeFe(4.1));
        for (double bad : new double[] {-1, Double.NaN, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY, 0x1p63}) {
            assertThrows(IllegalArgumentException.class, () -> EnergyUnits.wholeFe(bad));
            assertThrows(IllegalArgumentException.class, () -> new EnergyCost(bad, 1));
        }
    }

    @Test
    void highPowerBoundariesNeverTruncateToNegativeInt() {
        assertEquals(3, EnergyUnits.accepted(Long.MAX_VALUE - 3, Long.MAX_VALUE, 128, 128));
        assertEquals(Integer.MAX_VALUE, EnergyUnits.accepted(0, Long.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE));
    }

    @Test
    void aggregateRateSimulationAndRollbackIncludeAllFaces() {
        long[] balance = {0};
        FeInput input = new FeInput(() -> balance[0], n -> balance[0] = n, () -> 16_000, () -> 128);
        FeInput.State root = input.snapshot();
        assertEquals(128, input.receive(1, 1000, true));
        assertEquals(root, input.snapshot());
        assertEquals(3, input.receive(1, 3, false));
        FeInput.State child = input.snapshot();
        assertEquals(125, input.receive(1, 128, false));
        assertEquals(0, input.receive(1, 128, false));
        input.restore(child);
        assertEquals(3, input.stored());
        assertEquals(125, input.receive(1, 128, false));
        input.restore(root);
        assertEquals(0, input.stored());
        assertEquals(128, input.receive(1, 128, false));
        assertEquals(128, input.receive(2, 256, false));
    }

    @Test
    void fullFeChargeCycleWithOddRequestsReachesExactCapacityWithoutLoss() {
        long stored = 0;
        for (int tick = 0; tick < 5000 && stored < 16_000; tick++) {
            int accepted = EnergyUnits.accepted(stored, 16_000, 128, 7);
            assertTrue(accepted > 0 && accepted <= 7);
            stored += accepted;
            assertTrue(stored <= 16_000);
        }
        assertEquals(16_000, stored);
        assertEquals(0, EnergyUnits.accepted(stored, 16_000, 128, 1));
    }

    @Test
    void nativeInputClampsToRoomAndRejectsNonPositiveRequests() {
        assertEquals(32, EnergyUnits.accepted(100, 16_000, 128, 32));
        assertEquals(3, EnergyUnits.accepted(15_997, 16_000, 128, 128));
        assertEquals(1, EnergyUnits.accepted(15_999, 16_000, 128, 128));
        assertEquals(0, EnergyUnits.accepted(-1, 16_000, 128, 128));
        assertEquals(0, EnergyUnits.accepted(0, 16_000, 128, 0));
        assertEquals(0, EnergyUnits.accepted(0, 16_000, 128, -1));
        assertEquals(0, EnergyUnits.accepted(0, 16_000, 0, 32));
        assertEquals(0, EnergyUnits.accepted(0, 0, 128, 32));
    }

    @Test
    void terminalDispatchRequiresTheEntireFee() {
        assertFalse(EnergyUnits.canAffordTerminalDispatch(399.9999999));
        assertTrue(EnergyUnits.canAffordTerminalDispatch(400));
        assertTrue(EnergyUnits.canAffordTerminalDispatch(40_000));
        assertEquals(39_600, EnergyUnits.deductTerminalDispatch(40_000));
        assertEquals(0, EnergyUnits.deductTerminalDispatch(400));
        for (double bad : new double[] {0, -10, 399, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertFalse(EnergyUnits.canAffordTerminalDispatch(bad));
            assertEquals(0, EnergyUnits.deductTerminalDispatch(bad));
        }
    }

    @Test
    void unpayableAndHybridPlansAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new EnergyCost(-1, 0));
        assertThrows(IllegalArgumentException.class, () -> new EnergyCost(0, -1));
        assertThrows(IllegalArgumentException.class, () -> PaymentPlan.fe(-1));
        assertThrows(IllegalArgumentException.class, () -> new PaymentPlan(PaymentPlan.PaymentSource.FE, 1, 1));
    }
}
