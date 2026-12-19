// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class JsonTest {

    @Test
    void parsesNestedDocuments() {
        Object value =
                Json.parse(
                        """
                        {"a": [1, -2, "x\\n\\u0041"], "b": {"c": true, "d": null}, "e": {}}
                        """);

        Map<String, Object> root = Json.object(value, "root");
        assertThat(root.get("a")).isEqualTo(List.of(1L, -2L, "x\nA"));
        assertThat(Json.object(root.get("b"), "b"))
                .containsEntry("c", true)
                .containsEntry("d", Json.NULL);
        assertThat(root.get("e")).isEqualTo(Map.of());
    }

    @Test
    void writeThenParseIsIdentity() {
        Map<String, Object> original =
                Map.of("s", "quote \" backslash \\ tab \t", "n", 42L, "l", List.of("a", "b"));

        assertThat(Json.parse(Json.write(original))).isEqualTo(original);
    }

    @Test
    void rejectsMalformedInput() {
        for (String bad :
                new String[] {
                    "",
                    "{",
                    "[1,]",
                    "{\"a\":1,}",
                    "{\"a\" 1}",
                    "1.5",
                    "tru",
                    "\"x",
                    "{} x",
                    "{\"a\":1,\"a\":2}"
                }) {
            assertThatThrownBy(() -> Json.parse(bad)).as(bad).isInstanceOf(JsonException.class);
        }
    }

    @Test
    void typedAccessorsNameTheOffendingKey() {
        Map<String, Object> object = Json.object(Json.parse("{\"a\": 1}"), "root");

        assertThatThrownBy(() -> Json.string(object, "a")).hasMessageContaining("'a'");
        assertThatThrownBy(() -> Json.field(object, "zzz")).hasMessageContaining("zzz");
    }
}
