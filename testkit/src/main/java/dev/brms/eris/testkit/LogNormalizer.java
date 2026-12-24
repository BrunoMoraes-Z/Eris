// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Turns log events into comparable keys: no timestamps, thread names, absolute paths, durations,
 * UUIDs or stack frames. Two boots of the same server on the same machine produce the same keys up
 * to ordering.
 */
public final class LogNormalizer {

    private static final Pattern WINDOWS_PATH =
            Pattern.compile("(?:union:/)?[A-Za-z]:[\\\\/][^\\s\\]\\)\"',;]*");
    private static final Pattern UNIX_PATH =
            Pattern.compile("(?<![\\w.])/(?:home|Users|tmp|var|mnt|opt)/[^\\s\\]\\)\"',;]*");

    /**
     * Durations, including minutes, the spelled-out {@code milliseconds} and microseconds whose
     * "mu" the Windows console turns into {@code ?} or a replacement character.
     */
    private static final Pattern DURATION_MODPACK =
            Pattern.compile(
                    "\\b\\d+(?:\\.\\d+)?\\s?(?:ms|s|min|seconds|milliseconds|[\\u00b5\\u03bc\\ufffd?]s)\\b");

    /** The tick count of the overload WARN, which varies with its duration on every run. */
    private static final Pattern TICKS_BEHIND = Pattern.compile("\\bor \\d+ ticks behind\\b");

    private static final Pattern DURATION = Pattern.compile("\\b\\d+(?:\\.\\d+)?\\s?(?:ms|s)\\b");

    /**
     * The identity hash codes observed on ATM10: {@code CDPRuntimeRecipeProvider@2313a7c5} (Create
     * Dragons Plus) and {@code Block{neovitae:rune_speed} (hash=617045574)} (Neo Vitae). Narrow on
     * purpose: other {@code @hex} or {@code hash=} text stays comparable.
     */
    private static final Pattern IDENTITY_HASH =
            Pattern.compile(
                    "(?<=RecipeProvider)@[0-9a-f]{6,8}\\b|(?<=Block\\{[^}]{1,80}\\} \\()hash=-?\\d+");

    /**
     * Recipe counts, which vary by a few between boots of the same server in the same mode with
     * nothing changed. Measured on the ATM10 pack on official NeoForge alone: {@code Loaded N
     * recipes} was 100612, 100614 and 100613 on three consecutive boots (and 100583 once on Eris),
     * with the dependent counts of AlmostUnified, KubeJS and Sawmill moving with it. Only these
     * exact messages are masked; other counts (for example {@code Loaded 161 recipes for 16
     * crafters}) are compared.
     */
    private static final List<Pattern> GENERATED_COUNTS =
            List.of(
                    Pattern.compile("^(Loaded )\\d+( recipes)$"),
                    Pattern.compile("^(Saving )\\d+( Sawmill Recipes\\b)"),
                    Pattern.compile("^\\d+ out of \\d+( recipes were loaded for unification\\.)$"),
                    Pattern.compile("^(Recipe count(?: afterwards)?: )\\d+"),
                    Pattern.compile("^(Found )[\\d,]+( recipes \\(skipped )"));

    /**
     * Failures to reach the internet. Whether a mod's start-up download (contributor lists,
     * Yggdrasil keys, patron data) times out, is refused or finishes before the run ends depends on
     * the machine's connectivity, not on the server: the same pack on official NeoForge logged one
     * such error that Eris did not, and Eris logged another that official did not. An event whose
     * text names one of these network exceptions is not compared.
     */
    private static final Pattern NETWORK_FAILURE =
            Pattern.compile(
                    "java\\.net\\.(?:ConnectException|SocketTimeoutException|UnknownHostException"
                            + "|NoRouteToHostException)|Connect timed out");

