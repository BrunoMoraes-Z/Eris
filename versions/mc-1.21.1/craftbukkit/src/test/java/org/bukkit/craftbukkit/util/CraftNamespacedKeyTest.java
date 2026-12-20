// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Modifier;
import net.minecraft.resources.ResourceLocation;
import org.bukkit.NamespacedKey;
import org.junit.jupiter.api.Test;

class CraftNamespacedKeyTest {

    @Test
    void convertsBothWays() {
        NamespacedKey key = CraftNamespacedKey.fromMinecraft(ResourceLocation.parse("mod:a/b"));

        assertThat(key.getNamespace()).isEqualTo("mod");
        assertThat(key.getKey()).isEqualTo("a/b");
        assertThat(CraftNamespacedKey.toMinecraft(key).toString()).isEqualTo("mod:a/b");
    }

    @Test
    void parsesTextLikePaper() {
        assertThat(CraftNamespacedKey.fromString("stone").toString()).isEqualTo("minecraft:stone");
        assertThat(CraftNamespacedKey.fromStringOrNull("Bad Key")).isNull();
        assertThat(CraftNamespacedKey.fromStringOrNull("")).isNull();
        assertThat(CraftNamespacedKey.fromStringOrNull(null)).isNull();
        assertThatThrownBy(() -> CraftNamespacedKey.fromString("Bad Key"))
                .isInstanceOf(net.minecraft.ResourceLocationException.class);
    }

    @Test
    void theShapeIsPapers() {
        assertThat(Modifier.isFinal(CraftNamespacedKey.class.getModifiers())).isTrue();
        assertThat(Modifier.isPublic(CraftNamespacedKey.class.getModifiers())).isTrue();
    }
}
