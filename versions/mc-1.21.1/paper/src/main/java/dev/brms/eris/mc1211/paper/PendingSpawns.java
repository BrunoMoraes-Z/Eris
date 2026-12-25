// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.EntitySpawn;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The entities that are on their way into the world, and the mounts plugins made on them: one that
 * is in the spawn hook, or one a plugin's spawn created and has not added yet (ADR-051). Such an
 * entity may be ridden or ride, as on Paper; one that is then refused must be left with no such
 * link: a rider of an entity outside the world is never ticked or saved again, and a refused rider
 * would be saved with its vehicle. A plugin's spawn holds the entry around the hook's own, so the
 * outer one decides. Server thread only.
 */
final class PendingSpawns {

    private record Mount(EntityBridge vehicle, EntityBridge rider) {}

    private static final class Pending {
        private final List<Mount> mounts = new ArrayList<>(0);
        private int depth;
    }

    private final Map<UUID, Pending> spawning = new HashMap<>();

    void begin(EntityBridge entity) {
        spawning.computeIfAbsent(entity.uuid(), id -> new Pending()).depth++;
    }

    boolean contains(EntityBridge entity) {
        return !spawning.isEmpty() && spawning.containsKey(entity.uuid());
    }

    /** Notes a mount a plugin made, for each side that is still on its way. */
    void mounted(EntityBridge vehicle, EntityBridge rider) {
        if (spawning.isEmpty()) {
            return;
        }
        for (EntityBridge side : List.of(vehicle, rider)) {
            Pending pending = spawning.get(side.uuid());
            if (pending != null) {
                pending.mounts.add(new Mount(vehicle, rider));
            }
        }
    }

    /**
     * The hook is done with the entity. A refused one loses the mounts plugins made; one a plugin
     * refused loses every link, as Paper discards what rides it and what it rides. A mod's veto
     * leaves the game's own mounts alone (ADR-028).
     */
    void end(EntitySpawn spawn) {
        Pending pending = leave(spawn.entity());
        if (pending == null || !spawn.cancelled()) {
            return;
        }
        undo(pending.mounts);
        if (!spawn.vetoed()) {
            detach(spawn.entity());
        }
    }

    /**
     * A plugin's spawn is over. An entity that is not in the world (the function threw or removed
     * it, a plugin or a mod refused it) loses every link.
     */
    void finish(EntityBridge entity, boolean added) {
        Pending pending = leave(entity);
        if (pending != null && !added) {
            undo(pending.mounts);
            detach(entity);
        }
    }

    /** The entry that is over, or null while an outer one still holds the entity. */
    private Pending leave(EntityBridge entity) {
        Pending pending = spawning.get(entity.uuid());
        if (pending == null || --pending.depth > 0) {
            return null;
        }
        spawning.remove(entity.uuid());
        return pending;
    }

    private static void undo(List<Mount> mounts) {
        for (Mount mount : mounts) {
            boolean still =
                    mount.rider()
                            .vehicle()
                            .filter(v -> v.uuid().equals(mount.vehicle().uuid()))
                            .isPresent();
            if (still) {
                mount.rider().stopRiding();
            }
        }
    }

    /** Takes the riders off a refused entity, and the entity off its vehicle. */
    static void detach(EntityBridge entity) {
        if (!entity.passengers().isEmpty()) {
            entity.ejectPassengers();
        }
        if (entity.vehicle().isPresent()) {
            entity.stopRiding();
        }
    }
}
