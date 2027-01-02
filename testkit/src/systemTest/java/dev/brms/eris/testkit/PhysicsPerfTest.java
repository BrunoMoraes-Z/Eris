// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * ADR-071 choice 4: redstone clocks and flowing water with no {@code BlockPhysicsEvent} listener,
 * an empty one and the real WorldGuard 7.0.12, on Paper build 133 and on Eris. Reported, not
 * asserted: the lines carry the main thread's allocation and CPU time per window of 200 ticks.
 */
@Tag("perf")
class PhysicsPerfTest {

    private static FixtureScript script(String mode) {
        FixtureScript.Builder script =
                FixtureScript.named("physload-" + mode)
                        .plugin(TestEnvironment.physicsLoadPlugin())
                        .file("plugins/PhysLoad/mode.txt", mode);
        if (mode.equals("worldguard")) {
            script.plugin(TestEnvironment.worldEditPlugin())
                    .plugin(TestEnvironment.worldGuardPlugin())
                    .file("plugins/WorldEdit/config.yml", WorldEditDifferentialTest.OPT_IN);
        }
        script.awaitConsole("built", "load: built .*")
                .awaitConsole("warming", "load: warming .*")
                .awaitConsole("warmed", "load: warmed .*");
        for (int window = 1; window <= 5; window++) {
            script.awaitConsole("window " + window, "load: window " + window + " .*");
        }
        return script.stop().build();
    }

    /**
     * {@code -Deris.physics.modes}, {@code .targets} and {@code .runs} narrow and repeat the
     * measurement; the target {@code BEFORE} is Eris from the jar {@code -Deris.physics.before}, to
     * compare two builds in one run; {@code -Deris.physics.jfr=<directory>} records each server with JFR while its
     * windows are measured.
     */
    @Test
    void redstoneAndWater() throws Exception {
        String modes = System.getProperty("eris.physics.modes", "none,empty,worldguard");
        String targets = System.getProperty("eris.physics.targets", "PAPER,ERIS");
        String jfr = System.getProperty("eris.physics.jfr");
        int runs = Integer.getInteger("eris.physics.runs", 1);
        List<String> report = new ArrayList<>();
        for (int run = 1; run <= runs; run++) {
            for (String mode : modes.split(",")) {
                for (String name : targets.split(",")) {
                    boolean before = name.equals("BEFORE");
                    DifferentialRun.Target target =
                            DifferentialRun.Target.valueOf(before ? "ERIS" : name);
                    String current = System.getProperty("eris.test.jar");
                    if (before) {
                        System.setProperty(
                                "eris.test.jar", System.getProperty("eris.physics.before"));
                    }
                    List<String> jvm =
                            jfr == null
                                    ? List.of()
                                    : List.of(
                                            "-XX:StartFlightRecording=delay=80s,duration=45s,"
                                                    + "settings=profile,filename="
                                                    + jfr
                                                    + "/"
                                                    + mode
                                                    + "-"
                                                    + name
                                                    + ".jfr");
                    DifferentialRun.Observed side;
                    try {
                        side = DifferentialRun.run(script(mode), target, jvm);
                    } finally {
                        System.setProperty("eris.test.jar", current);
                    }
                    List<String> results =
                            side.observations().stream()
                                    .map(DifferentialRun.Observation::text)
                                    .filter(text -> text.contains("load: window"))
                                    .toList();
                    assertThat(results).as("%s on %s: %s", mode, target, side).isNotEmpty();
                    String prefix = name + " run=" + run + " ";
                    results.forEach(line -> report.add(prefix + line));
                }
            }
        }
        report.forEach(line -> System.out.println("ERIS-LOAD " + line));
    }
}
