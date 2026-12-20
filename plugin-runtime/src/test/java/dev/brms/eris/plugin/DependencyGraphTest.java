// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.plugin.descriptor.DescriptorFormat;
import dev.brms.eris.plugin.descriptor.LoadOrder;
import dev.brms.eris.plugin.descriptor.LoadStage;
import dev.brms.eris.plugin.descriptor.PluginDependency;
import dev.brms.eris.plugin.descriptor.PluginDescriptor;
import dev.brms.eris.plugin.graph.DependencyGraph;
import dev.brms.eris.plugin.graph.LoadPlan;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DependencyGraphTest {

    static PluginDescriptor plugin(String name, PluginDependency... deps) {
        return plugin(name, List.of(), deps);
    }

    static PluginDescriptor plugin(String name, List<String> provides, PluginDependency... deps) {
        return new PluginDescriptor(
                DescriptorFormat.BUKKIT,
                name,
                "1",
                "x.Main",
                "",
                "",
                List.of(),
                "",
                "",
                LoadStage.POSTWORLD,
                "",
                "",
                List.of(deps),
                provides,
                Map.of(),
                Map.of(),
                "",
                List.of());
    }

    static PluginDependency before(String name, boolean required) {
        return new PluginDependency(name, LoadOrder.BEFORE, required, true, false);
    }

    static List<String> names(LoadPlan plan) {
        return plan.order().stream().map(PluginDescriptor::name).toList();
    }

    @Test
    void ordersDependenciesFirstAndBreaksTiesByName() {
        LoadPlan plan =
                DependencyGraph.plan(
                        List.of(
                                plugin("Zed", before("Core", true)),
                                plugin("Core"),
                                plugin("Alpha", before("Zed", false)),
                                plugin("Beta")));

        assertThat(names(plan)).containsExactly("Beta", "Core", "Zed", "Alpha");
        assertThat(plan.rejected()).isEmpty();
    }

    @Test
    void afterAndLoadBeforeInvertTheEdge() {
        LoadPlan plan =
                DependencyGraph.plan(
                        List.of(
                                plugin(
                                        "A",
                                        new PluginDependency(
                                                "B", LoadOrder.AFTER, false, false, false)),
                                plugin("B")));

        assertThat(names(plan)).containsExactly("A", "B");
    }

    @Test
    void omitAddsNoOrdering() {
        LoadPlan plan =
                DependencyGraph.plan(
                        List.of(
                                plugin(
                                        "Z",
                                        new PluginDependency(
                                                "A", LoadOrder.OMIT, true, true, false)),
                                plugin("A")));

        assertThat(names(plan)).containsExactly("A", "Z");
    }

    @Test
    void missingRequiredRejectsTransitively() {
        LoadPlan plan =
                DependencyGraph.plan(
                        List.of(
                                plugin("A", before("Ghost", true)),
                                plugin("B", before("A", true)),
                                plugin("C", before("B", false)),
                                plugin("D", before("Ghost2", false))));

        assertThat(names(plan)).containsExactly("C", "D");
        assertThat(plan.rejected()).containsKeys("A", "B");
        assertThat(plan.rejected().get("A")).contains("Ghost");
        assertThat(plan.rejected().get("B")).contains("cannot load");
    }

    @Test
    void detectsCyclesAndKeepsInnocentPlugins() {
        LoadPlan plan =
                DependencyGraph.plan(
                        List.of(
                                plugin("A", before("B", true)),
                                plugin("B", before("C", true)),
                                plugin("C", before("A", true)),
                                plugin("Dependent", before("A", false)),
                                plugin("Free")));

        assertThat(plan.rejected()).containsKeys("A", "B", "C");
        assertThat(plan.rejected().get("A")).startsWith("dependency cycle: A -> ");
        assertThat(names(plan)).containsExactlyInAnyOrder("Dependent", "Free");
    }

    @Test
    void providesSatisfiesDependencies() {
        LoadPlan plan =
                DependencyGraph.plan(
                        List.of(
                                plugin("Client", before("Vault", true)),
                                plugin("Impl", List.of("Vault"))));

        assertThat(names(plan)).containsExactly("Impl", "Client");
    }

    @Test
    void duplicateNamesAreRejected() {
        List<PluginDescriptor> input = new ArrayList<>(List.of(plugin("A"), plugin("A")));
        LoadPlan plan = DependencyGraph.plan(input);

        assertThat(names(plan)).containsExactly("A");
        assertThat(plan.rejected()).containsKey("A");
    }

    @Test
    void aProvidedNameSatisfiesARequiredDependencyWithoutAnEdge() {
        LoadPlan plan =
                DependencyGraph.plan(
                        List.of(plugin("User", before("spark", true))), java.util.Set.of("spark"));

        assertThat(names(plan)).containsExactly("User");
        assertThat(plan.rejected()).isEmpty();
        assertThat(names(DependencyGraph.plan(List.of(plugin("User", before("spark", true))))))
                .isEmpty();
    }
}
