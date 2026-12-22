// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.PlibSupport.Run;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * ADR-036 Amendment C.6 on real boots: the negotiation guard is armed, and the Spigot remap stage
 * exists, only when some plugin holds a <em>full</em> grant. Three sets, each with a client that
 * stalls in CONFIGURATION (the {@link NegotiationGuardTest} scenario): facade-only (LuckPerms),
 * full (ProtocolLib) and mixed.
 *
 * <p>The evidence for the stage is a denied, Spigot-mapped fixture: only a stage says that it
 * "looks Spigot-mapped" and is not remapped.
 */
class FacadeTierBootTest {

    private static final String GUARD = "has been in the CONFIGURATION phase";
    private static final String STAGE = "Plugin NmsUngranted looks Spigot-mapped";

    private static Run<String> boot(String name, boolean luckPerms, boolean protocolLib)
            throws Exception {
        List<Path> plugins = new ArrayList<>();
        plugins.add(TestEnvironment.nmsUngrantedPlugin());
        if (luckPerms) {
            plugins.add(TestEnvironment.luckPermsPlugin());
        }
        Map<String, String> files = new java.util.HashMap<>();
        files.put("eris.toml", "[plugins]\nnms-deny = ['NmsUngranted']\n");
        if (protocolLib) {
            plugins.add(TestEnvironment.protocolLibPlugin());
            plugins.add(TestEnvironment.plibProbePlugin());
            files.put("plugins/ProtocolLib/config.yml", PlibSupport.PLIB_CONFIG);
            files.put("plugins/PlibProbe/config.yml", "mode: observe\n");
        }
        Run<String> run =
                PlibSupport.runEris(
                        name,
                        plugins,
                        files,
                        List.of(),
                        List.of(),
                        directory -> {
                            if (luckPerms) {
                                LuckPermsDifferentialTest.seedLibraries(directory);
                            }
                        },
                        NegotiationGuardTest::scenario);
        assertThat(run.result()).startsWith("false stalled");
        assertThat(run.exit()).isZero();
        run.log().stream()
                .filter(l -> l.contains(GUARD) || l.contains("facade is on") || l.contains(STAGE))
                .forEach(l -> System.out.println("TIER " + name + ": " + l));
        return run;
    }

    private static List<String> matching(Run<?> run, String marker) {
        return run.log().stream().filter(l -> l.contains(marker)).toList();
    }

    private static Path serverFile(String name, String relative) {
        return Path.of(System.getProperty("eris.test.work"), "servers", name).resolve(relative);
    }

    private static List<String> remapped(String name) {
        Path directory = serverFile(name, ".eris/remapped");
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(directory)) {
            return files.map(f -> f.getFileName().toString()).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Test
    void aFacadeOnlySetArmsNoGuardAndBuildsNoStage() throws Exception {
        Run<String> run = boot("tier-facade-only", true, false);

        assertThat(matching(run, "facade is on"))
                .singleElement()
                .asString()
                .contains("luckperms (facade-only)");
        assertThat(matching(run, GUARD)).isEmpty();
        assertThat(matching(run, STAGE)).isEmpty();
        assertThat(serverFile("tier-facade-only", ".eris/mappings")).doesNotExist();
        assertThat(remapped("tier-facade-only")).isEmpty();
    }

    @Test
    void aFullGrantArmsTheGuardAndBuildsTheStage() throws Exception {
        Run<String> run = boot("tier-full", false, true);

        assertThat(matching(run, GUARD)).singleElement().asString().contains("[ProtocolLib]");
        assertThat(matching(run, STAGE)).isNotEmpty();
    }

    @Test
    void aMixedSetArmsTheGuardForTheFullGrantOnly() throws Exception {
        Run<String> run = boot("tier-mixed", true, true);

        assertThat(matching(run, "facade is on"))
                .singleElement()
                .asString()
                .contains("luckperms (facade-only)", "protocollib");
        assertThat(matching(run, GUARD))
                .singleElement()
                .asString()
                .contains("[ProtocolLib]")
                .doesNotContainIgnoringCase("luckperms");
        assertThat(matching(run, STAGE)).isNotEmpty();
        assertThat(remapped("tier-mixed")).noneMatch(file -> file.startsWith("LuckPerms"));
    }
}
