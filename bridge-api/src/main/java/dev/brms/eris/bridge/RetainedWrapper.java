// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A wrapper given to {@link EntityBridge#retainWrapper} that caches the game object behind it
 * (ADR-059 decision 8). Optional: a wrapper that holds no game object does not implement it.
 */
public interface RetainedWrapper {

    /**
     * The wrapper is now held by this game object: a new one after a dimension change, as Paper's
     * {@code setHandle}, or after a player's respawn (Paper keeps the player's object there). Keep
     * it instead of the old one, which must not stay reachable. Runs inside {@code
     * Entity#restoreFrom}, or for a player when its bridge moves to the new object, so it only
     * stores the reference: no throwing, blocking or calls to the game, plugins or the bridge.
     *
     * <p>The reference may be read on any thread, so the field is volatile. This is what makes
     * {@code getHandle()} right off the server thread, where {@link EntityBridge#nativeHandle} may
     * not be called.
     */
    @AnyThread
    void heldBy(Object gameEntity);
}
