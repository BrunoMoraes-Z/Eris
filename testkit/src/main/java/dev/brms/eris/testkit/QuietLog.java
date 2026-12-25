// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * What a server's output must not contain for a plugin scenario to count as clean: ERROR and FATAL
 * lines, any mention of {@code UnsupportedOperationException} (a plugin may catch it and log it at
 * any level) and stack trace frames, whether or not a logger printed them ({@code printStackTrace}
 * has no level).
 */
public final class QuietLog {

    private static final Pattern FRAME = Pattern.compile("^\\s+at [^\\s(]+\\(.*\\)");

    /** The first line of what a logger wrote; the lines after it that are not, belong to it. */
    private static final Pattern LOGGED = Pattern.compile("^\\[\\d\\d:\\d\\d:\\d\\d( [A-Z]+)?]");

    /** A top-level throwable: not a cause, not a suppressed one, not a frame. */
    private static final Pattern THROWN =
            Pattern.compile("^([\\w$]+\\.)+[\\w$]*(Exception|Error|Throwable)[\\w$]*(:.*)?$");

    /** A throwable under another one; suppressed ones, and their causes, are indented. */
    private static final Pattern NESTED = Pattern.compile("^\\s*(Caused by|Suppressed): ");

    private static final Pattern SEVERE = Pattern.compile("[/ ](ERROR|FATAL)]");

    /** What the JVM prints before the trace of an exception nobody caught, on the same line. */
    private static final String UNCAUGHT = "Exception in thread ";

    /**
     * authlib's background fetch of Mojang's public keys, which fails whenever the machine cannot
     * reach {@code api.minecraftservices.com}. It says nothing about the server under test.
     */
    private static final Pattern KEY_FETCH_FAILED =
            Pattern.compile(
                    "\\[Yggdrasil Key Fetcher/ERROR] \\[mojang/YggdrasilServicesKeyInfo]: "
                            + "Failed to request yggdrasil public key");

    private QuietLog() {}

    /**
     * A problem a scenario is known to log, and why it is allowed to. It matches a whole record: a
     * logged line with everything printed under it, or a stack trace printed on its own.
     *
     * @param why why this is expected, shown when it no longer happens
     * @param header found in the record's first line
     * @param thrown found in the record's throwable line; null means the record has no stack trace
     * @param min how often it must occur at least
     * @param max how often it may occur at most
     * @param causes what may be under the throwable: every {@code Caused by} and {@code Suppressed}
     *     line of the record must contain one of them
     */
    public record Expected(
            String why, Pattern header, Pattern thrown, int min, int max, List<Pattern> causes) {

        /** A record without a throwable that occurs exactly {@code count} times. */
        public static Expected line(String why, int count, String header) {
            return new Expected(why, Pattern.compile(header), null, count, count, List.of());
        }

        /** A record with a throwable that occurs between {@code min} and {@code max} times. */
        public static Expected thrown(String why, int min, int max, String header, String thrown) {
            return new Expected(
                    why, Pattern.compile(header), Pattern.compile(thrown), min, max, List.of());
        }

        /** The same expectation, with the causes and suppressed throwables it may carry. */
        public Expected causedBy(String... patterns) {
            return new Expected(
                    why,
                    header,
                    thrown,
                    min,
                    max,
                    java.util.Arrays.stream(patterns).map(Pattern::compile).toList());
        }

        private boolean matches(List<String> record) {
            if (!header.matcher(record.getFirst()).find()) {
                return false;
            }
            boolean unexpectedCause =
                    record.stream()
                            .filter(line -> NESTED.matcher(line).find())
                            .anyMatch(
                                    line -> causes.stream().noneMatch(c -> c.matcher(line).find()));
            if (unexpectedCause) {
                return false;
            }
            Optional<String> first =
                    record.stream().filter(line -> THROWN.matcher(line).find()).findFirst();
            if (thrown == null) {
                return first.isEmpty() && record.stream().noneMatch(l -> FRAME.matcher(l).find());
            }
            return first.map(line -> thrown.matcher(line).find()).orElse(false);
        }
    }

    /**
     * What {@code expected} does not account for: every problem record that matches none of them,
     * and every expectation whose count is outside its bounds. Empty when the log is as expected.
     */
    public static List<String> unexplained(List<String> lines, List<Expected> expected) {
        List<String> unexplained = new ArrayList<>();
        int[] seen = new int[expected.size()];
        for (List<String> record : records(lines)) {
            if (problems(record).isEmpty()) {
                continue;
            }
            int match = -1;
            for (int i = 0; i < expected.size() && match < 0; i++) {
                if (expected.get(i).matches(record)) {
                    match = i;
                }
            }
            if (match < 0) {
                unexplained.add(String.join("\n", record));
            } else {
                seen[match]++;
            }
        }
        for (int i = 0; i < seen.length; i++) {
            Expected one = expected.get(i);
            if (seen[i] < one.min() || seen[i] > one.max()) {
                unexplained.add(
                        "expected "
                                + one.min()
                                + ".."
                                + one.max()
                                + " of '"
                                + one.why()
                                + "', saw "
                                + seen[i]);
            }
        }
        return unexplained;
    }

    private static List<List<String>> records(List<String> lines) {
        List<List<String>> records = new ArrayList<>();
        List<String> record = null;
        boolean thrown = false;
        for (String line : lines) {
            boolean throwable = THROWN.matcher(line).find();
            if (record == null
                    || LOGGED.matcher(line).find()
                    || line.startsWith(UNCAUGHT)
                    || (throwable && thrown)) {
                record = new ArrayList<>();
                records.add(record);
                thrown = false;
            }
            record.add(line);
            thrown |= throwable || line.startsWith(UNCAUGHT);
        }
        return records;
    }

    /** The {@link #unexplained} of the Eris run of the differential called {@code script}. */
    public static List<String> ofErisRun(String script, List<Expected> expected)
            throws IOException {
        return unexplained(erisOutput(script), expected);
    }

    /** The lines of {@code lines} that make a run not quiet, in order. */
    public static List<String> problems(List<String> lines) {
        return records(lines).stream()
                .filter(record -> !KEY_FETCH_FAILED.matcher(record.getFirst()).find())
                .flatMap(List::stream)
                .filter(line ->
                        SEVERE.matcher(line).find()
                                || line.contains("UnsupportedOperationException")
                                || FRAME.matcher(line).find())
                .toList();
    }

    /** The {@link #problems} of the Eris run of the differential called {@code script}. */
    public static List<String> ofErisRun(String script) throws IOException {
        return problems(erisOutput(script));
    }

    private static List<String> erisOutput(String script) throws IOException {
        return output(
                Path.of(
                        System.getProperty("eris.test.work"),
                        "servers",
                        "diff-" + script + "-eris"));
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
