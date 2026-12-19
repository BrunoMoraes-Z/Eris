// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import dev.brms.eris.bootstrap.core.ErisException;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Real {@link InstallerRunner}: {@code <current java> -jar installer --installServer .} in a
 * short-lived child process (ADR-002: the installer calls {@code System.exit} on failure).
 */
public final class ProcessInstallerRunner implements InstallerRunner {

    private static final int TAIL_LINES = 15;

    /** The real installer takes a minute or two; this only stops a hung child. */
    static final Duration DEFAULT_TIMEOUT = Duration.ofMinutes(15);

    private final Path javaExecutable;
    private final Duration timeout;

    /** Uses the Java that runs the bootstrap. */
    public ProcessInstallerRunner() {
        this(currentJava(), DEFAULT_TIMEOUT);
    }

    ProcessInstallerRunner(Path javaExecutable, Duration timeout) {
        this.javaExecutable = javaExecutable;
        this.timeout = timeout;
    }

    static Path currentJava() {
        boolean windows = System.getProperty("os.name", "").toLowerCase().contains("win");
        return Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java");
    }

    @Override
    public void run(
            Path installerJar, Path serverDirectory, boolean offline, Consumer<String> output) {
        List<String> command = new ArrayList<>();
        command.add(javaExecutable.toString());
        command.add("-Djava.awt.headless=true");
        command.add("-jar");
        command.add(installerJar.toAbsolutePath().toString());
        command.add("--installServer");
        command.add(".");
        if (offline) {
            command.add("--offline");
        }
        Deque<String> tail = new ArrayDeque<>();
        Process process = null;
        Thread watchdog = null;
        try {
            process =
                    new ProcessBuilder(command)
                            .directory(serverDirectory.toFile())
                            .redirectErrorStream(true)
                            .start();
            process.getOutputStream().close();
            AtomicBoolean timedOut = new AtomicBoolean();
            Process child = process;
            watchdog =
                    Thread.ofVirtual()
                            .start(() -> {
                                try {
                                    if (!child.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                                        timedOut.set(true);
                                        kill(child); // Ends the read loop below.
                                    }
                                } catch (InterruptedException ignored) {
                                    // The installer finished; nothing to watch.
                                }
                            });
            try (BufferedReader reader =
                    new BufferedReader(
                            new InputStreamReader(
                                    process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    output.accept(line);
                    tail.addLast(line);
                    if (tail.size() > TAIL_LINES) {
                        tail.removeFirst();
                    }
                }
            }
            int exit = process.waitFor();
            if (timedOut.get()) {
                throw new ErisException.InstallerFailed(
                        "The NeoForge installer did not finish within "
                                + timeout.toSeconds()
                                + " seconds and was stopped. Last output:\n  "
                                + String.join("\n  ", tail),
                        null);
            }
            if (exit != 0) {
                throw new ErisException.InstallerFailed(
                        "The NeoForge installer exited with code "
                                + exit
                                + ". Last output:\n  "
                                + String.join("\n  ", tail),
                        null);
            }
        } catch (IOException e) {
            throw new ErisException.InstallerFailed("Cannot run the NeoForge installer: " + e, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ErisException.InstallerFailed("Interrupted while installing NeoForge", e);
        } finally {
            if (watchdog != null) {
                watchdog.interrupt();
            }
            if (process != null && process.isAlive()) {
                kill(process);
            }
        }
    }

    /** The installer starts its own processors as children; they must not outlive it. */
    private static void kill(Process process) {
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
    }
}
