// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The SNBT writer prints what the game's own printer prints, so equal data compares equal. */
class SnbtTest {

    @Test
    void writesTheGamesCanonicalForm() {
        Map<String, Object> levels = new LinkedHashMap<>();
        levels.put("minecraft:unbreaking", 2);
        levels.put("minecraft:sharpness", 3);
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("show_in_tooltip", (byte) 0);
        root.put("levels", levels);

        assertThat(Snbt.write(root))
                .isEqualTo(
                        "{levels:{\"minecraft:sharpness\":3,\"minecraft:unbreaking\":2},show_in_tooltip:0b}");
        assertThat(Snbt.write("{\"text\":\"x\"}")).isEqualTo("'{\"text\":\"x\"}'");
        assertThat(Snbt.write("it's")).isEqualTo("\"it's\"");
        assertThat(Snbt.write(List.of(1L, 2.5f, 3.5d, (short) 4))).isEqualTo("[1L,2.5f,3.5d,4s]");
    }

    @Test
    void readsWhatItWrites() {
        String text = "{a:1b,b:[1,2,3],c:'{\"k\":\"v\"}',\"d e\":2.5d,f:{}}";
        assertThat(Snbt.write(Snbt.parse(text)))
                .isEqualTo("{a:1b,b:[1,2,3],c:'{\"k\":\"v\"}',\"d e\":2.5d,f:{}}");
        assertThat(Snbt.parse("5")).isEqualTo(5);
        assertThat(Snbt.parse("'a\\'b'")).isEqualTo("a'b");
    }
}
