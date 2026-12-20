// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Behaviour every {@link PatchOnlyRunner} must have; run against the fake and the real one. */
abstract class PatchOnlyRunnerContract {

    static final byte[] TINY = "tiny\t2\t0\tmojang+yarn\tspigot\n".getBytes(StandardCharsets.UTF_8);

    @TempDir Path tmp;

    abstract PatchOnlyRunner runner(boolean succeeds);

    abstract Path launcher(boolean succeeds) throws IOException;

    @Test
    void aSuccessfulRunLeavesThePatchedJarInTheWorkDirectoryAndALog() throws IOException {
        Path work = Files.createDirectories(tmp.resolve("work"));
        Path log = work.resolve("paperclip.log");

        runner(true).run(launcher(true), work, log);

        assertThat(work.resolve("versions").resolve(TestJars.PATCHED_JAR_PATH)).isRegularFile();
        assertThat(log).isRegularFile();
    }

    @Test
    void aFailingRunIsReportedAsAnIoException() throws IOException {
        Path work = Files.createDirectories(tmp.resolve("work"));
        Path launcher = launcher(false);
        PatchOnlyRunner runner = runner(false);

        assertThatThrownBy(() -> runner.run(launcher, work, work.resolve("paperclip.log")))
                .isInstanceOf(IOException.class);
    }
}
