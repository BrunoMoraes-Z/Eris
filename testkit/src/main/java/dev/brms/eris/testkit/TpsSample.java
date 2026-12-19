// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parses the output of {@code neoforge tps}. */
public final class TpsSample {

    /** {@code Overall: 20.000 TPS (0.184 ms/tick)}, as printed by NeoForge 21.1's tps command. */
    private static final Pattern OVERALL =
            Pattern.compile(
                    "Overall: ([0-9]+(?:[.,][0-9]+)?) TPS \\(([0-9]+(?:[.,][0-9]+)?) ms/tick\\)");

    private TpsSample() {}

    /** Whether the line is the overall summary of {@code neoforge tps}. */
    public static boolean isOverall(String line) {
        return OVERALL.matcher(line).find();
    }

    /** The overall mean tick time in milliseconds, if the line is the overall summary. */
    public static Optional<Double> meanTickMillis(String line) {
        Matcher m = OVERALL.matcher(line);
        return m.find()
                ? Optional.of(Double.parseDouble(m.group(2).replace(',', '.')))
                : Optional.empty();
    }
}
