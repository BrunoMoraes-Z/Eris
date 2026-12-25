// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.chat.ComponentSerializer;

/** Conversions of the presentation calls to the forms the bridge takes (ADR-056). */
@SuppressWarnings("deprecation") // the BungeeCord components plugins still pass
final class Presentation {

    /** As Paper's section serializer: {@code §x} hex colours survive. */
    private static final LegacyComponentSerializer LEGACY =
            LegacyComponentSerializer.builder()
                    .character('\u00a7')
                    .hexColors()
                    .useUnusualXRepeatedCharacterHexFormat()
                    .build();

    private static final String EMPTY_JSON = "{\"text\":\"\"}";

    private Presentation() {}

    static String json(Component component) {
        return GsonComponentSerializer.gson().serialize(component);
    }

    static Component fromLegacy(String text) {
        return text == null ? null : LEGACY.deserialize(text);
    }

    static String toLegacy(Component component) {
        return component == null ? null : LEGACY.serialize(component);
    }

    /**
     * BungeeCord components as JSON, read now because they are mutable. No component at all is an
     * empty text: the game rejects the empty list BungeeCord would write.
     */
    static String json(BaseComponent... components) {
        return components.length == 0 ? EMPTY_JSON : ComponentSerializer.toString(components);
    }

    static Component component(BaseComponent... components) {
        return components == null
                ? null
                : GsonComponentSerializer.gson().deserialize(json(components));
    }

    /** The bridge takes the game's sound source names, which Adventure writes in the singular. */
    static String category(Sound.Source source) {
        return switch (source) {
            case MASTER -> "MASTER";
            case MUSIC -> "MUSIC";
            case RECORD -> "RECORDS";
            case WEATHER -> "WEATHER";
            case BLOCK -> "BLOCKS";
            case HOSTILE -> "HOSTILE";
            case NEUTRAL -> "NEUTRAL";
            case PLAYER -> "PLAYERS";
            case AMBIENT -> "AMBIENT";
            case VOICE -> "VOICE";
        };
    }

    static long randomSeed() {
        return ThreadLocalRandom.current().nextLong();
    }
}
