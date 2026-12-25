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
 * The entities that are in the spawn hook right now, and the mounts plugins made on them. Such an
 * entity is not in the world yet but may be ridden or ride, as on Paper; one that is then refused
 * must be left with no such link: a rider of an entity outside the world is never ticked or saved
 * again, and a refused rider would be saved with its vehicle. Server thread only.
 */
final class PendingSpawns {

    private record Mount(EntityBridge vehicle, EntityBridge rider) {}

    private final Map<UUID, List<Mount>> spawning = new HashMap<>();

    void begin(EntityBridge entity) {
        spawning.put(entity.uuid(), new ArrayList<>(0));
    }

    boolean contains(EntityBridge entity) {
        return !spawning.isEmpty() && spawning.containsKey(entity.uuid());
    }

    /** Notes a mount a plugin made, for each side that is still in the hook. */
    void mounted(EntityBridge vehicle, EntityBridge rider) {
        if (spawning.isEmpty()) {
            return;
        }
        for (EntityBridge side : List.of(vehicle, rider)) {
            List<Mount> mounts = spawning.get(side.uuid());
            if (mounts != null) {
                mounts.add(new Mount(vehicle, rider));
            }
        }
    }

    /**
     * The hook is done with the entity. A refused one loses the mounts plugins made; one a plugin
     * refused loses every link, as Paper discards what rides it and what it rides. A mod's veto
     * leaves the game's own mounts alone (ADR-028).
     */
    void end(CraftFacade facade, EntitySpawn spawn) {
        List<Mount> mounts = spawning.remove(spawn.entity().uuid());
        if (mounts == null || !spawn.cancelled()) {
            return;
        }
        for (Mount mount : mounts) {
            boolean still =
                    mount.rider()
                            .vehicle()
                            .filter(v -> v.uuid().equals(mount.vehicle().uuid()))
                            .isPresent();
            if (still) {
                facade.stopRiding(mount.rider());
            }
        }
        if (!spawn.vetoed()) {
            detach(facade, spawn.entity());
        }
    }

    /** Takes the riders off a refused entity, and the entity off its vehicle. */
    static void detach(CraftFacade facade, EntityBridge entity) {
        if (!entity.passengers().isEmpty()) {
            entity.ejectPassengers();
        }
        if (entity.vehicle().isPresent()) {
            facade.stopRiding(entity);
        }
    }
}
