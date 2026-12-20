// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class BlockTypeInfoTest {

    @Test
    void thePropertiesAreACopyAndImmutable() {
        Map<String, List<String>> source = new HashMap<>();
        source.put("axis", new ArrayList<>(List.of("x", "y", "z")));
        BlockTypeInfo info =
                new BlockTypeInfo(
                        "minecraft:oak_log",
                        "minecraft:oak_log[axis=y]",
                        source,
                        false,
                        true,
                        true,
                        false,
                        2f,
                        2f,
                        "block.minecraft.oak_log",
                        "minecraft:oak_log");

        source.put("extra", List.of());
        assertThat(info.properties()).containsOnlyKeys("axis");
        assertThatThrownBy(() -> info.properties().put("x", List.of()))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void theItemKeyMayBeNull() {
        BlockTypeInfo info =
                new BlockTypeInfo(
                        "minecraft:water",
                        "minecraft:water[level=0]",
                        Map.of(),
                        false,
                        false,
                        false,
                        false,
                        100f,
                        100f,
                        "block.minecraft.water",
                        null);
        assertThat(info.itemKey()).isNull();
    }
}
