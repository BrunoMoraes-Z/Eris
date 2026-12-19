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
    private static final Pattern DURATION = Pattern.compile("\\b\\d+(?:\\.\\d+)?\\s?(?:ms|s)\\b");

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

    private LogNormalizer() {}

    /** Replaces everything that differs between runs of the same server with placeholders. */
    public static String normalizeText(String text) {
        String result = WINDOWS_PATH.matcher(text).replaceAll("<path>");
        result = UNIX_PATH.matcher(result).replaceAll("<path>");
        result = DATE_TIME.matcher(result).replaceAll("<time>");
        result = UUID_TEXT.matcher(result).replaceAll("<uuid>");
        result = DURATION_LIST.matcher(result).replaceAll("<durations>");
        result = DURATION.matcher(result).replaceAll("<duration>");
        return result;
    }

    /**
     * The comparison key of an event, or an empty string for events that are nondeterministic by
     * nature (spawn area progress).
     */
    public static String key(LogEntry entry) {
        if (SPAWN_PROGRESS.matcher(entry.message()).find()) {
            return "";
        }
        String message = entry.message().strip();
        if (LAUNCH_ARGS.matcher(message).matches()) {
            // The launch arguments differ by design (Eris adds the platform mod and its Maven
            // root).
            message = "ModLauncher running: args <args>";
        }
        message = NESTED_PARENT.matcher(message).replaceFirst("$1 [parent: <any>, ");
        List<String> extra =
                entry.isWarnOrWorse()
                        ? entry.continuation().stream().limit(KEPT_LINES_FOR_PROBLEMS).toList()
                        : entry.continuation();
        StringBuilder key =
                new StringBuilder(entry.level()).append(" [").append(entry.logger()).append("] ");
        key.append(normalizeText(message));
        if (!extra.isEmpty()) {
            key.append('\n')
                    .append(
                            extra.stream()
                                    .map(LogNormalizer::normalizeText)
                                    .map(String::stripTrailing)
                                    .collect(Collectors.joining("\n")));
        }
        return key.toString();
    }
}
