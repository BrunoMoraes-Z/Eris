// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A player is about to get another client language (Bukkit {@code PlayerLocaleChangeEvent}). The
 * hook fires before the game applies it, so {@link PlayerBridge#locale()} still answers the old
 * one, as inside a Paper listener. Not cancellable.
 *
 * <p>It fires only for a player in the world whose client sends options with a different language,
 * never at login or respawn.
 *
 * @param player the player
 * @param locale the new language exactly as the client sent it, for example {@code pt_br}
 */
public record PlayerLocaleChange(PlayerBridge player, String locale) {

    public PlayerLocaleChange {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(locale, "locale");
    }
}
