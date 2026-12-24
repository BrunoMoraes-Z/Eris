// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class LogNormalizerTest {

    private static LogEntry only(String... lines) {
        List<LogEntry> entries = LogParser.parse(List.of(lines));
        assertThat(entries).hasSize(1);
        return entries.get(0);
    }

    @Test
    void timestampsAndThreadNamesDoNotAffectTheKey() {
        LogEntry a =
                only(
                        "[04:03:36] [Server thread/INFO] [minecraft/DedicatedServer]: Done (3.759s)! For help, type \"help\"");
        LogEntry b =
                only(
                        "[11:59:01] [Worker-Main-9/INFO] [minecraft/DedicatedServer]: Done (12.1s)! For help, type \"help\"");
        assertThat(LogNormalizer.key(a)).isEqualTo(LogNormalizer.key(b));
        assertThat(LogNormalizer.key(a))
                .isEqualTo(
                        "INFO [minecraft/DedicatedServer] Done (<duration>)! For help, type \"help\"");
    }

    @Test
    void absolutePathsUuidsAndDatesAreReplaced() {
        String text =
                LogNormalizer.normalizeText(
                        "Found C:\\Users\\x\\server\\mods\\a.jar and union:/C:/Users/x/lib.jar%2373!/ and"
                                + " /home/bob/server/world for 123e4567-e89b-12d3-a456-426614174000 at 2026-01-02 03:04:05");
        assertThat(text).isEqualTo("Found <path> and <path> and <path> for <uuid> at <time>");
    }

    @Test
    void versionNumbersAreKept() {
        assertThat(LogNormalizer.normalizeText("NeoForge 21.1.268 for MC 1.21.1"))
                .isEqualTo("NeoForge 21.1.268 for MC 1.21.1");
    }

    @Test
    void spawnProgressIsDroppedAndLaunchArgumentsAreMasked() {
        assertThat(
                        LogNormalizer.key(
                                only(
                                        "[04:03:34] [Worker-Main-9/INFO] [minecraft/LoggerChunkProgressListener]: Preparing spawn area: 2%")))
                .isEmpty();
        assertThat(
                        LogNormalizer.key(
                                only(
                                        "[04:03:24.132] [main/INFO] [Launcher/MODLAUNCHER]: ModLauncher running: args [--launchTarget, forgeserver, nogui] ")))
                .isEqualTo("INFO [Launcher/MODLAUNCHER] ModLauncher running: args <args>");
    }

    @Test
    void stackTracesKeepOnlyTheFirstLines() {
        LogEntry entry =
                only(
                        "[04:03:30] [main/ERROR] [minecraft/Settings]: Failed to load properties",
                        "java.nio.file.NoSuchFileException: server.properties",
                        "\tat java.base/sun.nio.fs.WindowsException.translateToIOException(WindowsException.java:85)",
                        "\tat other");
        assertThat(entry.isWarnOrWorse()).isTrue();
        assertThat(LogNormalizer.key(entry))
                .isEqualTo(
                        "ERROR [minecraft/Settings] Failed to load properties\n"
                                + "java.nio.file.NoSuchFileException: server.properties\n"
                                + "\tat java.base/sun.nio.fs.WindowsException.translateToIOException(WindowsException.java:85)");
    }

    @Test
    void log4jStatusLinesAreWarnings() {
        List<LogEntry> entries =
                LogParser.parse(
                        List.of(
                                "banner line",
                                "WARN StatusConsoleListener Advanced terminal features are not available",
                                "[04:03:26] [main/INFO] [x/]: hello"));
        assertThat(entries).extracting(LogEntry::level).containsExactly("RAW", "WARN", "INFO");
    }

    @Test
    void theScanOrderOfNestedLibrariesDoesNotMatter() {
        LogEntry a =
                only(
                        "[04:32:15.225] [main/INFO] [loading.moddiscovery.ModDiscoverer/SCAN]: Found library file \"json5-java-3.0.0.jar\" [parent: apollib-1.1.6-neoforge-21.1.jar, locator: jarinjar] ");
        LogEntry b =
                only(
                        "[04:30:58.757] [main/INFO] [loading.moddiscovery.ModDiscoverer/SCAN]: Found library file \"json5-java-3.0.0.jar\" [parent: apollib-1.2.0-neoforge-21.1.jar, locator: jarinjar] ");
        assertThat(LogNormalizer.key(a)).isEqualTo(LogNormalizer.key(b));
    }

    @Test
    void polyglotEngineOutputIsRawAndDoesNotAttachToTheEventBefore() {
        List<LogEntry> entries =
                LogParser.parse(
                        List.of(
                                "[08:32:23] [main/WARN] [mixin/]: Discarding @Unique method",
                                "[engine] WARNING: The TruffleAttach library could not be loaded",
                                "As a result, the optimized Truffle runtime is unavailable.",
                                "[08:32:24] [main/INFO] [x/]: next",
                                "[To redirect Truffle log output to a file use one of the options:",
                                "graaljs has been pre-loaded."));
        assertThat(entries)
                .extracting(LogEntry::level)
                .containsExactlyInAnyOrder("WARN", "RAW", "RAW", "INFO", "RAW", "RAW");
        assertThat(entries)
                .filteredOn(e -> !e.level().equals("RAW"))
                .allSatisfy(e -> assertThat(e.continuation()).isEmpty());
    }

    @Test
    void hashSetOrderIdentityHashesAndSplashesDoNotMatter() {
        assertThat(
                        modpackKey(
                                only(
                                        "[01:00:00] [main/INFO] [AlmostUnified/]: [AutoHiding] Hiding 3/4 items for tag '#c:x' -> [b, c, a]")))
                .isEqualTo(
                        modpackKey(
                                only(
                                        "[02:00:00] [main/INFO] [AlmostUnified/]: [AutoHiding] Hiding 3/4 items for tag '#c:x' -> [a, b, c]")));
        assertThat(
                        modpackKey(
                                only(
                                        "[01:00:00] [main/ERROR] [AlmostUnified/]: m:x is bound to multiple stone variant tags: TagKey[a / b] and TagKey[a / c]")))
                .isEqualTo(
                        modpackKey(
                                only(
                                        "[01:00:00] [main/ERROR] [AlmostUnified/]: m:x is bound to multiple stone variant tags: TagKey[a / c] and TagKey[a / b]")));
        assertThat(
                        modpackText(
                                "Block{a:b} (hash=-12) CDPRuntimeRecipeProvider@2313a7c5 took 12 milliseconds in 1.5 \u00b5s and 2.0 ?s"))
                .isEqualTo(
                        "Block{a:b} (hash=<n>) CDPRuntimeRecipeProvider@<id> took <duration> in <duration> and <duration>");
        assertThat(modpackText("Loaded 100617 recipes")).isEqualTo("Loaded <n> recipes");
        assertThat(modpackText("Loaded 161 recipes for 16 crafters"))
                .isEqualTo("Loaded 161 recipes for 16 crafters");
        assertThat(modpackText("99473 out of 109594 recipes were loaded for unification."))
                .isEqualTo("<n> out of <n> recipes were loaded for unification.");
        assertThat(modpackText("Found 98,660 recipes (skipped 10,093) in 5 s"))
                .isEqualTo("Found <n> recipes (skipped 10,093) in <duration>");
        assertThat(modpackKey(only("[01:00:00] [main/INFO] [owo/]: Snakes are funny")))
                .isEqualTo(modpackKey(only("[01:00:00] [main/INFO] [owo/]: remember to update")));
    }

    /** ModernFix switches from seconds to minutes when a boot is slow. */
    @Test
    void aDurationInMinutesMatchesTheSameLineInSeconds() {
        assertThat(modpackText("Initial datapack load took 1.220 min"))
                .isEqualTo(modpackText("Initial datapack load took 50.36 s"))
                .isEqualTo("Initial datapack load took <duration>");
        assertThat(modpackText("5 minecarts")).isEqualTo("5 minecarts");
    }

    /** Observed on ATM10: official NeoForge logged 48 ticks and Eris 40, for the same WARN. */
    @Test
    void theOverloadWarningMatchesWhateverItsTickCount() {
        String text = "Can't keep up! Is the server overloaded? Running %s or %d ticks behind";
        assertThat(modpackText(String.format(text, "2403ms", 48)))
                .isEqualTo(modpackText(String.format(text, "2010ms", 40)))
                .isEqualTo(
                        "Can't keep up! Is the server overloaded? Running <duration> or <n> ticks behind");
    }

    @Test
    void identityKeyedDumpRowsAreDropped() {
        assertThat(
                        modpackKey(
                                only(
                                        "[01:00:00] [main/INFO] [co.br.ne.NeoVitae/]:   - Block{neovitae:rune_speed} (hash=684973734) -> [SPEED]")))
                .isEmpty();
    }

    @Test
    void parallelInitialisationArtifactsAreMasked() {
        assertThat(
                        modpackText(
                                "Registered region ars_nouveau:overworld to index 6 for type OVERWORLD"))
                .isEqualTo(
                        "Registered region ars_nouveau:overworld to index <n> for type OVERWORLD");
        assertThat(
                        modpackKey(
                                only(
                                        "[01:00:00] [main/INFO] [KubeJS/]: Added bindings for script type SERVER from mod 'almostunified': [AlmostUnified]")))
                .isEmpty();
    }

    @Test
    void ironsLibHttpTimeoutsAreMaskedOnlyOnItsOwnThreadAndLogger() {
        String line =
                "[01:00:00] [iron431-patreon-service/ERROR] [io.redspace.ironslib.IronsLib/]: Failed to handle Data response: java.net.http.HttpConnectTimeoutException: HTTP connect timed out";
        assertThat(modpackKey(only(line))).isEmpty();
        assertThat(
                        modpackKey(
                                only(
                                        line.replace(
                                                "HttpConnectTimeoutException: HTTP connect timed out",
                                                "HttpTimeoutException: request timed out"))))
                .isEmpty();
        assertThat(
                        modpackKey(
                                only(
                                        line.replace(
                                                "java.net.http.HttpConnectTimeoutException",
                                                "java.util.concurrent.TimeoutException"))))
                .isEmpty();
        // The same exception from another logger, another thread or another level is compared.
        assertThat(modpackKey(only(line.replace("io.redspace.ironslib.IronsLib/", "other.Mod/"))))
                .isNotEmpty();
        assertThat(modpackKey(only(line.replace("iron431-patreon-service", "main")))).isNotEmpty();
        assertThat(modpackKey(only(line.replace("/ERROR]", "/WARN]")))).isNotEmpty();
        assertThat(
                        modpackKey(
                                only(
                                        line.replace(
                                                "Failed to handle Data response",
                                                "Failed to load"))))
                .isNotEmpty();
        assertThat(LogNormalizer.key(only(line))).isNotEmpty();
    }

    @Test
    void networkFailuresAreNotCompared() {
        assertThat(
                        modpackKey(
                                only(
                                        "[01:00:00] [t/ERROR] [io.re.ir.IronsLib/]: Failed to handle Data response: java.net.ConnectException")))
                .isEmpty();
        assertThat(
                        modpackKey(
                                only(
                                        "[01:00:00] [t/ERROR] [mojang/Key]: Failed to request key",
                                        "com.mojang.authlib.exceptions.MinecraftClientException: Failed due to Connect timed out")))
                .isEmpty();
        assertThat(modpackKey(only("[01:00:00] [t/ERROR] [x/]: A real failure"))).isNotEmpty();
    }

    @Test
    void astralSorceryPatreonLineIsMaskedOnlyInTheModpackProfileAndOnlyExactly() {
        String line =
                "[01:00:00] [Astral Sorcery Patreon Data Loader/INFO] [Astral Sorcery/]: Finished loading patreon effects.";
        assertThat(modpackKey(only(line))).isEmpty();
        assertThat(LogNormalizer.key(only(line))).isNotEmpty();
        // Another thread, logger, level or text is still compared.
        assertThat(modpackKey(only(line.replace("Astral Sorcery Patreon Data Loader", "main"))))
                .isNotEmpty();
        assertThat(modpackKey(only(line.replace("[Astral Sorcery/]", "[Other Mod/]"))))
                .isNotEmpty();
        assertThat(modpackKey(only(line.replace("/INFO]", "/WARN]")))).isNotEmpty();
        assertThat(modpackKey(only(line.replace("Finished loading", "Skipped loading"))))
                .isNotEmpty();
    }

    private static String modpackKey(LogEntry entry) {
        return LogNormalizer.key(entry, LogNormalizer.Profile.MODPACK);
    }

    private static String modpackText(String text) {
        return LogNormalizer.normalizeText(text, LogNormalizer.Profile.MODPACK);
    }

    @Test
    void theStrictProfileKeepsWhatOnlyAModpackMayMask() {
        // Eris's own network errors, hashes and "Loaded plugins" lists stay comparable.
        assertThat(
                        LogNormalizer.key(
                                only(
                                        "[01:00:00] [t/ERROR] [eris/]: Cannot reach x: java.net.ConnectException")))
                .isNotEmpty();
        assertThat(
                        LogNormalizer.key(
                                only(
                                        "[01:00:00] [t/ERROR] [x/]: Failed: java.net.ConnectException")))
                .isNotEmpty();
        assertThat(
                        modpackKey(
                                only(
                                        "[01:00:00] [t/ERROR] [eris/]: Cannot reach x: java.net.ConnectException")))
                .isNotEmpty();
        assertThat(LogNormalizer.normalizeText("Provider@2313a7c5 (hash=12)"))
                .isEqualTo("Provider@2313a7c5 (hash=12)");
        assertThat(modpackText("Provider@2313a7c5 (hash=12)"))
                .isEqualTo("Provider@2313a7c5 (hash=12)");
        assertThat(modpackKey(only("[01:00:00] [t/INFO] [eris/]: Loaded plugins: b, a")))
                .isEqualTo("INFO [eris/] Loaded plugins: b, a");
        assertThat(modpackKey(only("[01:00:00] [t/INFO] [AlmostUnified/]: Loaded plugins: b, a")))
                .isEqualTo("INFO [AlmostUnified/] Loaded plugins: a, b");
    }

    private static final String CHECKER = "ne.ne.fm.VersionChecker/";

    private static String versionKey(
            String thread, String level, String logger, String message, String... continuation) {
        return modpackKey(new LogEntry(level, thread, logger, message, List.of(continuation)));
    }

    @Test
    void neoForgeVersionCheckLinesAreNotCompared() {
        String thread = "NeoForge Version Check";
        assertThat(versionKey(thread, "INFO", CHECKER, "[create] Starting version check at x"))
                .isEmpty();
        assertThat(
                        versionKey(
                                thread,
                                "INFO",
                                CHECKER,
                                "[create] Found status: OUTDATED Current: 6.0.10 Target: 6.0.11"))
                .isEmpty();
        assertThat(
                        versionKey(
                                thread,
                                "WARN",
                                CHECKER,
                                "Failed to process update information",
                                "com.google.gson.JsonSyntaxException: not JSON"))
                .isEmpty();
    }

    @Test
    void everythingThatOnlyResemblesAVersionCheckStaysCompared() {
        String thread = "NeoForge Version Check";
        String line = "[create] Starting version check at x";
        assertThat(versionKey("main", "INFO", CHECKER, line)).isNotEmpty();
        assertThat(versionKey(thread, "INFO", "create/", line)).isNotEmpty();
        assertThat(versionKey(thread, "WARN", CHECKER, line)).isNotEmpty();
        assertThat(versionKey(thread, "ERROR", CHECKER, "Failed to process update information"))
                .isNotEmpty();
        assertThat(versionKey(thread, "INFO", CHECKER, line, "glued output")).isNotEmpty();
        String disabled = "Global NeoForge version check system disabled, no further processing.";
        assertThat(versionKey(thread, "INFO", CHECKER, disabled)).isNotEmpty();
        assertThat(versionKey(thread, "INFO", CHECKER, "[create] Something else")).isNotEmpty();
        assertThat(
                        versionKey(
                                thread,
                                "WARN",
                                CHECKER,
                                "Failed to process update information",
                                "java.lang.OutOfMemoryError: Java heap space"))
                .isNotEmpty();
        assertThat(
                        versionKey(
                                thread,
                                "WARN",
                                CHECKER,
                                "Failed to process update information",
                                "java.lang.IllegalStateException",
                                "\tat dev.brms.eris.platform.Hook.run(Hook.java:1)"))
                .isNotEmpty();
        assertThat(LogNormalizer.key(new LogEntry("INFO", thread, CHECKER, line, List.of())))
                .as("strict profile")
                .isNotEmpty();
    }
}
