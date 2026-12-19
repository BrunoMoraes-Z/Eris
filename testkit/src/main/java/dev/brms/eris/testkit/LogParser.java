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

    private LogParser() {}

    public static List<LogEntry> parse(List<String> lines) {
        List<LogEntry> entries = new ArrayList<>();
        String level = null;
        String thread = null;
        String logger = null;
        String message = null;
        List<String> continuation = new ArrayList<>();
        for (String line : lines) {
            Matcher header = HEADER.matcher(line);
            Matcher status = STATUS.matcher(line);
            boolean startsEntry = header.matches() || status.matches();
            if (startsEntry && level != null) {
                entries.add(new LogEntry(level, thread, logger, message, continuation));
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
            entries.add(new LogEntry(level, thread, logger, message, continuation));
        }
        return entries;
    }
}
