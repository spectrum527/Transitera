package com.transitera.trera.qa;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Live dedicated-server & physical-client QA harness mod ({@code trera_qa}) supporting:
 * <ul>
 *   <li>{@code trera.qa.mode=flat}: 7-suite flat-world E2E + cold-restart persistence verification</li>
 *   <li>{@code trera.qa.mode=field}: natural-seed automated Machinera mining + Transitera transport + Machinera refining factory</li>
 *   <li>{@code trera.qa.mode=field_live}: persistent natural-world server for live graphical client-server testing</li>
 *   <li>{@code trera.qa.clientDriver=true}: physical graphical client QA driver & screenshot probe</li>
 * </ul>
 */
@Mod("trera_qa")
public final class TreraQaHarness {

    private static final Logger LOGGER = LoggerFactory.getLogger(TreraQaHarness.class);

    private final String mode = System.getProperty("trera.qa.mode", "flat");
    private final String phase = System.getProperty("trera.qa.phase", "write");
    private final QaChecks checks = new QaChecks();

    private final Suite1RegistryPower suite1 = new Suite1RegistryPower();
    private final Suite2Waterway suite2 = new Suite2Waterway();
    private final Suite3Airway suite3 = new Suite3Airway();
    private final Suite4UnloadedTransit suite4 = new Suite4UnloadedTransit();
    private final Suite5ChunkLoader suite5 = new Suite5ChunkLoader();
    private final Suite6CollisionAvoidance suite6 = new Suite6CollisionAvoidance();
    private final Suite8TwoZoneAndVehicleFix suite8 = new Suite8TwoZoneAndVehicleFix();
    private final Suite9RemoteTerminal suite9 = new Suite9RemoteTerminal();
    private final Suite7Persistence suite7 = new Suite7Persistence();
    private final FieldTestRunner fieldRunner = new FieldTestRunner();
    private final FieldLiveServer fieldLiveServer = new FieldLiveServer();

    private int activeSuite = 1;
    private int ticks = 0;
    private boolean finished = false;

