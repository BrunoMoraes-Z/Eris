// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * A view of a raid, identified by its id in its world (ADR-070). Once the raid is gone the reads
 * answer the last values and the write does nothing.
 *
 * <p>At {@link RaidHooks#trigger()} the raid is not yet in the world's map: the view holds the raid
 * itself, so the reads and the omen write work.
 */
@MainThread
public interface RaidBridge {

    /** The state of a raid. */
    enum Status {
        ONGOING,
        VICTORY,
        LOSS,
        STOPPED
    }

    int id();

    boolean started();

    long activeTicks();

    int badOmenLevel();

    void badOmenLevel(int level);

    /** The center of the raid. */
    LocationRecord location();

    Status status();

    /** The waves spawned so far. */
    int spawnedGroups();

    /** All waves, the omen ones included. */
    int totalGroups();

    /** The waves without the omen ones. */
    int totalWaves();

    /** The health of the living raiders. */
    float totalHealth();

    Set<UUID> heroes();

    List<EntityBridge> raiders();
}
