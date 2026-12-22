// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * The player lifecycle hook points the platform fires. All fire on the main thread except {@link
 * #preLogin()}, which fires on a platform thread that may block (see {@link PlayerPreLogin}).
 */
public interface PlayerHooks {

    @AnyThread
    HookPoint<PlayerJoin> join();

    @AnyThread
    HookPoint<PlayerQuit> quit();

    @AnyThread
    HookPoint<PlayerChat> chat();

    /** After a player arrived in another world. */
    @AnyThread
    HookPoint<PlayerChangedWorld> changedWorld();

    /** Before a player respawns; the respawn point may be changed. */
    @AnyThread
    HookPoint<PlayerRespawn> respawn();

    /**
     * After authentication, before the game's ban, whitelist and limit checks. <b>Not</b> the main
     * thread: handlers run on a platform login thread and may block; they must not touch game
     * state. The one exception to {@link HookPoint#subscribe}'s thread rule.
     */
    @AnyThread
    HookPoint<PlayerPreLogin> preLogin();

    /** Before the player is placed in the world; may refuse or allow the login. */
    @AnyThread
    HookPoint<PlayerLogin> login();

    /** Before the game disconnects a player in the world; may cancel the kick. */
    @AnyThread
    HookPoint<PlayerKick> kick();

    /**
     * A player's movement packet crossed {@link MoveThreshold}; may be cancelled or redirected
     * (ADR-030). Main thread.
     */
    @AnyThread
    HookPoint<PlayerMove> move();

    /** A real player is about to fill or empty a bucket (ADR-039). */
    @AnyThread
    default HookPoint<PlayerBucket> bucket() {
        return HookPoint.none();
    }

    /** A player typed a command, before it runs (ADR-039). */
    @AnyThread
    default HookPoint<PlayerCommand> command() {
        return HookPoint.none();
    }
}
