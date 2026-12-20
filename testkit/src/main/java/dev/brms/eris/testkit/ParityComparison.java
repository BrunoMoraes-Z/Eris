// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Compares the normalised log of an Eris boot with the official NeoForge boot of the same
 * directory. The only differences allowed are the platform's own lines, listed here explicitly.
 *
 * @param extra keys present in the Eris log and not in the official log (after the allow-list)
 * @param missing keys present in the official log and not in the Eris log
 * @param newProblems WARN/ERROR/FATAL keys in the Eris log that the official log lacks
 * @param platformLinesSeen how many of the allow-listed platform lines were found and removed
 * @param sparkLinesSeen how many spark discovery lines were set aside, both boots together
 */
public record ParityComparison(
        List<String> extra,
        List<String> missing,
        List<String> newProblems,
        int platformLinesSeen,
        int sparkLinesSeen) {

    public ParityComparison(
            List<String> extra,
            List<String> missing,
            List<String> newProblems,
            int platformLinesSeen) {
        this(extra, missing, newProblems, platformLinesSeen, 0);
    }

    /** The platform's discovery line in the SCAN log. */
    static final Pattern DISCOVERY =
            Pattern.compile(
                    "INFO \\[loading\\.moddiscovery\\.ModDiscoverer/SCAN\\] Found mod file"
                            + " \"eris-platform-[^\"]+\\.jar\" \\[locator: maven libs, reader: mod"
                            + " manifest\\]");

    /**
     * The discovery line of a spark jar. The official side finds it in {@code mods/} ({@code
     * locator: {mods folder locator ...}}), the Eris side in the bundled Maven root ({@code
     * locator: maven libs}); everything else about the jar is compared (ADR-021 profile b).
     */
    static final Pattern SPARK_DISCOVERY =
            Pattern.compile(
                    "INFO \\[loading\\.moddiscovery\\.ModDiscoverer/SCAN\\] Found mod file"
                            + " \"spark-[^\"]+\\.jar\" .*");

    /** The platform's one "loaded" line. */
    static final Pattern LOADED =
            Pattern.compile(
                    "INFO \\[eris/\\] Eris \\S+ platform loaded \\(Minecraft [^,]+, NeoForge"
                            + " [^)]+\\)");

    /** The platform's entry inside the multi-line mod list. */
    static final Pattern MOD_LIST_ENTRY = Pattern.compile("^\\s*Eris \\S+ \\(eris\\)\\s*$");

    /** The number of allow-listed lines a boot with the platform must contain. */
    public static final int PLATFORM_LINES = 3;

    public boolean isClean() {
        return extra.isEmpty() && missing.isEmpty() && newProblems.isEmpty();
    }

    /**
     * Compares two boots.
     *
     * @param official the official NeoForge boot
     * @param eris the Eris boot
     * @param platformExpected whether the Eris boot loads the platform: its allow-listed lines are
     *     then removed (and counted); without the platform no difference is allowed at all
     */
    public static ParityComparison compare(
            List<LogEntry> official, List<LogEntry> eris, boolean platformExpected) {
        return compare(official, eris, platformExpected, LogNormalizer.Profile.STRICT);
    }

    /** As {@link #compare(List, List, boolean)} with an explicit normalisation profile. */
    public static ParityComparison compare(
            List<LogEntry> official,
            List<LogEntry> eris,
            boolean platformExpected,
            LogNormalizer.Profile profile) {
        return compare(official, eris, platformExpected, profile, false);
    }

    /**
     * The spark-on profile (ADR-021): the official boot has the same pinned spark jar in {@code
     * mods/}, the Eris boot has it bundled. Only the spark discovery line, which differs in its
     * locator, is set aside on both sides (each side must show exactly one: see {@link
     * #sparkLinesSeen()}); every other line must be equal.
     *
     * @param sparkOfficialMods whether to set the spark discovery lines aside
     */
    public static ParityComparison compare(
            List<LogEntry> official,
            List<LogEntry> eris,
            boolean platformExpected,
            LogNormalizer.Profile profile,
            boolean sparkOfficialMods) {
        int[] sparkSeen = new int[1];
        Map<String, Integer> officialKeys =
                counts(official, false, new int[1], profile, sparkOfficialMods ? sparkSeen : null);
        int[] seen = new int[1];
        Map<String, Integer> erisKeys =
                counts(eris, platformExpected, seen, profile, sparkOfficialMods ? sparkSeen : null);

        List<String> extra = new ArrayList<>();
        List<String> newProblems = new ArrayList<>();
        erisKeys.forEach((key, count) -> {
            int surplus = count - officialKeys.getOrDefault(key, 0);
            for (int i = 0; i < surplus; i++) {
                extra.add(key);
                if (isProblem(key)) {
                    newProblems.add(key);
                }
            }
        });
        List<String> missing = new ArrayList<>();
        officialKeys.forEach((key, count) -> {
            int deficit = count - erisKeys.getOrDefault(key, 0);
            for (int i = 0; i < deficit; i++) {
                missing.add(key);
            }
        });
        return new ParityComparison(extra, missing, newProblems, seen[0], sparkSeen[0]);
    }

    private static boolean isProblem(String key) {
        return key.startsWith("WARN ") || key.startsWith("ERROR ") || key.startsWith("FATAL ");
    }

    private static Map<String, Integer> counts(
            List<LogEntry> entries,
            boolean stripPlatform,
            int[] seen,
            LogNormalizer.Profile profile,
            int[] sparkSeen) {
        Map<String, Integer> counts = new TreeMap<>();
        for (LogEntry entry : entries) {
            if (entry.level().equals("RAW")) {
                continue; // Banner and installer output exist only in Eris runs and are not game
                // log.
            }
            LogEntry effective = entry;
            if (stripPlatform && entry.logger().startsWith("loading.moddiscovery.ModDiscoverer")) {
                List<String> kept = new ArrayList<>();
                for (String line : entry.continuation()) {
                    if (MOD_LIST_ENTRY.matcher(line).matches()) {
                        seen[0]++;
                    } else {
                        kept.add(line);
                    }
                }
                effective =
                        new LogEntry(
                                entry.level(),
                                entry.thread(),
                                entry.logger(),
                                entry.message(),
                                kept);
            }
            String key = LogNormalizer.key(effective, profile);
            if (key.isEmpty()) {
                continue;
            }
            if (sparkSeen != null && SPARK_DISCOVERY.matcher(key).matches()) {
                sparkSeen[0]++;
                continue;
            }
            if (stripPlatform
                    && (DISCOVERY.matcher(key).matches() || LOADED.matcher(key).matches())) {
                seen[0]++;
                continue;
            }
            counts.merge(key, 1, Integer::sum);
        }
        return counts;
    }
}
