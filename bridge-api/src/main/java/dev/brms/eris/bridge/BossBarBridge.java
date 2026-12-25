// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * One boss bar of the server (ADR-053): a bar a plugin made through {@link BossBars}, or a keyed
 * one of the game, which {@code /bossbar} and mods can change too. Getters therefore read the live
 * bar. Every change reaches the viewers at once while the bar is visible.
 *
 * <p>Two instances for the same bar are equal. Off the main thread a write throws {@code
 * IllegalStateException}; the binding queues it (ADR-009, class 3).
 */
public interface BossBarBridge {

    /** The names are those of the game, of Bukkit's {@code BarColor} and of Adventure. */
    enum Color {
        PINK,
        BLUE,
        RED,
        GREEN,
        YELLOW,
        PURPLE,
        WHITE
    }

    /** The names are those of the game and of Adventure. Bukkit: {@code SOLID, SEGMENTED_n}. */
    enum Overlay {
        PROGRESS,
        NOTCHED_6,
        NOTCHED_10,
        NOTCHED_12,
        NOTCHED_20
    }

    /** Adventure's names. Bukkit: {@code DARKEN_SKY, PLAY_BOSS_MUSIC, CREATE_FOG}. */
    enum Flag {
        DARKEN_SCREEN,
        PLAY_BOSS_MUSIC,
        CREATE_WORLD_FOG
    }

    /** The id the client knows the bar by. */
    @AnyThread
    UUID id();

    /** The key ({@code namespace:path}) of a bar the server saves; empty for any other bar. */
    @AnyThread
    Optional<String> key();

    /** The title as a Minecraft JSON component (racy snapshot). */
    @AnyThread
    String titleJson();

    @MainThread
    void setTitleJson(String componentJson);

    /** The colour (racy snapshot). */
    @AnyThread
    Color color();

    @MainThread
    void setColor(Color color);

    /** The overlay (racy snapshot). */
    @AnyThread
    Overlay overlay();

    @MainThread
    void setOverlay(Overlay overlay);

    /** The filled part, 0 to 1 (racy snapshot). */
    @AnyThread
    float progress();

    /** Sets the filled part. The caller checks the range 0 to 1. */
    @MainThread
    void setProgress(float progress);

    /** Whether a flag is set (racy snapshot). */
    @AnyThread
    boolean hasFlag(Flag flag);

    @MainThread
    void setFlag(Flag flag, boolean set);

    /** Whether the viewers see the bar (racy snapshot). */
    @AnyThread
    boolean visible();

    /** Shows or hides the bar for its viewers, who stay viewers. */
    @MainThread
    void setVisible(boolean visible);

    /**
     * The online viewers, one entry per player, as an immutable snapshot. A viewer is known by
     * UUID: it stays one through death, respawn and dimension changes, and stops being one when it
     * leaves the server.
     */
    @AnyThread
    List<PlayerBridge> viewers();

    /**
     * Shows the bar to a player. Does nothing for a viewer and for a player with no connection. A
     * player who left and came back is not a viewer until added again; only a keyed bar remembers
     * its viewers, as in the game.
     */
    @MainThread
    void addViewer(PlayerBridge player);

    /** Hides the bar from a player, also when the player died since it was added. */
    @MainThread
    void removeViewer(PlayerBridge player);
}
