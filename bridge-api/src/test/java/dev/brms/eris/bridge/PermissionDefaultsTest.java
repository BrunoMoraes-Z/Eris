// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class PermissionDefaultsTest {

    private static final UUID SUBJECT = UUID.randomUUID();

    private static PermissionProvider answering(Tri answer) {
        return (subject, node) -> answer;
    }

    private static PermissionNodeSpec spec(PermissionDefault value, ProviderKind owner) {
        return new PermissionNodeSpec("n", "", value, owner);
    }

    @Test
    void orderIsNormalisedToEndWithDefault() {
        assertThat(new PermissionOrder(List.of(ProviderKind.PLUGIN)).order())
                .containsExactly(ProviderKind.PLUGIN, ProviderKind.DEFAULT);
        assertThat(new PermissionOrder(List.of()).order()).containsExactly(ProviderKind.DEFAULT);
        assertThat(
                        new PermissionOrder(
                                        List.of(
                                                ProviderKind.DEFAULT,
                                                ProviderKind.MOD,
                                                ProviderKind.PLUGIN))
                                .order())
                .containsExactly(ProviderKind.MOD, ProviderKind.PLUGIN, ProviderKind.DEFAULT);
        assertThatThrownBy(() -> new PermissionOrder(List.of(ProviderKind.MOD, ProviderKind.MOD)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void severalProvidersOfOneKindFirstDefinedAnswerWins() {
        List<PermissionProvider> plugins =
                Arrays.asList(
                        answering(Tri.UNDEFINED), null, answering(Tri.FALSE), answering(Tri.TRUE));
        Function<ProviderKind, List<PermissionProvider>> byKind =
                kind -> kind == ProviderKind.PLUGIN ? plugins : null;
        assertThat(PermissionOrder.FOR_PLUGIN_NODES.resolve(SUBJECT, "a", byKind))
                .isEqualTo(Tri.FALSE);

        List<PermissionProvider> reversed = new ArrayList<>(plugins);
        java.util.Collections.reverse(reversed);
        assertThat(
                        PermissionOrder.FOR_PLUGIN_NODES.resolve(
                                SUBJECT,
                                "a",
                                kind -> kind == ProviderKind.PLUGIN ? reversed : null))
                .isEqualTo(Tri.TRUE);
    }

    @Test
    void missingKindsAreTolerated() {
        Map<ProviderKind, List<PermissionProvider>> none = Map.of();
        assertThat(PermissionOrder.FOR_MOD_NODES.resolve(SUBJECT, "a", none::get))
                .isEqualTo(Tri.UNDEFINED);
    }

    @Test
    void defaultAnswerForRegisteredNodes() {
        for (ProviderKind owner : List.of(ProviderKind.PLUGIN, ProviderKind.MOD)) {
            assertThat(
                            PermissionDefaults.answer(
                                    Optional.of(spec(PermissionDefault.TRUE, owner)), false))
                    .isEqualTo(Tri.TRUE);
            assertThat(
                            PermissionDefaults.answer(
                                    Optional.of(spec(PermissionDefault.FALSE, owner)), true))
                    .isEqualTo(Tri.FALSE);
            assertThat(
                            PermissionDefaults.answer(
                                    Optional.of(spec(PermissionDefault.OP, owner)), true))
                    .isEqualTo(Tri.TRUE);
            assertThat(
                            PermissionDefaults.answer(
                                    Optional.of(spec(PermissionDefault.OP, owner)), false))
                    .isEqualTo(Tri.FALSE);
            assertThat(
                            PermissionDefaults.answer(
                                    Optional.of(spec(PermissionDefault.NOT_OP, owner)), true))
                    .isEqualTo(Tri.FALSE);
            assertThat(
                            PermissionDefaults.answer(
                                    Optional.of(spec(PermissionDefault.NOT_OP, owner)), false))
                    .isEqualTo(Tri.TRUE);
        }
    }

    @Test
    void defaultAnswerForUnregisteredNodesFollowsOpStatus() {
        assertThat(PermissionDefaults.answer(Optional.empty(), true)).isEqualTo(Tri.TRUE);
        assertThat(PermissionDefaults.answer(Optional.empty(), false)).isEqualTo(Tri.FALSE);
    }

    @Test
    void ownerSelectsTheOrder() {
        PermissionOrder plugin = PermissionOrder.FOR_PLUGIN_NODES;
        PermissionOrder mod = PermissionOrder.FOR_MOD_NODES;
        assertThat(
                        PermissionDefaults.orderFor(
                                Optional.of(spec(PermissionDefault.OP, ProviderKind.MOD)),
                                plugin,
                                mod))
                .isSameAs(mod);
        assertThat(
                        PermissionDefaults.orderFor(
                                Optional.of(spec(PermissionDefault.OP, ProviderKind.PLUGIN)),
                                plugin,
                                mod))
                .isSameAs(plugin);
        assertThat(PermissionDefaults.orderFor(Optional.empty(), plugin, mod)).isSameAs(plugin);
    }

    @Test
    void explicitFalseBeatsOp() {
        Map<ProviderKind, List<PermissionProvider>> providers =
                Map.of(
                        ProviderKind.MOD, List.of(answering(Tri.FALSE)),
                        ProviderKind.DEFAULT,
                                List.of((s, n) ->
                                        PermissionDefaults.answer(Optional.empty(), true)));
        assertThat(PermissionOrder.FOR_PLUGIN_NODES.resolve(SUBJECT, "a", providers::get))
                .isEqualTo(Tri.FALSE);
    }

    @Test
    void opSurvivesSilentPluginAndModProviders() {
        Map<ProviderKind, List<PermissionProvider>> providers =
                Map.of(
                        ProviderKind.PLUGIN, List.of(answering(Tri.UNDEFINED)),
                        ProviderKind.MOD, List.of(answering(Tri.UNDEFINED)),
                        ProviderKind.DEFAULT,
                                List.of((s, n) ->
                                        PermissionDefaults.answer(Optional.empty(), true)));
        assertThat(PermissionOrder.FOR_MOD_NODES.resolve(SUBJECT, "a", providers::get))
                .isEqualTo(Tri.TRUE);
    }
}
