// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.junit.jupiter.api.Test;

/** Runs with no {@code Server} set: the mapping must not depend on the registries. */
class MaterialMappingTest {

    @Test
    void vanillaMaterialsRoundTripThroughKeys() {
        assertThat(MaterialMapping.keyOf(Material.STONE)).isEqualTo("minecraft:stone");
        assertThat(MaterialMapping.materialOf("minecraft:stone")).isEqualTo(Material.STONE);
        assertThat(MaterialMapping.materialOf("STONE")).isEqualTo(Material.STONE);
        assertThat(MaterialMapping.materialOf(NamespacedKey.minecraft("oak_log")))
                .isEqualTo(Material.OAK_LOG);
        for (Material material : Material.values()) {
            if (!material.isLegacy()) {
                assertThat(MaterialMapping.materialOf(MaterialMapping.keyOf(material)))
                        .isSameAs(material);
            }
        }
    }

    @Test
    void moddedKeysAreNeverSilentlyAir() {
        assertThat(MaterialMapping.materialOf("create:brass_ingot")).isNull();
        assertThat(MaterialMapping.isVanilla("create:brass_ingot")).isFalse();
        assertThat(MaterialMapping.isVanilla("minecraft:air")).isTrue();
    }

    @Test
    void legacyMaterialsHaveNoKey() {
        Material legacy = Material.getMaterial("LEGACY_STONE", false);
        assertThat(legacy).isNotNull();
        assertThatThrownBy(() -> MaterialMapping.keyOf(legacy))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
