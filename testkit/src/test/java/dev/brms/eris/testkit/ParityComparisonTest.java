// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ParityComparisonTest {

    private static final List<String> OFFICIAL =
            List.of(
                    "[00:00:01] [main/INFO] [loading.moddiscovery.ModDiscoverer/]: ",
                    "     Mod List:",
                    "\t\tName Version (Mod Id)",
                    "",
                    "\t\tMinecraft 1.21.1 (minecraft)",
                    "\t\tNeoForge 21.1.268 (neoforge) ",
                    "[00:00:02] [Server thread/INFO] [minecraft/DedicatedServer]: Done (3.7s)! For help, type \"help\"");

    private static List<String> withPlatform() {
        List<String> lines = new ArrayList<>(OFFICIAL);
        lines.add(
                0,
                "[00:00:00] [main/INFO] [loading.moddiscovery.ModDiscoverer/SCAN]: Found mod file \"eris-platform-1.0.0.jar\" [locator: maven libs, reader: mod manifest] ");
        lines.add(6, "\t\tEris 1.0.0 (eris)");
        lines.add(
                "[00:00:02] [modloading-worker-0/INFO] [eris/]: Eris 1.0.0 platform loaded (Minecraft 1.21.1, NeoForge 21.1.268)");
        return lines;
    }

    @Test
    void thePlatformLinesAreTheOnlyAllowedDifference() {
        ParityComparison result =
                ParityComparison.compare(
                        LogParser.parse(OFFICIAL), LogParser.parse(withPlatform()), true);
        assertThat(result.platformLinesSeen()).isEqualTo(ParityComparison.PLATFORM_LINES);
        assertThat(result.isClean()).as(result.toString()).isTrue();
    }

    @Test
    void withoutThePlatformNoDifferenceIsAllowed() {
        ParityComparison result =
                ParityComparison.compare(
                        LogParser.parse(OFFICIAL), LogParser.parse(withPlatform()), false);
        assertThat(result.isClean()).isFalse();
        assertThat(result.platformLinesSeen()).isZero();
    }

    @Test
    void aNewWarningIsReportedAsAProblem() {
        List<String> eris = withPlatform();
        eris.add("[00:00:03] [Server thread/WARN] [minecraft/Thing]: something odd");
        ParityComparison result =
                ParityComparison.compare(LogParser.parse(OFFICIAL), LogParser.parse(eris), true);
        assertThat(result.newProblems()).containsExactly("WARN [minecraft/Thing] something odd");
    }

    @Test
    void aMissingLineIsReported() {
        List<String> eris = withPlatform();
        eris.removeIf(line -> line.contains("Done ("));
        ParityComparison result =
                ParityComparison.compare(LogParser.parse(OFFICIAL), LogParser.parse(eris), true);
        assertThat(result.missing()).hasSize(1);
    }

    @Test
    void theMixinCompatibilityLineIsNoLongerAllowed() {
        List<String> eris = withPlatform();
        eris.add("[00:00:01] [main/INFO] [mixin/]: Compatibility level set to JAVA_21 ");
        ParityComparison with =
                ParityComparison.compare(LogParser.parse(OFFICIAL), LogParser.parse(eris), true);
        assertThat(with.extra())
                .containsExactly("INFO [mixin/] Compatibility level set to JAVA_21");
    }

    /** Linux colours the early console lines even on a pipe; the Windows console does not. */
    @Test
    void ansiColouredLinuxConsoleLinesParseLikeThePlainOnes() {
        List<String> coloured = new ArrayList<>();
        for (String line : withPlatform()) {
            boolean early = line.startsWith("[00:00:0") && !line.contains("modloading-worker");
            coloured.add(early ? "\u001B[m\u001B[32m" + line : line);
        }
        List<String> officialColoured = new ArrayList<>();
        for (String line : OFFICIAL) {
            officialColoured.add(line.startsWith("[00:00:01]") ? "\u001B[32m" + line : line);
        }
        ParityComparison result =
                ParityComparison.compare(
                        LogParser.parse(officialColoured), LogParser.parse(coloured), true);
        assertThat(result.platformLinesSeen()).isEqualTo(ParityComparison.PLATFORM_LINES);
        assertThat(result.isClean()).as(result.toString()).isTrue();
    }
}
