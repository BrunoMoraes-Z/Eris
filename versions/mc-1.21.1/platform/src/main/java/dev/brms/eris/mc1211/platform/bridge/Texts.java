// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.google.gson.JsonParseException;
import net.minecraft.ChatFormatting;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

/** Text conversions for the bridge: legacy {@code §} codes and Minecraft JSON components. */
final class Texts {

    private static final char SECTION = '\u00a7';

    private Texts() {}

    /** Legacy-formatted text as a component. Text with no {@code §} is a plain literal. */
    static Component legacy(String text) {
        if (text.indexOf(SECTION) < 0) {
            return Component.literal(text);
        }
        MutableComponent root = Component.empty();
        Style style = Style.EMPTY;
        StringBuilder segment = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            ChatFormatting format =
                    c == SECTION && i + 1 < text.length()
                            ? ChatFormatting.getByCode(text.charAt(i + 1))
                            : null;
            if (format == null) {
                segment.append(c);
                continue;
            }
            i++;
            if (!segment.isEmpty()) {
                root.append(Component.literal(segment.toString()).withStyle(style));
                segment.setLength(0);
            }
            // A colour or reset code clears the formats before it, as in the legacy client.
            style = format.isFormat() ? style.applyFormat(format) : Style.EMPTY.applyFormat(format);
        }
        if (!segment.isEmpty()) {
            root.append(Component.literal(segment.toString()).withStyle(style));
        }
        return root;
    }

    /** A Minecraft JSON component; text that does not parse is delivered as plain text. */
    static Component json(String json, HolderLookup.Provider registries) {
        try {
            MutableComponent parsed = Component.Serializer.fromJson(json, registries);
            return parsed == null ? Component.literal(json) : parsed;
        } catch (JsonParseException | IllegalStateException e) {
            return Component.literal(json);
        }
    }

    /** A component as Minecraft JSON, the form the login and kick hooks carry. */
    static String toJson(Component component, HolderLookup.Provider registries) {
        return Component.Serializer.toJson(component, registries);
    }

    /**
     * A component as legacy-formatted text: each styled run starts with a reset and the colour
     * code, then the format codes. Colours that are not one of the 16 named ones (hex colours) are
     * dropped, because legacy text cannot carry them.
     */
    static String toLegacy(Component component) {
        StringBuilder out = new StringBuilder();
        boolean[] dirty = {false};
        component.visit(
                (style, text) -> {
                    if (text.isEmpty()) {
                        return java.util.Optional.empty();
                    }
                    boolean styled = !style.isEmpty();
                    if (styled) {
                        dirty[0] = true;
                        out.append(SECTION).append('r');
                        if (style.getColor() != null) {
                            ChatFormatting color =
                                    ChatFormatting.getByName(style.getColor().serialize());
                            if (color != null && color.isColor()) {
                                out.append(SECTION).append(color.getChar());
                            }
                        }
                        if (style.isBold()) {
                            out.append(SECTION).append('l');
                        }
                        if (style.isItalic()) {
                            out.append(SECTION).append('o');
                        }
                        if (style.isUnderlined()) {
                            out.append(SECTION).append('n');
                        }
                        if (style.isStrikethrough()) {
                            out.append(SECTION).append('m');
                        }
                        if (style.isObfuscated()) {
                            out.append(SECTION).append('k');
                        }
                    } else if (dirty[0]) {
                        dirty[0] = false;
                        out.append(SECTION).append('r');
                    }
                    out.append(text);
                    return java.util.Optional.empty();
                },
                Style.EMPTY);
        return out.toString();
    }
}
