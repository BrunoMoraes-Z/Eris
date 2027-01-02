// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * ADR-071 H1: the test pack on Eris with WorldGuard 7.0.12 and WorldEdit, idle and with the redstone
 * and water scene of {@link PhysicsPerfTest}, each against the same pack without them. Opt-in like
 * {@link TestPackPerfTest}; {@code -Deris.perf.runs} interleaved rounds (default 3). Reported, not
 * asserted. The scene runs in a world of its own, deleted afterwards, so that the pack's world never
 * holds the clocks.
 */
@Tag("perf")
class TestPackPhysicsPerfTest {

    private static final String SCENE_WORLD = "world-physics";

    private record Variant(String name, boolean worldGuard, String scene) {}

    private static final List<Variant> VARIANTS =
            List.of(
                    new Variant("idle", false, null),
                    new Variant("idle-worldguard", true, null),
                    new Variant("scene", false, "none"),
                    new Variant("scene-worldguard", true, "worldguard"));

    @Test
    void worldGuardOnTheTestPack() throws Exception {
        TestPack.root();
        int rounds = Integer.getInteger("eris.perf.runs", 3);
        TestPack.prepare(LaunchMode.ERIS);
        List<String> report = new ArrayList<>();
        for (int round = 1; round <= rounds; round++) {
            for (Variant variant : VARIANTS) {
                measure(variant, round, report);
            }
        }
        report.forEach(line -> System.out.println("ERIS-PACK-LOAD " + line));
        Files.createDirectories(TestEnvironment.reportsDir());
        Files.write(TestEnvironment.reportsDir().resolve("pack-physics.txt"), report);
    }

    private static void measure(Variant variant, int round, List<String> report) throws Exception {
        Path dir = TestPack.directory(LaunchMode.ERIS);
        String name = "physics-" + variant.name() + "-" + round;
        String prefix = variant.name() + " run=" + round + " ";
        Path mode = dir.resolve("plugins/PhysLoad/mode.txt");
        PackFixtureState.restore(dir);
        delete(dir.resolve(SCENE_WORLD));
        PackFixtureState.begin(dir);
        try {
            if (variant.worldGuard()) {
                PackFixtureState.placeJar(dir, TestEnvironment.worldEditPlugin(), "worldedit.jar");
                PackFixtureState.placeJar(dir, TestEnvironment.worldGuardPlugin(), "worldguard.jar");
                Path config = dir.resolve("plugins/WorldEdit/config.yml");
                if (!Files.exists(config)) {
                    Files.createDirectories(config.getParent());
                    Files.writeString(config, WorldEditDifferentialTest.OPT_IN);
                }
            }
            if (variant.scene() != null) {
                PackFixtureState.placeJar(dir, TestEnvironment.physicsLoadPlugin(), "physload.jar");
                Files.createDirectories(mode.getParent());
                Files.writeString(mode, variant.scene());
                Path properties = dir.resolve("server.properties");
                Files.writeString(
                        properties,
                        Files.readString(properties) + "level-name=" + SCENE_WORLD + "\n");
            }
            try (ServerProcess server =
                    ServerProcess.start(TestPack.launch(LaunchMode.ERIS, name))) {
                server.awaitDone(TestPack.READY_TIMEOUT);
                if (variant.scene() == null) {
                    Thread.sleep(Duration.ofSeconds(30).toMillis());
                } else {
                    for (int window = 1; window <= 5; window++) {
                        String wanted = "load: window " + window + " ";
                        String line =
                                server.awaitLine(
                                        0, l -> l.contains(wanted), Duration.ofMinutes(5));
                        report.add(prefix + line.substring(line.indexOf(wanted)));
                    }
                }
                List<Double> mspt = new ArrayList<>();
                for (int i = 0; i < 5; i++) {
                    mspt.add(TestPack.sample(server));
                    Thread.sleep(Duration.ofSeconds(4).toMillis());
                }
                report.add(
                        prefix
                                + String.format(
                                        Locale.ROOT, "mspt mean %.3f", Stats.of(mspt).mean()));
                assertThat(server.stop(TestPack.STOP_TIMEOUT)).as(name + " exit code").isZero();
            }
        } finally {
            Files.deleteIfExists(mode);
            TestPack.configure(dir);
            PackFixtureState.restore(dir);
            delete(dir.resolve(SCENE_WORLD));
        }
    }

    private static void delete(Path directory) throws IOException {
        if (!Files.exists(directory)) {
            return;
        }
        try (Stream<Path> files = Files.walk(directory)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(file);
            }
        }
    }
}
