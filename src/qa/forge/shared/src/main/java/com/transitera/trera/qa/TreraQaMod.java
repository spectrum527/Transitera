package com.transitera.trera.qa;

import com.transitera.trera.forge.ForgeCompat;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * QA & real-world field-test mod for Transitera (Forge 1.19.2 / 1.20.1).
 * Strictly isolated in {@code src/qa/forge/} and never packaged into production JARs.
 * <p>
 * Modes activated via {@code -Dtrera.qa.phase}:
 * <ul>
 *   <li>{@code write} / {@code read}: flat-world 7-scenario live-server QA suite ({@code treraQaTest})</li>
 *   <li>{@code field_server}: natural-seed automated Machinera mining &amp; refining factory + client-server orchestrator</li>
 *   <li>{@code field_client}: real Forge graphical client driver</li>
 * </ul>
 */
@Mod(TreraQaMod.MOD_ID)
public final class TreraQaMod {

    public static final String MOD_ID = "trera_qa";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public TreraQaMod() {
        TreraFieldNetwork.register();
        String phase = System.getProperty("trera.qa.phase", "").trim().toLowerCase();
        String mc = ForgeCompat.mcVersion();
        switch (phase) {
            case "write", "read" -> {
                LOGGER.info("[trera-qa] Registering Forge {} live-server QA harness (phase={})", mc, phase);
                MinecraftForge.EVENT_BUS.register(new TreraQaRunner(phase));
            }
            case "field_server" -> {
                LOGGER.info("[trera-qa] Registering Forge {} natural-world field server runner", mc);
                MinecraftForge.EVENT_BUS.register(new TreraFieldServerRunner());
            }
            case "field_client" -> {
                LOGGER.info("[trera-qa] Registering Forge {} graphical field client driver", mc);
                DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> TreraFieldClientDriver::install);
            }
            default -> LOGGER.info("[trera-qa] Idle (trera.qa.phase='{}')", phase);
        }
    }
}
