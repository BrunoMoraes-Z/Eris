// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** The player lifecycle hook points the platform fires. All fire on the main thread. */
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
}
