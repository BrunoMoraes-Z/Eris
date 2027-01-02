// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

/**
 * What the game is doing to a {@code ServerPlayer} right now, for a plugin's respawn (ADR-067).
 * Implemented by Mixin on {@code ServerPlayer}; written only while {@link PlatformHooks#RESPAWN} is
 * active, but for the quit save, which is always noted (ADR-072). Server thread only.
 */
public interface LifeNotes {

    /** Whether {@code ServerPlayer#die} is running for this player. */
    boolean eris$isDying();

    /** Runs {@code task} once the outermost {@code die} returned; a later task replaces it. */
    void eris$afterDeath(Runnable task);

    /** Whether the player list is removing this player. */
    boolean eris$isLeaving();

    /** Adds to the leaving depth. */
    void eris$leaving(int delta);

    /** Whether the player list has written this player's files for the last time. */
    boolean eris$quitSaved();

    void eris$noteQuitSave();

    /** The player joins: this object may have quit before, when a mod puts it back. */
    void eris$forgetQuitSave();
}
