// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import java.util.List;

/**
 * One log event: a header line plus the lines that follow it (stack traces, the mod list).
 *
 * @param level the level, or {@code RAW} for output that is not a Log4j2 line (banner, installer)
 * @param thread the thread name, empty for raw output
 * @param logger the logger name as printed, empty for raw output
 * @param message the text of the header line after the logger
 * @param continuation the lines that belong to the event but are not headers
 */
public record LogEntry(
        String level, String thread, String logger, String message, List<String> continuation) {

    public LogEntry {
        continuation = List.copyOf(continuation);
    }

    /** Whether this event is a WARN, ERROR or FATAL. */
    public boolean isWarnOrWorse() {
        return level.equals("WARN") || level.equals("ERROR") || level.equals("FATAL");
    }

    /** The event with its continuation lines, for messages. */
    public String text() {
        return continuation.isEmpty() ? message : message + "\n" + String.join("\n", continuation);
    }
}
