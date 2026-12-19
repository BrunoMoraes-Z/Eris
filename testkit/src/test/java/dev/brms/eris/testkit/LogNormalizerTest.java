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
}
