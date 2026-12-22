// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper.compat;

import static dev.brms.eris.mc1211.paper.compat.CompatJars.MINECRAFT;
import static dev.brms.eris.mc1211.paper.compat.CompatJars.clazz;
import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.mc1211.paper.PaperPluginBinding;
import dev.brms.eris.plugin.BuiltIn;
import dev.brms.eris.plugin.compat.CompatDecisions;
import dev.brms.eris.plugin.compat.CompatSettings;
import dev.brms.eris.plugin.loader.NmsGrants;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** ADR-036 Amendment D: grants come from the load plan, keyed by the exact plugin name. */
class CompatLoadPlanTest {

    @TempDir Path root;

    private static CompatSettings auto(NmsGrants force, NmsGrants deny) {
        // The same names are forced to the Paper identity, so that it shows too.
        return new CompatSettings(true, force, deny, true, force, NmsGrants.none());
    }

    private static NmsGrants names(String... names) {
        return NmsGrants.parse(List.of(names));
    }

    private Path plugins() {
        return root.resolve("plugins");
    }

    private void needy(String file, String name, String main) throws IOException {
        CompatJars.jar(
                plugins().resolve(file),
                name,
                main,
                "1",
                Map.of("p/M.class", clazz("p/M", MINECRAFT)));
    }

    private CompatDecisions run(CompatSettings settings, Set<BuiltIn> builtIns) {
        return new PaperPluginBinding().compat(plugins(), settings, builtIns, new CompatJars.Log());
    }

    private static void assertNoFacade(CompatDecisions decisions) {
        assertThat(decisions.anyNms()).isFalse();
        assertThat(decisions.nmsGrants().isEmpty()).isTrue();
        assertThat(decisions.anyIdentity()).isFalse();
    }

    @Test
    void aRefusedBuiltInTurnsNothingOn() throws IOException {
        needy("spark.jar", "spark", "me.lucko.Spark");
        BuiltIn spark = new BuiltIn("spark", "me.lucko.Spark", "refused");

        assertNoFacade(run(auto(names("spark"), NmsGrants.none()), Set.of(spark)));
    }

    @Test
    void aMissingRequiredDependencyTurnsNothingOn() throws IOException {
        CompatJars.zip(
                plugins().resolve("a.jar"),
                Map.of(
                        "plugin.yml",
                        "name: A\nversion: '1'\nmain: p.M\ndepend: [Nothing]\n"
                                .getBytes(StandardCharsets.UTF_8),
                        "p/M.class",
                        clazz("p/M", MINECRAFT)));

        assertNoFacade(run(auto(names("A"), NmsGrants.none()), Set.of()));
    }

    @Test
    void theSecondJarOfADuplicateNameDecidesNothing() throws IOException {
        CompatJars.jar(plugins().resolve("a.jar"), "Same", "p.M", "1", Map.of());
        needy("b.jar", "Same", "p.M");

        assertNoFacade(run(auto(NmsGrants.none(), NmsGrants.none()), Set.of()));
    }

    @Test
    void aNameThatDiffersOnlyInCaseInheritsNothing() throws IOException {
        needy("a.jar", "Needy", "p.M");
        CompatJars.jar(plugins().resolve("b.jar"), "needy", "x.Other", "1", Map.of());

        CompatDecisions decisions = run(auto(NmsGrants.none(), NmsGrants.none()), Set.of());

        assertThat(decisions.nms("Needy")).isTrue();
        assertThat(decisions.nms("needy")).isFalse();
        assertThat(decisions.nmsGrants().granted("Needy")).isTrue();
        assertThat(decisions.nmsGrants().granted("needy")).isFalse();
    }

    @Test
    void listsMatchNamesWithSpaces() throws IOException {
        needy("a.jar", "My Plugin", "p.M");

        CompatDecisions denied = run(auto(NmsGrants.none(), names("My Plugin")), Set.of());

        assertThat(denied.nms("My_Plugin")).isFalse();
        assertThat(denied.anyNms()).isFalse();
        assertThat(names("my plugin").granted("My_Plugin")).isTrue();
    }
}
