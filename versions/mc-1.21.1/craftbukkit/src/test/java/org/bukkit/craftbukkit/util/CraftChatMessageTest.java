// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.PlainTextContents;
import org.junit.jupiter.api.Test;

/**
 * {@link CraftChatMessage#fromString} against output recorded from Paper 1.21.1 build 133's own
 * {@code CraftChatMessage} (the golden file lists, for each input and each flag combination, the
 * text, the style and the click event of every component Paper produced).
 */
class CraftChatMessageTest {

    private static final char S = '\u00a7';

    /** The inputs the golden file was recorded for, in its order. */
    private static final String[] CASES = {
        "plain",
        "",
        S + "aGreen " + S + "lbold " + S + "rreset",
        S + "a" + S + "lGreen bold",
        S + "lbold" + S + "a green after",
        S + "cred " + S + "nunder " + S + "mstrike " + S + "oital " + S + "kobf",
        S + "x" + S + "f" + S + "f" + S + "0" + S + "0" + S + "0" + S + "0hex tail",
        "line1\nline2",
        "visit example.com now",
        "visit https://example.org/path?q=1. ok",
        S + "ahi" + S + "r",
        S + "a",
        S + "a" + S + "b" + S + "c",
        "A\n" + S + "bB\nC",
        "trailing\n",
        "\n\nx",
        "bad " + S + "z code",
        "http://a.io" + S + "ctext",
        S + "lBold" + S + "a" + S + "bGreen" + S + "r" + S + "mAfter",
    };

    private static String show(Component component) {
        StringBuilder out = new StringBuilder("{\"");
        out.append(
                component.getContents() instanceof PlainTextContents plain
                        ? plain.text().replace("\n", "\\n")
                        : component.getContents().getClass().getSimpleName());
        out.append("\" ").append(component.getStyle());
        if (!component.getSiblings().isEmpty()) {
            out.append(" [");
            component.getSiblings().forEach(sibling -> out.append(show(sibling)));
            out.append(']');
        }
        return out.append('}').toString();
    }

    private static String escape(String text) {
        return text.replace("\u00a7", "&S").replace("\n", "\\n");
    }

    private static String line(String input, boolean keep, boolean plain) {
        Component[] out = CraftChatMessage.fromString(input, keep, plain);
        StringBuilder components = new StringBuilder();
        for (Component component : out) {
            components.append(show(component)).append(" | ");
        }
        return escape(input)
                + " keep="
                + keep
                + " plain="
                + plain
                + " => "
                + out.length
                + " : "
                + components;
    }

    private static List<String> golden() throws IOException {
        try (InputStream in =
                CraftChatMessageTest.class.getResourceAsStream(
                        "craft-chat-message-paper-133.txt")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
        }
    }

    @Test
    void everyInputAndFlagCombinationMatchesPaper() throws IOException {
        List<String> expected = golden();
        List<String> actual = new ArrayList<>();
        for (String input : CASES) {
            for (boolean keep : new boolean[] {false, true}) {
                for (boolean plain : new boolean[] {false, true}) {
                    actual.add(line(input, keep, plain));
                }
            }
        }
        Component[] nothing = CraftChatMessage.fromString(null, true);
        actual.add("null => " + nothing.length + " : " + show(nothing[0]));

        assertThat(actual).containsExactlyElementsOf(expected);
    }

    @Test
    void theShortOverloadsDelegateLikePaper() {
        assertThat(CraftChatMessage.fromString(S + "aHi\nthere"))
                .hasSize(2)
                .extracting(Component::getString)
                .containsExactly("Hi", "there");
        assertThat(CraftChatMessage.fromString("a\nb", true)).hasSize(1);
        assertThat(CraftChatMessage.fromString("a\nb", true)[0].getString()).isEqualTo("a\nb");
    }

    @Test
    void theShapeIsPapers() throws NoSuchMethodException {
        assertThat(Modifier.isFinal(CraftChatMessage.class.getModifiers())).isTrue();
        assertThat(CraftChatMessage.class.getDeclaredConstructors())
                .allMatch(c -> Modifier.isPrivate(c.getModifiers()));
        // ProtocolLib's WrappedChatComponent binds exactly this signature by reflection.
        assertThat(
                        CraftChatMessage.class
                                .getMethod("fromString", String.class, boolean.class)
                                .getReturnType())
                .isEqualTo(Component[].class);
    }
}
