// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * What happens to a plugin's async tasks when the server stops. Paper ({@code
 * CraftServer#waitForAsyncTasksShutdown}, after the plugins are disabled) never interrupts them,
 * waits up to five seconds, and names the plugins whose tasks are still running; its scheduler has
 * as many threads as tasks. A task that is interrupted or never started is a lost save.
 */
class AsyncShutdownDifferentialTest {

    private static final String NAG =
            "Nag author\\(s\\): '\\[eris\\]' of 'AsyncTail[^']*' about the following: This plugin is"
                    + " not properly shutting down its async tasks when it is being shut down\\.";

    private static FixtureScript.Builder script(String name, String argument) {
        return FixtureScript.named(name)
                .plugin(TestEnvironment.asyncTailPlugin())
                .console("asynctail " + argument, "asynctail: armed")
                .stop();
    }

    @Test
    void tasksRunningAtStopFinishOnPaperAndOnEris() throws Exception {
        Result result =
                DifferentialRun.both(
                        script("async-tail", "short")
                                // Only Eris has a plugin layer the JVM's own lookup cannot see.
                                .prepare((target, directory) -> {
                                    if (target == DifferentialRun.Target.ERIS) {
                                        Path marker =
                                                directory.resolve(
                                                        "plugins/AsyncTail/jdbc-used-before");
                                        Files.createDirectories(marker.getParent());
                                        Files.createFile(marker);
                                    }
                                })
                                .awaitFile("plugins/AsyncTail/written.txt", "written=200;")
                                .awaitFile("plugins/AsyncTail/jdbc-disable.txt", "jdbc-disable=.*")
                                .awaitFile("plugins/AsyncTail/jdbc-async.txt", "jdbc-async=.*")
                                .build());
        System.out.println(result.markdown());

        result.requireMatch();
        assertThat(result.eris().observations())
                .extracting(DifferentialRun.Observation::text)
                .contains(
                        "file plugins/AsyncTail/jdbc-disable.txt: jdbc-disable=ok;",
                        "file plugins/AsyncTail/jdbc-async.txt: jdbc-async=ok;");
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
    }

    /**
     * The task connects eight seconds after the plugins were disabled, three after the server gave
     * up on it: the drivers must still be there, as Paper never removes them.
     */
    @Test
    void aTaskOutlivingTheWaitStillOpensAConnectionOnBoth() throws Exception {
        DifferentialRun.Result result =
                DifferentialRun.both(
                        script("async-tail-late", "late")
                                .prepare((target, directory) -> {
                                    if (target == DifferentialRun.Target.ERIS) {
                                        Path marker =
                                                directory.resolve(
                                                        "plugins/AsyncTail/jdbc-used-before");
                                        Files.createDirectories(marker.getParent());
                                        Files.createFile(marker);
                                    }
                                })
                                .awaitFile("plugins/AsyncTail/jdbc-late.txt", "jdbc-late=.*")
                                .build());
        System.out.println(result.markdown());

        result.requireMatch();
        assertThat(result.eris().observations())
                .extracting(DifferentialRun.Observation::text)
                .contains("file plugins/AsyncTail/jdbc-late.txt: jdbc-late=ok;");
        for (String side : List.of("paper", "eris")) {
            assertThat(output("async-tail-late", side))
                    .as(side)
                    .anyMatch(line -> line.matches(".*" + NAG + ".*"));
        }
    }

    @Test
    void aTaskOutlivingTheWaitIsNamedAndNotInterruptedOnBoth() throws Exception {
        Result result = DifferentialRun.both(script("async-tail-long", "long").build());
        System.out.println(result.markdown());

        result.requireMatch();
        for (String side : List.of("paper", "eris")) {
            List<String> output = output("async-tail-long", side);
            assertThat(output).as(side).anyMatch(line -> line.matches(".*" + NAG + ".*"));
            assertThat(output).as(side).noneMatch(line -> line.contains("InterruptedException"));
        }
    }

    @Test
    void aTaskOfTheAsyncSchedulerIsNeitherWaitedForNorNamedOnBoth() throws Exception {
        Result result = DifferentialRun.both(script("async-tail-detached", "detached").build());
        System.out.println(result.markdown());

        result.requireMatch();
        for (String side : List.of("paper", "eris")) {
            List<String> output = output("async-tail-detached", side);
            assertThat(output).as(side).noneMatch(line -> line.contains("Nag author"));
            assertThat(output).as(side).noneMatch(line -> line.contains("InterruptedException"));
        }
    }

    private static List<String> output(String script, String side) throws IOException {
        return QuietLog.output(
                java.nio.file.Path.of(
                        System.getProperty("eris.test.work"),
                        "servers",
                        "diff-" + script + "-" + side));
    }
}
