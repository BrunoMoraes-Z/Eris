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
}
