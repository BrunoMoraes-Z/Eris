// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;

/** The real runner, driving a fake launcher jar in a real child process. */
class ProcessPatchOnlyRunnerTest extends PatchOnlyRunnerContract {

    @Override
    PatchOnlyRunner runner(boolean succeeds) {
        return new ProcessPatchOnlyRunner();
    }

    @Override
    Path launcher(boolean succeeds) throws IOException {
        return TestJars.fakeLauncher(tmp, succeeds ? "ok" : "bad", TINY, succeeds ? 0 : 1, false);
    }

    @Test
    void passesThePatchOnlyPropertyAndRunsInTheWorkDirectory() throws IOException {
        Path work = Files.createDirectories(tmp.resolve("work"));
        Path log = work.resolve("paperclip.log");

        runner(true).run(launcher(true), work, log);

        assertThat(Files.readString(log)).contains("cwd=").contains("work");
        assertThat(work.resolve("versions/x/paper-x.jar")).isRegularFile();
    }

    @Test
    void aNonZeroExitCarriesTheLogTail() throws IOException {
        Path work = Files.createDirectories(tmp.resolve("work"));
        Path launcher = launcher(false);

        assertThatThrownBy(() -> runner(false).run(launcher, work, work.resolve("p.log")))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("exited with code 1")
                .hasMessageContaining("cwd=");
    }

    @Test
    void aHungLauncherIsKilledAfterTheTimeout() throws IOException {
        Path work = Files.createDirectories(tmp.resolve("work"));
        Path launcher = TestJars.fakeLauncher(tmp, "hang", TINY, 0, true);
        ProcessPatchOnlyRunner impatient =
                new ProcessPatchOnlyRunner(
                        ProcessInstallerRunner.currentJava(), Duration.ofSeconds(2));
        long start = System.nanoTime();

        assertThatThrownBy(() -> impatient.run(launcher, work, work.resolve("p.log")))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("did not finish");

        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(30));
        // Windows releases a killed process's file handles shortly after the process ends; the
        // runner's caller deletes its work directory the same way, so wait until it can.
        assertThat(deletableWithin(work.resolve("p.log"), Duration.ofSeconds(15))).isTrue();
        assertThat(deletableWithin(launcher, Duration.ofSeconds(15))).isTrue();
    }

    private static boolean deletableWithin(Path file, Duration limit) {
        long deadline = System.nanoTime() + limit.toNanos();
        while (true) {
            try {
                Files.deleteIfExists(file);
                return true;
            } catch (IOException e) {
                if (System.nanoTime() > deadline) {
                    return false;
                }
                try {
                    Thread.sleep(100);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
        }
    }
}
