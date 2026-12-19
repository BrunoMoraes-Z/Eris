// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import dev.brms.eris.bootstrap.core.ErisException;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Consumer;

/**
 * Real {@link InstallerRunner}: {@code <current java> -jar installer --installServer .} in a
 * short-lived child process (ADR-002: the installer calls {@code System.exit} on failure).
 */
public final class ProcessInstallerRunner implements InstallerRunner {

    private static final int TAIL_LINES = 15;

    private final Path javaExecutable;

    /** Uses the Java that runs the bootstrap. */
    public ProcessInstallerRunner() {
        this(currentJava());
    }

    ProcessInstallerRunner(Path javaExecutable) {
        this.javaExecutable = javaExecutable;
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
        try {
            Process process =
                    new ProcessBuilder(command)
                            .directory(serverDirectory.toFile())
                            .redirectErrorStream(true)
                            .start();
            process.getOutputStream().close();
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
        }
    }
}
