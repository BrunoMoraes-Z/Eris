// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PermissionOrderTest {

    private static final UUID SUBJECT = UUID.randomUUID();

    private static Tri resolve(PermissionOrder order, Tri plugin, Tri mod, Tri def) {
        Map<ProviderKind, List<PermissionProvider>> providers =
                Map.of(
                        ProviderKind.PLUGIN, List.<PermissionProvider>of((u, n) -> plugin),
                        ProviderKind.MOD, List.<PermissionProvider>of((u, n) -> mod),
                        ProviderKind.DEFAULT, List.<PermissionProvider>of((u, n) -> def));
        return order.resolve(SUBJECT, "a.b", providers::get);
    }

    @Test
    void firstDefinedAnswerWins() {
        assertThat(resolve(PermissionOrder.FOR_PLUGIN_NODES, Tri.UNDEFINED, Tri.TRUE, Tri.FALSE))
                .isEqualTo(Tri.TRUE);
    }

    @Test
    void earlierExplicitFalseBeatsLaterTrue() {
        assertThat(resolve(PermissionOrder.FOR_MOD_NODES, Tri.UNDEFINED, Tri.FALSE, Tri.TRUE))
                .isEqualTo(Tri.FALSE);
    }

    @Test
    void thePluginGovernsOnBothKindsOfNode() {
        assertThat(resolve(PermissionOrder.FOR_PLUGIN_NODES, Tri.TRUE, Tri.FALSE, Tri.UNDEFINED))
                .isEqualTo(Tri.TRUE);
        assertThat(resolve(PermissionOrder.FOR_MOD_NODES, Tri.TRUE, Tri.FALSE, Tri.UNDEFINED))
                .isEqualTo(Tri.TRUE);
        assertThat(resolve(PermissionOrder.FOR_MOD_NODES, Tri.UNDEFINED, Tri.FALSE, Tri.UNDEFINED))
                .isEqualTo(Tri.FALSE);
    }

    @Test
    void everyProviderUndefinedOrMissingGivesUndefined() {
        assertThat(PermissionOrder.FOR_PLUGIN_NODES.resolve(SUBJECT, "a.b", kind -> null))
                .isEqualTo(Tri.UNDEFINED);
        assertThat(
                        resolve(
                                PermissionOrder.FOR_MOD_NODES,
                                Tri.UNDEFINED,
                                Tri.UNDEFINED,
                                Tri.UNDEFINED))
                .isEqualTo(Tri.UNDEFINED);
    }

    @Test
    void explicitResolutionNeverAsksDefault() {
        Map<ProviderKind, List<PermissionProvider>> providers =
                Map.of(
                        ProviderKind.PLUGIN, List.<PermissionProvider>of((u, n) -> Tri.UNDEFINED),
                        ProviderKind.MOD, List.<PermissionProvider>of((u, n) -> Tri.UNDEFINED),
                        ProviderKind.DEFAULT, List.<PermissionProvider>of((u, n) -> Tri.TRUE));
        assertThat(PermissionOrder.FOR_PLUGIN_NODES.resolveExplicit(SUBJECT, "a.b", providers::get))
                .isEqualTo(Tri.UNDEFINED);
        assertThat(PermissionOrder.FOR_PLUGIN_NODES.resolve(SUBJECT, "a.b", providers::get))
                .isEqualTo(Tri.TRUE);
    }

    @Test
    void explicitResolutionKeepsOwnerOrderAndExplicitDeny() {
        Map<ProviderKind, List<PermissionProvider>> providers =
                Map.of(
                        ProviderKind.PLUGIN, List.<PermissionProvider>of((u, n) -> Tri.TRUE),
                        ProviderKind.MOD, List.<PermissionProvider>of((u, n) -> Tri.FALSE),
                        ProviderKind.DEFAULT, List.<PermissionProvider>of((u, n) -> Tri.TRUE));
        assertThat(PermissionOrder.FOR_MOD_NODES.resolveExplicit(SUBJECT, "a.b", providers::get))
                .isEqualTo(Tri.TRUE);
        assertThat(PermissionOrder.FOR_PLUGIN_NODES.resolveExplicit(SUBJECT, "a.b", providers::get))
                .isEqualTo(Tri.TRUE);
    }

    @Test
    void duplicateKindsAreRejected() {
        assertThatThrownBy(() -> new PermissionOrder(List.of(ProviderKind.MOD, ProviderKind.MOD)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void triHelpers() {
        assertThat(Tri.of(true)).isEqualTo(Tri.TRUE);
        assertThat(Tri.UNDEFINED.orElse(true)).isTrue();
        assertThat(Tri.FALSE.orElse(true)).isFalse();
        assertThat(Tri.UNDEFINED.or(Tri.FALSE)).isEqualTo(Tri.FALSE);
        assertThat(Tri.TRUE.or(Tri.FALSE)).isEqualTo(Tri.TRUE);
    }

    @Test
    void nodeSpecValidates() {
        assertThatThrownBy(() ->
                        new PermissionNodeSpec(" ", "", PermissionDefault.OP, ProviderKind.PLUGIN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
                        new PermissionNodeSpec("x", "", PermissionDefault.OP, ProviderKind.DEFAULT))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
