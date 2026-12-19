// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The message of one console line, whichever server printed it. Paper prints {@code [12:00:00
 * INFO]: text}, NeoForge {@code [12:00:00] [Server thread/INFO] [logger]: text}; the differential
 * tests compare messages only, so timestamps, thread names and loggers (which differ by design)
 * never take part.
 */
final class ConsoleLine {

    private static final Pattern ANSI = Pattern.compile("\u001B\\[[0-9;?]*[A-Za-z]|\r");
    private static final Pattern PAPER =
            Pattern.compile("^\\[\\d{2}:\\d{2}:\\d{2} ([A-Z]+)\\]: ?(.*)$");
    private static final Pattern NEOFORGE =
            Pattern.compile(
                    "^\\[\\d{2}:\\d{2}:\\d{2}(?:\\.\\d+)?\\] \\[[^\\]]*?/([A-Z]+)\\] \\[[^\\]]*\\]: ?(.*)$");

    private ConsoleLine() {}

    /** The normalised message, or empty when the line is not a log event. */
    static Optional<String> message(String raw) {
        String line = ANSI.matcher(raw).replaceAll("");
        for (Pattern format : new Pattern[] {PAPER, NEOFORGE}) {
            Matcher matcher = format.matcher(line);
            if (matcher.matches()) {
                return Optional.of(LogNormalizer.normalizeText(matcher.group(2)));
            }
        }
        return Optional.empty();
    }
}