    /**
     * Iron's Lib patron service: its own thread {@code iron431-patreon-service}, logger {@code
     * io.redspace.ironslib.IronsLib/}, ERROR {@code Failed to handle Data response: <exception>}
     * where the exception is a timeout of the JDK HTTP client ({@code
     * java.net.http.HttpTimeoutException}, {@code HttpConnectTimeoutException}) or {@code
     * java.util.concurrent.TimeoutException}. Seen in the saved ATM10 logs of 2026-12-20 on
     * official NeoForge ({@code HttpTimeoutException: request timed out}) and on Eris ({@code
     * HttpConnectTimeoutException: HTTP connect timed out}, {@code
     * java.util.concurrent.TimeoutException}), depending on the machine's connectivity. The same
     * exception from any other thread or logger stays compared.
     */
    private static final Pattern IRONS_LIB_TIMEOUT =
            Pattern.compile(
                    "^Failed to handle Data response: (?:java\\.net\\.http\\.Http(?:Connect)?TimeoutException"
                            + "|java\\.util\\.concurrent\\.TimeoutException)\\b");

    /**
     * Astral Sorcery's success line after its patreon download. The mod starts a daemon thread
     * named {@code Astral Sorcery Patreon Data Loader} that does a plain HTTP GET of {@code
     * https://hellfiredev.net/rewards.json} with no timeout ({@code PatreonDataManager.loadData},
     * read with javap on AstralSorcery-2.0.3.59). It logs {@code Finished loading patreon effects.}
     * only when the download succeeds; on an IOException it logs the ERROR {@code Failed to
     * download patreon data file.} (already masked as a network failure) and returns without the
     * INFO line, and if the server stops first the daemon thread dies silently. The line therefore
     * depends on the machine's connectivity, not on the server: in the saved ATM10 logs of
     * 2026-12-19/20 it is missing in 1 of 13 official NeoForge boots (official 2026-12-19-2: ERROR
     * "Failed to download patreon data file." with a ConnectException) and in 2 of 12 Eris boots,
     * each time next to that ERROR. Only this one INFO line of this one thread and logger is
     * masked.
     */
    private static final String PATREON_LOADER_THREAD = "Astral Sorcery Patreon Data Loader";

    private static final String PATREON_LOADER_LOGGER = "Astral Sorcery/";
    private static final String PATREON_LOADER_DONE = "Finished loading patreon effects.";

    /**
     * NeoForge's update check asks each mod's remote server, so what it logs, and whether it logs
     * anything before the run ends, depends on the network and on what those servers answer. Only
     * the two per-mod INFO lines and the one WARN are masked (read with javap on {@code
     * VersionChecker$1} of FancyModLoader 4.0.45). The line saying that the check is disabled
     * follows the configuration and stays compared.
     */
    private static final Pattern VERSION_CHECK_PROGRESS =
            Pattern.compile("^\\[[^\\]]+\\] (?:Starting version check at |Found status: ).*");

    private static final String VERSION_CHECK_FAILED = "Failed to process update information";

    /**
     * Messages that carry a hash-set rendering: the elements are the same, their order is not.
     * Group 1 is the text before the list, group 2 the comma-separated elements.
     */
    private static final List<Pattern> UNORDERED_LISTS =
            List.of(
                    // AlmostUnified: Hiding 3/4 items for tag '#c:x' -> [a, b, c]
                    Pattern.compile("^(.*Hiding \\d+/\\d+ items for tag '[^']*' -> )\\[(.*)\\]$"),
                    // Moonlight: with generators [a, b, c]
                    Pattern.compile("^(.*with generators )\\[(.*)\\]$"),
                    // AlmostUnified: bound to multiple stone variant tags: TagKey[a] and TagKey[b]
                    Pattern.compile("^(.*bound to multiple stone variant tags: )(.*)$"));

    /** AlmostUnified: {@code Loaded plugins: a, b, c}; only for that mod's logger. */
    private static final Pattern ALMOST_UNIFIED_PLUGINS =
            Pattern.compile("^(.*Loaded plugins: )(.*)$");

    /**
     * Neo Vitae dumps a map keyed by identity hash codes ({@code - Block{neovitae:rune_speed}
     * (hash=684973734) -> [SPEED]}); hash collisions drop a different subset of the rows from run
     * to run, even on official NeoForge, so the rows carry no signal.
     */
    private static final Pattern IDENTITY_KEYED_DUMP =
            Pattern.compile("^\\s*- Block\\{[^}]*\\} \\(hash=-?\\d+\\) -> \\[");

    /**
     * Registration indices handed out while mods initialise in parallel: TerraBlender numbers
     * regions in the order the mods reach it ({@code Registered region ars_nouveau:overworld to
     * index 4}), which differs between two boots of the same official server.
     */
    private static final Pattern REGISTRATION_INDEX =
            Pattern.compile("^(Registered region \\S+ to index )\\d+");

