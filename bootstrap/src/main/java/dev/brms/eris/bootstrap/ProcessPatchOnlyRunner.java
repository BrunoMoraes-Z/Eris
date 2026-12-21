// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Real {@link PatchOnlyRunner}: {@code <current java> -Dpaperclip.patchonly=true -jar launcher} in
 * a child process, same pattern as {@link ProcessInstallerRunner}.
 */
final class ProcessPatchOnlyRunner implements PatchOnlyRunner {

    /** Measured at about 2 s; this only stops a hung child. */
    static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(180);

    private static final int TAIL_LINES = 15;

    private final Path javaExecutable;
    private final Duration timeout;

    ProcessPatchOnlyRunner() {
        this(ProcessInstallerRunner.currentJava(), DEFAULT_TIMEOUT);
    }

    ProcessPatchOnlyRunner(Path javaExecutable, Duration timeout) {
        this.javaExecutable = javaExecutable;
        this.timeout = timeout;
    }

    @Override
    public void run(Path launcherJar, Path workDir, Path log) throws IOException {
        Process process =
                new ProcessBuilder(
                                javaExecutable.toString(),
                                "-Dpaperclip.patchonly=true",
                                "-Djava.awt.headless=true",
                                "-jar",
                                launcherJar.toAbsolutePath().toString())
                        .directory(workDir.toFile())
                        .redirectErrorStream(true)
                        .redirectOutput(log.toFile())
                        .redirectInput(ProcessBuilder.Redirect.from(nullDevice()))
                        .start();
        try {
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                kill(process);
                throw new IOException(
                        "the Paper launcher did not finish within "
                                + timeout.toSeconds()
                                + " seconds and was stopped. Last output: "
                                + tail(log));
            }
            int exit = process.exitValue();
            if (exit != 0) {
                throw new IOException(
                        "the Paper launcher exited with code "
                                + exit
                                + ". Last output: "
                                + tail(log));
            }
        } catch (InterruptedException e) {
            kill(process);
            Thread.currentThread().interrupt();
            throw new IOException("interrupted while running the Paper launcher", e);
        } finally {
            if (process.isAlive()) {
                kill(process);
            }
        }
    }

    private static java.io.File nullDevice() {
        boolean windows = System.getProperty("os.name", "").toLowerCase().contains("win");
        return new java.io.File(windows ? "NUL" : "/dev/null");
    }

    private static void kill(Process process) {
        List<ProcessHandle> children = process.descendants().toList();
        children.forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
        try {
            process.waitFor(10, TimeUnit.SECONDS);
            // A killed child can outlive the parent for a moment and still hold the launcher jar
            // and the log open (Windows refuses to delete an open file), so wait for it too.
            for (ProcessHandle child : children) {
                child.onExit().get(10, TimeUnit.SECONDS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (java.util.concurrent.ExecutionException
                | java.util.concurrent.TimeoutException e) {
            // Best effort: the caller already reports the timeout.
        }
    }

    private static String tail(Path log) {
        try {
            List<String> lines = Files.readAllLines(log, StandardCharsets.UTF_8);
            return String.join(
                    " | ", lines.subList(Math.max(0, lines.size() - TAIL_LINES), lines.size()));
        } catch (IOException | RuntimeException e) {
            return "(no readable log)";
        }
    }
}
