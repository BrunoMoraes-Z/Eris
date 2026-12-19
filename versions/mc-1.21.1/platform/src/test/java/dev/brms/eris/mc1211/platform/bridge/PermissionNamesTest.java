// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PermissionNamesTest {

    @Test
    void splitsAtTheFirstDotAndKeepsTheNodeAsWritten() {
        PermissionNames.Split split =
                PermissionNames.toNeoForge("essentials.fly.others").orElseThrow();
        assertThat(split.modId()).isEqualTo("essentials");
        assertThat(split.nodeName()).isEqualTo("fly.others");
        assertThat(split.joined()).isEqualTo("essentials.fly.others");
    }

    @Test
    void aNodeWithoutADotGetsThePrefix() {
        PermissionNames.Split split = PermissionNames.toNeoForge("fly").orElseThrow();
        assertThat(split.joined()).isEqualTo("bukkit.fly");
    }

    @Test
    void namesAreLowerCased() {
        assertThat(PermissionNames.toNeoForge("Essentials.Fly").orElseThrow().joined())
                .isEqualTo("essentials.fly");
    }

    @Test
    void unmirrorableNodesAreRejected() {
        assertThat(PermissionNames.toNeoForge("")).isEmpty();
        assertThat(PermissionNames.toNeoForge("   ")).isEmpty();
        assertThat(PermissionNames.toNeoForge("a.*")).isEmpty();
        assertThat(PermissionNames.toNeoForge("a b.c")).isEmpty();
        assertThat(PermissionNames.toNeoForge(".fly")).isEmpty();
        assertThat(PermissionNames.toNeoForge("fly.")).isEmpty();
        assertThat(PermissionNames.toNeoForge(null)).isEmpty();
    }
}
