// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Observed;
import dev.brms.eris.testkit.DifferentialRun.Target;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * FastAsyncWorldEdit 2.16.3 (the Paper-mapped jar), used as a black box. FAWE has no generic
 * Bukkit-API path: its editing pipeline reads chunks through the NMS adapter, and its {@code
 * onLoad} refuses a Paper-mapped jar on a server where neither {@code
 * io.papermc.paper.configuration.Configuration} nor {@code com.destroystokyo.paper.PaperConfig}
 * exists. The test therefore does not compare edits. It pins the clean refusal on Eris: FAWE is
 * isolated and disabled with its own message, the other plugin enables and works, a player joins,
 * the server stops with exit code 0, and nothing crashes. On Paper the same jars enable FAWE. The
 * decision not to work around this (no NMS, ADR-004) and the call-site list for track N2 are in
 * docs/PLUGIN-ROADMAP.md.
 */
class FastAsyncWorldEditDifferentialTest {

    static final FixtureScript REFUSAL =
            FixtureScript.named("fawe-clean-refusal")
                    .plugin(TestEnvironment.fastAsyncWorldEditPlugin())
                    .plugin(TestEnvironment.helloPlugin())
                    .awaitConsole("other plugin enabled", "hello: enabled")
                    .awaitConsole("other plugin scheduled task", "hello: scheduled task ran")
                    .joinAndStay("ErisBot", java.time.Duration.ofSeconds(60), "Welcome, ErisBot!")
                    .stop()
                    .build();

    @Test
    void fawEnablesOnPaperAndIsRefusedCleanlyOnEris() throws Exception {
        // Paper with FAWE sometimes does not finish its shutdown hook (the main thread waits on
        // Paper's ServerShutdownThread, which waits on log4j's async appender; seen in 1 of 3
        // runs, a Paper-side hang that Eris does not share). The harness kills it after its stop
        // timeout; what this test needs from Paper is in the log, so that one failure is tolerated.
        Observed paper = null;
        try {
            paper = DifferentialRun.run(REFUSAL, Target.PAPER);
        } catch (IllegalStateException e) {
            assertThat(e.getMessage()).contains("did not stop within");
        }
        Observed eris = DifferentialRun.run(REFUSAL, Target.ERIS);

        // The script's own steps happen on both servers: the other plugin and the player are
        // unaffected by FAWE, and the server stops normally.
        if (paper != null) {
            assertThat(paper.observations())
                    .allMatch(o -> o.status() == DifferentialRun.Status.OBSERVED);
            assertThat(paper.exitCode()).isZero();
        }
        assertThat(eris.observations())
                .allMatch(o -> o.status() == DifferentialRun.Status.OBSERVED);
        assertThat(eris.exitCode()).isZero();

        String paperLog = log("diff-fawe-clean-refusal-paper");
        assertThat(paperLog).contains("Enabling FastAsyncWorldEdit v2.16.3");
        assertThat(paperLog).doesNotContain("Paper FAWE jar on a Spigot server");

        String erisLog = log("diff-fawe-clean-refusal-eris");
        // FAWE's own message, from WorldEditPlugin#onLoad, reaches the console.
        assertThat(erisLog)
                .contains("Plugin FastAsyncWorldEdit threw while handling onLoad; isolated");
        assertThat(erisLog)
                .contains("You are attempting to run the Paper FAWE jar on a Spigot server.");
        assertThat(erisLog).contains("Plugin FastAsyncWorldEdit failed: onLoad threw");
        assertThat(erisLog).contains("Eris enabled 1 of 2 plugin(s)");
        assertThat(erisLog).doesNotContain("Enabling FastAsyncWorldEdit");
        // Nothing beyond that one isolated plugin failure: no crash report, no other plugin error.
        assertThat(erisLog).doesNotContain("Crash report").doesNotContain("Exception in thread");
        assertThat(erisLog).doesNotContain("Plugin Hello");
        // The refusal is all that Eris logs as a problem.
        assertThat(
                        QuietLog.ofErisRun(
                                "fawe-clean-refusal",
                                List.of(
                                        QuietLog.Expected.thrown(
                                                "FAWE's own refusal in onLoad",
                                                1,
                                                1,
                                                "Plugin FastAsyncWorldEdit threw while handling"
                                                        + " onLoad",
                                                "java.lang.IllegalStateException"),
                                        QuietLog.Expected.line(
                                                "Eris saying that it isolated the plugin",
                                                1,
                                                "Plugin FastAsyncWorldEdit failed: onLoad threw"))))
                .as("Eris log")
                .isEmpty();
    }

    private static String log(String server) throws java.io.IOException {
        Path file =
                TestEnvironment.workRoot()
                        .resolve("servers")
                        .resolve(server)
                        .resolve("logs/latest.log");
        return Files.readString(file);
    }
}
