// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * What a server's output must not contain for a plugin scenario to count as clean: ERROR lines, any
 * mention of {@code UnsupportedOperationException} (a plugin may catch it and log it at any level)
 * and stack trace frames, whether or not a logger printed them ({@code printStackTrace} has no
 * level).
 */
public final class QuietLog {

    private static final Pattern FRAME = Pattern.compile("^\\s+at [^\\s(]+\\(.*\\)");

    private QuietLog() {}

    /** The lines of {@code lines} that make a run not quiet, in order. */
    public static List<String> problems(List<String> lines) {
        return lines.stream()
                .filter(line ->
                        line.contains("/ERROR]")
                                || line.contains(" ERROR]")
                                || line.contains("UnsupportedOperationException")
                                || FRAME.matcher(line).find())
                .toList();
    }

    /** The {@link #problems} of the Eris run of the differential called {@code script}. */
    public static List<String> ofErisRun(String script) throws IOException {
        return problems(
                output(
                        Path.of(
                                System.getProperty("eris.test.work"),
                                "servers",
                                "diff-" + script + "-eris")));
    }

    /**
     * The captured output of every boot a differential run left in {@code serverDirectory}
     * (standard error included), in boot order. The warm-up boot is not part of it.
     */
    public static List<String> output(Path serverDirectory) throws IOException {
        List<Path> logs;
        try (Stream<Path> files = Files.list(serverDirectory.resolve("test-logs"))) {
            logs =
                    files.filter(file ->
                                    file.getFileName()
                                            .toString()
                                            .matches("differential(-\\d+)?\\.log"))
                            .sorted(
                                    java.util.Comparator.comparing(file ->
                                            file.getFileName().toString().replace(".log", "")))
                            .toList();
        }
        if (logs.isEmpty()) {
            throw new IOException("No differential log in " + serverDirectory);
        }
        List<String> lines = new ArrayList<>();
        for (Path log : logs) {
            lines.addAll(Files.readAllLines(log, StandardCharsets.UTF_8));
        }
        return lines;
    }
}
