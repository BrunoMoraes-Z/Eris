// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** {@code GameBridge#worldLifecycle()}: worlds a plugin creates and unloads (ADR-068). */
public interface WorldLifecycle {

    /** Creates a world, or loads it when its folder exists. */
    @MainThread
    WorldCreation create(WorldRequest request);

    /** Whether unload would be tried: created by {@link #create}, loaded, empty of players. */
    @MainThread
    boolean canUnload(String worldKey);

    /**
     * Unloads a world made by {@link #create}. Synchronous. False when nothing changed. Throws
     * during a level tick.
     */
    @MainThread
    boolean unload(String worldKey, boolean save);

    /** A lifecycle that switches everything off, for a bridge without the platform half. */
    @AnyThread
    static WorldLifecycle none() {
        return new WorldLifecycle() {
            @Override
            public WorldCreation create(WorldRequest request) {
                throw new UnsupportedOperationException("WorldLifecycle#create");
            }

            @Override
            public boolean canUnload(String worldKey) {
                return false;
            }

            @Override
            public boolean unload(String worldKey, boolean save) {
                throw new UnsupportedOperationException("WorldLifecycle#unload");
            }
        };
    }
}
