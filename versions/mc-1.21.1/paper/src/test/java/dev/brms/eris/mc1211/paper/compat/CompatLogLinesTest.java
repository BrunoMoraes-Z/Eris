// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper.compat;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.mc1211.paper.PaperYaml;
import dev.brms.eris.plugin.compat.CompatDecisions;
import dev.brms.eris.plugin.compat.CompatPolicy;
import dev.brms.eris.plugin.compat.CompatPolicy.ScanResult;
import dev.brms.eris.plugin.compat.CompatSettings;
import dev.brms.eris.plugin.loader.ClassReadLimits;
import dev.brms.eris.plugin.loader.NmsGrants;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The INFO lines of the compatibility pass describe the final decision (ADR-036 Amendment D). */
class CompatLogLinesTest {

    private static final String WORLDEDIT = "com.sk89q.worldedit.bukkit.WorldEditPlugin";
    private static final String SKINS = "net.skinsrestorer.bukkit.SRBukkitBootstrap";

    @TempDir Path root;

    private static CompatSettings settings(
            List<String> force, List<String> deny, List<String> identityDeny) {
        return new CompatSettings(
                true,
                NmsGrants.parse(force),
                NmsGrants.parse(deny),
                true,
                NmsGrants.none(),
                NmsGrants.parse(identityDeny));
    }

    private List<String> info(String name, String main, String version, CompatSettings settings)
            throws IOException {
        Path plugins = root.resolve(name + version);
        CompatJars.jar(plugins.resolve("p.jar"), name, main, version, Map.of());
        CompatJars.Log log = new CompatJars.Log();
        CompatPolicy.Scanner scanner = (jar, sha) -> new ScanResult(false, List.of());
        CompatLoader.decide(
                plugins, settings, PaperYaml.parser(), CompatDatabase.load(), scanner, log);
        return log.at("INFO");
    }

    private static CompatSettings auto() {
        return settings(List.of(), List.of(), List.of());
    }

    @Test
    void aDenyListThatDecidedGetsOneLine() throws IOException {
        assertThat(info("Any", "p.M", "1", settings(List.of(), List.of("Any"), List.of())))
                .singleElement()
                .asString()
                .contains("source: nms-deny");
        assertThat(info("Other", "p.M", "1", settings(List.of(), List.of(), List.of("Other"))))
                .singleElement()
                .asString()
                .contains("source: paper-identity-deny");
    }

    @Test
    void aForceAndDenyPairGetsOneLineFromThePass() throws IOException {
        assertThat(info("Any", "p.M", "1", settings(List.of("Any"), List.of(), List.of("Any"))))
                .singleElement()
                .asString()
                .contains("source: nms-plugins");
    }

    @Test
    void aDeniedPluginIsNotPresumedCompatible() throws IOException {
        List<String> lines =
                info(
                        "SkinsRestorer",
                        SKINS,
                        "15.12.9",
                        settings(List.of(), List.of("SkinsRestorer"), List.of("SkinsRestorer")));

        assertThat(lines).singleElement().asString().doesNotContain("presumes");
    }

    @Test
    void theSameVersionIsNotCalledNewer() throws IOException {
        assertThat(info("WorldEdit", WORLDEDIT, "7.3.9", auto()))
                .anyMatch(l -> l.contains("another build of the tested version 7.3.9"))
                .noneMatch(l -> l.contains("newer than"));
        assertThat(info("WorldEdit", WORLDEDIT, "7.4.0", auto()))
                .anyMatch(l -> l.contains("newer than the tested 7.3.9"));
    }

    @Test
    void aJarThatWasNotScannedIsNotSaidToBeDecidedByTheScan() throws IOException {
        Path plugins = root.resolve("big");
        CompatJars.jar(
                plugins.resolve("p.jar"),
                "WorldEdit",
                "fork.Main",
                "7.3.6",
                Map.of("p/Big.class", new byte[ClassReadLimits.ENTRY_BYTES + 1]));
        CompatJars.Log log = new CompatJars.Log();

        CompatLoader.decide(
                plugins,
                auto(),
                PaperYaml.parser(),
                CompatDatabase.load(),
                new CompatScanner(null),
                log);

        assertThat(log.at("INFO"))
                .anyMatch(l -> l.contains("could not be scanned"))
                .noneMatch(l -> l.contains("the scan decided"));
    }

    @Test
    void theDenyListsAreLoggedWithBothAutomaticModesOff() {
        CompatSettings off =
                new CompatSettings(
                        false,
                        NmsGrants.parse(List.of("Any")),
                        NmsGrants.parse(List.of("Any")),
                        false,
                        NmsGrants.none(),
                        NmsGrants.parse(List.of("Any")));

        assertThat(CompatDecisions.listsOnly(off).denyLines("Any"))
                .containsExactly(
                        "NMS grant for Any: none (source: nms-deny)",
                        "Paper identity for Any: no (source: paper-identity-deny)");
        assertThat(CompatDecisions.listsOnly(off).denyLines("Other")).isEmpty();
        assertThat(CompatDecisions.of(off, List.of(), Map.of()).denyLines("Any")).isEmpty();
    }

    @Test
    void noScanIsClaimedWhenNoneRan() throws IOException {
        assertThat(info("FastAsyncWorldEdit", WORLDEDIT, "2.12.2", auto()))
                .anyMatch(l -> l.contains("unknown build") && l.contains("no scan ran"))
                .noneMatch(l -> l.contains("the scan decided"));
        assertThat(info("WorldEdit", "fork.Main", "7.3.6", auto()))
                .anyMatch(l -> l.contains("the scan decided"));
    }
}
