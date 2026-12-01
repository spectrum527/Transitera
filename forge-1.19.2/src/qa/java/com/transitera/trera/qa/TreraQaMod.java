package com.transitera.trera.qa;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * QA & real-world field-test mod for Transitera (Forge 1.19.2).
 * Strictly isolated in {@code src/qa/} and never packaged into {@code trera-forge-1.19.2-1.0.0.jar}.
 * <p>
 * Modes activated via {@code -Dtrera.qa.phase}:
 * <ul>
 *   <li>{@code write} / {@code read}: flat-world 7-scenario live-server QA suite ({@code runTreraQa})</li>
 *   <li>{@code field_server}: natural-seed automated Machinera mining &amp; refining factory + client-server orchestrator ({@code runFieldTest})</li>
 *   <li>{@code field_client}: real Forge 1.19.2 graphical client driver ({@code runFieldTest})</li>
 * </ul>
 */
@Mod(TreraQaMod.MOD_ID)
public final class TreraQaMod {

    public static final String MOD_ID = "trera_qa";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public TreraQaMod() {
        TreraFieldNetwork.register();
        String phase = System.getProperty("trera.qa.phase", "").trim().toLowerCase();
        switch (phase) {
            case "write", "read" -> {
                LOGGER.info("[trera-qa] Registering Forge 1.19.2 live-server QA harness (phase={})", phase);
                MinecraftForge.EVENT_BUS.register(new TreraQaRunner(phase));
            }
            case "field_server" -> {
                LOGGER.info("[trera-qa] Registering Forge 1.19.2 natural-world field server runner");
                MinecraftForge.EVENT_BUS.register(new TreraFieldServerRunner());
            }
            case "field_client" -> {
                LOGGER.info("[trera-qa] Registering Forge 1.19.2 graphical field client driver");
                DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> TreraFieldClientDriver::install);
            }
            default -> LOGGER.info("[trera-qa] Idle (trera.qa.phase='{}')", phase);
        }
    }
}
