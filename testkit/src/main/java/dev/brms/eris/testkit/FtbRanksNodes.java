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
 * usual) and never in 18 official boots, a sample too small to tell whether official is immune. The
 * race is the mod's own: a thread hand-off with no ordering against the server thread.
 *
 * <p>The shortfall is tolerated only with positive evidence: FTB Ranks logs one DEBUG line per node
 * ({@code command.<path>}) into {@code logs/debug.log}, and that run's list has the other game-rule
 * nodes but neither {@link #RACE_NAMES}. A count that is two short without that evidence (for
 * example an Eris-side loss of two other nodes) is not tolerated.
 */
public final class FtbRanksNodes {

    /** The two nodes of {@code /gamerule playersTfPortalDefaultDelay <value>}. */
    public static final int RACE_NODES = 2;

    /** The two node names the race removes, as FTB Ranks lists them. */
    public static final List<String> RACE_NAMES =
            List.of(
                    "command.gamerule.playersTfPortalDefaultDelay",
                    "command.gamerule.playersTfPortalDefaultDelay.value");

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
     * Whether the debug log shows the race: FTB Ranks listed its nodes (at least one other
     * game-rule node is there) and neither of the {@link #RACE_NAMES}.
     */
    public static boolean raceEvidence(List<String> debugLines) {
        boolean listed = false;
        for (String line : debugLines) {
            if (!line.contains("[FTB Ranks/]")) {
                continue;
            }
            String name = line.substring(line.indexOf("]: ") + 3).strip();
            if (RACE_NAMES.contains(name)) {
                return false;
            }
            listed |= name.startsWith("command.gamerule.");
        }
        return listed;
    }

    /**
     * The count to compare: {@code logged - offset}, replaced by {@code reference} when it is
     * exactly {@link #RACE_NODES} below it and {@code raceEvidence} says why.
     */
    public static int canonical(int logged, int offset, int reference, boolean raceEvidence) {
        int count = logged - offset;
        return raceEvidence && count == reference - RACE_NODES ? reference : count;
    }

    /** The entries with FTB Ranks' count replaced by {@link #canonical(int, int, int, boolean)}. */
    public static List<LogEntry> canonical(
            List<LogEntry> entries, int offset, int reference, boolean raceEvidence) {
        return entries.stream()
                .map(entry -> {
                    Matcher m = COMMAND_NODES.matcher(entry.message());
                    if (!entry.logger().equals("FTB Ranks/") || !m.find()) {
                        return entry;
                    }
                    int count =
                            canonical(
                                    Integer.parseInt(m.group(1)), offset, reference, raceEvidence);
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