    /**
     * KubeJS announces its bindings once per tag or recipe event and worker thread, and the number
     * of announcements varies between boots of the same official server (9 on official, 10 on Eris
     * and 9 on Eris with a plugin on consecutive boots), so the line is not compared.
     */
    private static final Pattern REPEATED_ANNOUNCEMENT =
            Pattern.compile("^Added bindings for script type \\w+ from mod '");

    /** Mods that print a randomly chosen joke or splash at start-up. */
    private static final Pattern RANDOM_SPLASH_LOGGER = Pattern.compile("^owo/$");

    /** Timing lists such as {@code Finished mod setup in: [4, 0, 0] ms}. */
    private static final Pattern DURATION_LIST = Pattern.compile("\\[\\d+(?:, \\d+)*\\] ?ms");

    private static final Pattern DATE_TIME =
            Pattern.compile("\\d{4}-\\d{2}-\\d{2}[ T]\\d{2}:\\d{2}:\\d{2}(?:[.,]\\d+)?");
    private static final Pattern UUID_TEXT =
            Pattern.compile(
                    "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    private static final Pattern SPAWN_PROGRESS = Pattern.compile("Preparing spawn area: \\d+%");

    /**
     * When several mods nest the same library or mod (jar-in-jar) FML logs whichever parent it
     * scanned first, and that order changes from run to run on official NeoForge too.
     */
    private static final Pattern NESTED_PARENT =
            Pattern.compile(
                    "^(Found (?:game)?(?:library|mod) file \"[^\"]+\") \\[parent: [^,\\]]+, ");

    private static final Pattern LAUNCH_ARGS = Pattern.compile("^ModLauncher running: args \\[.*$");

    /** Stack frames and their decorations carry class loader hashes and line numbers. */
    private static final int KEPT_LINES_FOR_PROBLEMS = 2;

    /**
     * How strict the comparison is. {@link #STRICT} is for the small test servers: only timestamps,
     * paths, UUIDs, durations and the like are normalised. {@link #MODPACK} adds the masks for
     * run-to-run noise observed in a 468-mod pack on official NeoForge (see each pattern); it must
     * not be used where the log is small enough to compare exactly.
     */
    public enum Profile {
        STRICT,
        MODPACK
    }

    private LogNormalizer() {}

    /** Replaces everything that differs between runs of the same server with placeholders. */
    public static String normalizeText(String text) {
        return normalizeText(text, Profile.STRICT);
    }

    public static String normalizeText(String text, Profile profile) {
        String result = WINDOWS_PATH.matcher(text).replaceAll("<path>");
        result = UNIX_PATH.matcher(result).replaceAll("<path>");
        result = DATE_TIME.matcher(result).replaceAll("<time>");
        result = UUID_TEXT.matcher(result).replaceAll("<uuid>");
        result = DURATION_LIST.matcher(result).replaceAll("<durations>");
        if (profile == Profile.STRICT) {
            return DURATION.matcher(result).replaceAll("<duration>");
        }
        result = DURATION_MODPACK.matcher(result).replaceAll("<duration>");
        result = TICKS_BEHIND.matcher(result).replaceAll("or <n> ticks behind");
        result =
                IDENTITY_HASH
                        .matcher(result)
                        .replaceAll(m -> m.group().startsWith("@") ? "@<id>" : "hash=<n>");
        result = REGISTRATION_INDEX.matcher(result).replaceAll("$1<n>");
        for (Pattern count : GENERATED_COUNTS) {
            result = count.matcher(result).replaceAll(m -> countReplacement(m.group()));
        }
        return result;
    }

    private static String countReplacement(String text) {
        return text.replaceAll("\\d[\\d,]*", "<n>");
    }

    /** Puts the elements of a hash-set rendering in a fixed order. */
    private static String sortUnorderedLists(String message, String logger) {
        List<Pattern> patterns = new java.util.ArrayList<>(UNORDERED_LISTS);
        if (logger.equals("AlmostUnified/")) {
            patterns.add(ALMOST_UNIFIED_PLUGINS);
        }
        for (Pattern pattern : patterns) {
            java.util.regex.Matcher m = pattern.matcher(message);
            if (m.matches()) {
                String body = m.group(2);
                // Split on commas and on " and " between two TagKey[...] renderings.
                List<String> items =
                        new java.util.ArrayList<>(List.of(body.split(",\\s*| and (?=TagKey\\[)")));
                java.util.Collections.sort(items);
                return m.group(1) + String.join(", ", items);
            }
        }
        return message;
    }

    /**
     * The comparison key of an event, or an empty string for events that are nondeterministic by
     * nature (spawn area progress).
     */
    public static String key(LogEntry entry) {
        return key(entry, Profile.STRICT);
    }

    /** The comparison key under the given profile. */
    public static String key(LogEntry entry, Profile profile) {
        boolean modpack = profile == Profile.MODPACK;
        if (SPAWN_PROGRESS.matcher(entry.message()).find()
                || (modpack
                        && (IDENTITY_KEYED_DUMP.matcher(entry.message()).find()
                                || (NETWORK_FAILURE.matcher(entry.text()).find()
                                        && !erisOwned(entry))
                                || REPEATED_ANNOUNCEMENT.matcher(entry.message()).find()
                                || isPatreonLoaderDone(entry)
                                || isVersionCheck(entry)
                                || TwilightRuleRace.isRaceError(entry)
                                || isIronsLibTimeout(entry)))) {
            return "";
        }
        String message = entry.message().strip();
        if (LAUNCH_ARGS.matcher(message).matches()) {
            // The launch arguments differ by design (Eris adds the platform mod and its Maven
            // root).
            message = "ModLauncher running: args <args>";
        }
        message = NESTED_PARENT.matcher(message).replaceFirst("$1 [parent: <any>, ");
        if (modpack) {
            message = sortUnorderedLists(message, entry.logger());
        }
        if (modpack
                && entry.level().equals("INFO")
                && RANDOM_SPLASH_LOGGER.matcher(entry.logger()).matches()) {
            message = "<random splash>";
        }
        List<String> extra =
                entry.isWarnOrWorse()
                        ? entry.continuation().stream().limit(KEPT_LINES_FOR_PROBLEMS).toList()
                        : entry.continuation();
        StringBuilder key =
                new StringBuilder(entry.level()).append(" [").append(entry.logger()).append("] ");
        key.append(normalizeText(message, profile));
        if (!extra.isEmpty()) {
            key.append('\n')
                    .append(
                            extra.stream()
                                    .map(line -> normalizeText(line, profile))
                                    .map(String::stripTrailing)
                                    .collect(Collectors.joining("\n")));
        }
        return key.toString();
    }

    private static boolean isVersionCheck(LogEntry entry) {
        if (!entry.thread().equals("NeoForge Version Check")
                || !entry.logger().equals("ne.ne.fm.VersionChecker/")
                || entry.text().contains("java.lang.OutOfMemoryError")
                || erisOwned(entry)) {
            return false;
        }
        String message = entry.message().strip();
        // An INFO line with a continuation has unrelated output glued to it: keep it compared.
        return (entry.level().equals("INFO")
                        && entry.continuation().isEmpty()
                        && VERSION_CHECK_PROGRESS.matcher(message).matches())
                || (entry.level().equals("WARN") && message.equals(VERSION_CHECK_FAILED));
    }

    private static boolean isIronsLibTimeout(LogEntry entry) {
        return entry.level().equals("ERROR")
                && entry.thread().equals("iron431-patreon-service")
                && entry.logger().equals("io.redspace.ironslib.IronsLib/")
                && IRONS_LIB_TIMEOUT.matcher(entry.message().strip()).find();
    }

    private static boolean isPatreonLoaderDone(LogEntry entry) {
        return entry.level().equals("INFO")
                && entry.thread().equals(PATREON_LOADER_THREAD)
                && entry.logger().equals(PATREON_LOADER_LOGGER)
                && entry.message().strip().equals(PATREON_LOADER_DONE)
                && entry.continuation().isEmpty();
    }

    /** Eris's own events (its loggers, its packages) are never masked as network noise. */
    private static boolean erisOwned(LogEntry entry) {
        return entry.logger().toLowerCase(java.util.Locale.ROOT).startsWith("eris")
                || entry.text().contains("dev.brms.eris");
    }
}
