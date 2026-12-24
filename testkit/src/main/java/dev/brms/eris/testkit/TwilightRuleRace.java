// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The log signature of Twilight Forest's game-rule race. {@code TFGameRules.register} submits its
 * {@code GameRules.register} calls to the background executor, so several threads can write the
 * vanilla {@code TreeMap} of game rules at once. One of the outcomes is a {@code
 * NullPointerException} while the tree rebalances, which {@code Util} logs as an ERROR. The
 * mechanism is the mod's own, but the race has not been observed on official NeoForge; see {@link
 * FtbRanksNodes} for another outcome.
 *
 * <p>Only the whole signature is recognised: the thread and logger, the exception type, a rotation
 * of the tree on top, then {@code GameRules.register} called by {@code TFGameRules}. Anything else
 * stays a failure.
 */
public final class TwilightRuleRace {

    private static final Pattern THREAD = Pattern.compile("Worker-Main-\\d+");
    private static final Pattern MESSAGE =
            Pattern.compile(
                    "Caught exception in thread Thread\\[#\\d+,Worker-Main-\\d+,\\d+,main\\]");
    private static final Pattern ROTATION =
            Pattern.compile("\\tat java\\.base/java\\.util\\.TreeMap\\.rotate(?:Left|Right)\\(.*");
    private static final String TREE_MAP_FRAME = "\tat java.base/java.util.TreeMap.";
    private static final Pattern GAME_RULES_FRAME =
            Pattern.compile(
                    "\\tat TRANSFORMER/minecraft@[^/]+/net\\.minecraft\\.world\\.level\\.GameRules"
                            + "\\.register\\(.*");
    private static final Pattern TWILIGHT_FRAME =
            Pattern.compile(
                    "\\tat TRANSFORMER/twilightforest@[^/]+/twilightforest\\.init\\.TFGameRules"
                            + "\\.lambda\\$register\\$\\d+\\(.*");
    private static final String OUT_OF_MEMORY = "java.lang.OutOfMemoryError";

    private TwilightRuleRace() {}

    /** Whether this event is the race's ERROR, and nothing else. */
    public static boolean isRaceError(LogEntry entry) {
        List<String> trace = entry.continuation();
        if (!entry.level().equals("ERROR")
                || !entry.logger().equals("minecraft/Util")
                || !THREAD.matcher(entry.thread()).matches()
                || !MESSAGE.matcher(entry.message().strip()).matches()
                || trace.size() < 2
                || !trace.get(0).startsWith("java.lang.NullPointerException")
                || !ROTATION.matcher(trace.get(1)).matches()
                // A cause, a suppressed exception or an Eris frame makes it a different event.
                || !trace.stream().skip(1).allMatch(line -> line.startsWith("\tat "))
                || entry.text().contains("dev.brms.eris")) {
            return false;
        }
        int frame = 2;
        while (frame < trace.size() && trace.get(frame).startsWith(TREE_MAP_FRAME)) {
            frame++;
        }
        return frame + 1 < trace.size()
                && GAME_RULES_FRAME.matcher(trace.get(frame)).matches()
                && TWILIGHT_FRAME.matcher(trace.get(frame + 1)).matches();
    }

    /**
     * For a boot that did not get ready: names the race when the output shows an {@code
     * OutOfMemoryError} together with evidence of it. This only words the failure better; the boot
     * has still failed.
     */
    public static Optional<String> outOfMemoryDiagnosis(List<String> lines) {
        if (lines.stream().noneMatch(line -> line.contains(OUT_OF_MEMORY))) {
            return Optional.empty();
        }
        boolean evidence =
                LogParser.parse(lines).stream()
                        .anyMatch(entry ->
                                isRaceError(entry)
                                        || (entry.text().contains(OUT_OF_MEMORY)
                                                && entry.text()
                                                        .contains(
                                                                "twilightforest.init.TFGameRules")));
        return evidence
                ? Optional.of(
                        "OutOfMemoryError in a boot that shows Twilight Forest's game-rule race"
                                + " (TFGameRules writing the vanilla TreeMap from worker threads),"
                                + " the likely cause")
                : Optional.empty();
    }
}
