// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import java.util.List;
import java.util.OptionalInt;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * FTB Ranks logs {@code Loaded N command nodes} when {@code Commands} is built; the count is the
 * dispatcher's census, so the system tests compare it exactly (official NeoForge 4935, Eris plus
 * the four {@code /eris} nodes 4939 on the ATM10 pack).
 *
 * <p>One mod makes the count vary by exactly two on any server: Twilight Forest 4.8.3345 ({@code
 * TFGameRules.register}) registers its game rules with {@code
 * Util.backgroundExecutor().execute(supplier::get)} (read with javap on the pack's jar). The {@code
 * /gamerule} command is built from the registered rules when {@code Commands} is constructed, so
 * when the background task has not run yet the nodes {@code gamerule playersTfPortalDefaultDelay}
 * and its {@code value} argument are missing. Observed once on Eris (2026-12-20, 4937 where 4939 is
 * usual; FTB Ranks' debug log lists exactly those two names less than the other runs) and never in
 * 18 official boots, which is a sample too small to tell whether official is immune. The race is
 * the mod's own: it is a thread hand-off with no ordering against the server thread. This class
 * tolerates that one shortfall, exactly {@value #RACE_NODES} nodes below the reference, and nothing
 * else.
 */
public final class FtbRanksNodes {

    /** The two nodes of {@code /gamerule playersTfPortalDefaultDelay <value>}. */
    public static final int RACE_NODES = 2;

    private static final Pattern COMMAND_NODES = Pattern.compile("Loaded (\\d+) command nodes");

    private FtbRanksNodes() {}

    /** The count FTB Ranks logged in these entries, if it did. */
    public static OptionalInt count(List<LogEntry> entries) {
        for (LogEntry entry : entries) {
            if (entry.logger().equals("FTB Ranks/")) {
                Matcher m = COMMAND_NODES.matcher(entry.message());
                if (m.find()) {
                    return OptionalInt.of(Integer.parseInt(m.group(1)));
                }
            }
        }
        return OptionalInt.empty();
    }

    /**
     * The count to compare: {@code logged - offset}, replaced by {@code reference} when it is
     * exactly {@link #RACE_NODES} below it.
     */
    public static int canonical(int logged, int offset, int reference) {
        int count = logged - offset;
        return count == reference - RACE_NODES ? reference : count;
    }

    /**
     * The entries with FTB Ranks' count replaced by {@link #canonical(int, int, int)} (the line
     * reads {@code Loaded <count> command nodes}); other entries are unchanged.
     */
    public static List<LogEntry> canonical(List<LogEntry> entries, int offset, int reference) {
        return entries.stream()
                .map(entry -> {
                    Matcher m = COMMAND_NODES.matcher(entry.message());
                    if (!entry.logger().equals("FTB Ranks/") || !m.find()) {
                        return entry;
                    }
                    int count = canonical(Integer.parseInt(m.group(1)), offset, reference);
                    return new LogEntry(
                            entry.level(),
                            entry.thread(),
                            entry.logger(),
                            "Loaded " + count + " command nodes",
                            entry.continuation());
                })
                .toList();
    }
}
