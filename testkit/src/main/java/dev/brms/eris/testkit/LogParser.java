// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Splits console output into {@link LogEntry} values. */
public final class LogParser {

    /** {@code [04:03:30] [Server thread/INFO] [minecraft/DedicatedServer]: text}. */
    private static final Pattern HEADER =
            Pattern.compile(
                    "^\\[\\d{2}:\\d{2}:\\d{2}(?:\\.\\d+)?\\] \\[(.+?)/([A-Z]+)\\] \\[([^\\]]*)\\]: ?(.*)$");

    /** Log4j2's own status lines, printed without the pattern ({@code WARN StatusConsole...}). */
    private static final Pattern STATUS = Pattern.compile("^(WARN|ERROR|FATAL) (.*)$");

    /**
     * Raw output of the GraalVM polyglot engine that some mods embed: {@code graaljs has been
     * pre-loaded.} and the fixed text of its two {@code [engine] WARNING} blocks. It goes to
     * stdout/stderr without a log header, concurrently with the log, so its lines land between or
     * inside log events at points that change from run to run; they would otherwise be glued to
     * whichever event happens to be open. They are parsed as RAW entries (like the banner) and
     * never touch the event that is open.
     */
    private static final Pattern POLYGLOT_RAW =
            Pattern.compile(
                    "^(\\[engine\\] WARNING: .*"
                            + "|graaljs has been pre-loaded\\.?"
                            + "|As a result, the optimized Truffle runtime.*"
                            + "|To customize the behavior of this warning.*"
                            + "|Allowed values are:"
                            + "|  - (?:ignore|warn|diagnose|throw): .*"
                            + "|\\[To redirect Truffle log output.*"
                            + "|\\* '(?:--log\\.file|-Dpolyglot\\.log\\.file)=<path>'.*"
                            + "|\\* Configure logging using the polyglot embedding API\\.\\]"
                            + "|Execution without runtime compilation.*"
                            + "|The following cause was found: .*"
                            + "|Your Java runtime '.*' is incompatible with .*"
                            + "|The Java runtime version must be .*"
                            + "|In order to use the optimizing runtime:"
                            + "|- (?:Update your Java runtime|Switch to polyglot isolates).*"
                            + "|To disable this version check.*"
                            + "|It is not recommended to disable version checks\\."
                            + "|For more information see: https://www\\.graalvm\\.org/.*"
                            + "|To disable this warning use the '--engine\\.WarnInterpreterOnly=false'.*)$");

    /**
     * ANSI colour sequences. On Linux the early FML/ModLauncher console appender colours its lines
     * (a {@code ESC[32m} prefix, and {@code ESC[m} glued in front of the next line) even when
     * stdout is a pipe; on Windows it does not. Left in, they hide the {@code [time]} header and
     * the line is glued to the previous event.
     */
    private static final Pattern ANSI = Pattern.compile("\u001B\\[[0-9;]*m");

    private LogParser() {}

    public static List<LogEntry> parse(List<String> lines) {
        List<LogEntry> entries = new ArrayList<>();
        String level = null;
        String thread = null;
        String logger = null;
        String message = null;
        List<String> continuation = new ArrayList<>();
        for (String rawLine : lines) {
            String line = ANSI.matcher(rawLine).replaceAll("");
            Matcher header = HEADER.matcher(line);
            Matcher status = STATUS.matcher(line);
            boolean polyglot = POLYGLOT_RAW.matcher(line).matches();
            boolean startsEntry = header.matches() || status.matches();
            if (polyglot) {
                entries.add(new LogEntry("RAW", "", "", line, List.of()));
                continue;
            }
            if (startsEntry && level != null) {
                entries.add(
                        new LogEntry(
                                level,
                                thread,
                                logger,
                                message,
                                withoutTrailingBlanks(continuation)));
                continuation = new ArrayList<>();
                level = null;
            }
            if (header.matches()) {
                thread = header.group(1);
                level = header.group(2);
                logger = header.group(3);
                message = header.group(4);
            } else if (status.matches()) {
                thread = "";
                level = status.group(1);
                logger = "log4j-status";
                message = status.group(2);
            } else if (level == null) {
                // Output before the first event or between raw lines: banner, installer, blank.
                if (!line.isBlank()) {
                    entries.add(new LogEntry("RAW", "", "", line, List.of()));
                }
            } else {
                continuation.add(line);
            }
        }
        if (level != null) {
            entries.add(
                    new LogEntry(
                            level, thread, logger, message, withoutTrailingBlanks(continuation)));
        }
        return entries;
    }

    /** A blank line after an event is spacing (or the gap before a raw block), not content. */
    private static List<String> withoutTrailingBlanks(List<String> continuation) {
        int end = continuation.size();
        while (end > 0 && continuation.get(end - 1).isBlank()) {
            end--;
        }
        return continuation.subList(0, end);
    }
}