    public TreraQaHarness(IEventBus modBus, Dist side) {
        if (side == Dist.CLIENT) {
            ClientEntry.install();
        }
        if ("client_only".equals(mode)) {
            return;
        }
        if ("field_live".equals(mode)) {
            fieldLiveServer.install();
        }
        NeoForge.EVENT_BUS.addListener(ServerStartedEvent.class, this::onServerStarted);
        NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, this::onServerTick);
    }

    private static final class ClientEntry {
        private static void install() {
            FieldClientDriver.install();
        }
    }

    private void onServerStarted(ServerStartedEvent event) {
        MinecraftServer server = event.getServer();
        ServerLevel level = server.overworld();
        checks.putMeta("mcVersion", System.getProperty("trera.qa.mcVersion", "unknown"));
        checks.putMeta("mode", mode);
        try {
            if ("field_live".equals(mode)) {
                fieldLiveServer.onServerStarted(server, checks);
                return;
            }
            if ("field".equals(mode)) {
                fieldRunner.setup(level, checks);
                server.tickRateManager().requestGameToSprint(8_000);
                return;
            }
            if ("read".equals(phase)) {
                verifyProductionJarsOnRead();
                suite7.startRead(level, checks);
                server.tickRateManager().requestGameToSprint(2_000);
            } else {
                // Force-load local test area chunks cx=0..3, cz=0..3 for Suites 1-3
                QaChecks.setChunkRangeForced(level, 0, 3, 0, 3, true);
                // Generate the Nether flight column before the accelerated cold-restart suite.
                QaChecks.setChunkRangeForced(server.getLevel(net.minecraft.world.level.Level.NETHER), 0, 0, -3, -3, true);
                suite1.setup(level, checks);
                server.tickRateManager().requestGameToSprint(7_000);
            }
        } catch (Throwable t) {
            complete(server, t);
        }
    }

    private void verifyProductionJarsOnRead() throws IOException {
        Path treraJar = ModList.get().getModContainerById("trera").orElseThrow()
                .getModInfo().getOwningFile().getFile().getFilePath();
        Path mheraJar = ModList.get().getModContainerById("mhera").orElseThrow()
                .getModInfo().getOwningFile().getFile().getFilePath();
        String expectedTrera = System.getProperty("trera.qa.expectedTreraJar", treraJar.getFileName().toString());
        String expectedMhera = System.getProperty("trera.qa.expectedMheraJar", mheraJar.getFileName().toString());
        checks.putMeta("treraArtifact", treraJar.getFileName().toString());
        checks.putMeta("mheraArtifact", mheraJar.getFileName().toString());
        checks.check("read.jar.trera_loaded_from_mods",
                Files.isSameFile(treraJar, Path.of("mods", expectedTrera)), treraJar.getFileName().toString());
        checks.check("read.jar.mhera_loaded_from_mods",
                Files.isSameFile(mheraJar, Path.of("mods", expectedMhera)), mheraJar.getFileName().toString());
    }

    private void onServerTick(ServerTickEvent.Post event) {
        if (finished) {
            return;
        }
        MinecraftServer server = event.getServer();
        ServerLevel level = server.overworld();
        ticks++;
        try {
            if ("field_live".equals(mode)) {
                fieldLiveServer.onServerTick(server);
                return;
            }
            if ("field".equals(mode)) {
                if (fieldRunner.tick(level, ticks, checks)) {
                    checks.check("field.world_saved", server.saveEverything(false, true, true));
                    complete(server, null);
                }
                return;
            }
            if ("read".equals(phase)) {
                if (suite7.tickRead(level, ticks, checks)) {
                    checks.check("read.world_saved", server.saveEverything(false, true, true));
                    complete(server, null);
                }
                return;
            }

            if (ticks > 6_500) {
                throw new AssertionError("Global QA write-phase tick budget exceeded at suite " + activeSuite);
            }

            // Wait for async entity-section loading on forced Suite 2 chunks before spawning boats
            if (activeSuite == 2
                    && (!com.transitera.trera.platform.TreraNative.isChunkEntityTicking(level, 0, 1)
                            || !com.transitera.trera.platform.TreraNative.isChunkEntityTicking(level, 2, 1))) {
                return;
            }

            boolean suiteDone = switch (activeSuite) {
                case 1 -> suite1.tick(level, ticks, checks);
                case 2 -> suite2.tick(level, ticks, checks);
                case 3 -> suite3.tick(level, ticks, checks);
                case 4 -> suite4.tick(level, ticks, checks);
                case 5 -> suite5.tick(level, ticks, checks);
                case 6 -> suite6.tick(level, ticks, checks);
                case 7 -> suite8.tick(level, ticks, checks);
                case 8 -> suite9.tick(level, ticks, checks);
                case 9 -> suite7.tickWrite(level, ticks, checks);
                default -> true;
            };

            if (suiteDone) {
                LOGGER.info("[trera-qa] Completed Suite {} at tick {}", activeSuite, ticks);
                activeSuite++;
                if (activeSuite > 9) {
                    checks.check("write.world_saved", server.saveEverything(false, true, true));
                    complete(server, null);
                }
            }
        } catch (Throwable t) {
            complete(server, t);
        }
    }

    private void complete(MinecraftServer server, Throwable failure) {
        if (finished) {
            return;
        }
        finished = true;
        if (failure != null) {
            LOGGER.error("[trera-qa] Suite failed in phase {} at tick {}: {}", phase, ticks, failure.toString(), failure);
        } else {
            LOGGER.info("[trera-qa] Phase {} PASSED all {} checks in {} ticks", phase, checks.passedCount(), ticks);
        }
        try {
            checks.writeReports(phase, ticks, failure);
        } catch (IOException e) {
            LOGGER.error("[trera-qa] Failed writing QA reports", e);
        } finally {
            server.halt(false);
        }
    }
}
