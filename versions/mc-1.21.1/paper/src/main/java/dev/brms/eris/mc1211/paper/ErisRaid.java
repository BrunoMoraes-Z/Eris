// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.RaidBridge;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.Raid;
import org.bukkit.World;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Raider;
import org.bukkit.persistence.PersistentDataContainer;

/**
 * {@code org.bukkit.Raid} over the bridge's view (ADR-070 track R). Two views of the same raid are
 * equal: the id is unique in its world.
 */
final class ErisRaid implements Raid {

    /** The game's maximum omen level, which Paper's setter refuses to pass. */
    private static final int MAX_OMEN = 5;

    private final ErisServer server;
    private final RaidBridge bridge;

    ErisRaid(ErisServer server, RaidBridge bridge) {
        this.server = server;
        this.bridge = bridge;
    }

    RaidBridge bridge() {
        return bridge;
    }

    World world() {
        return server.objects().worldByKey(bridge.location().worldKey());
    }

    @Override
    public boolean isStarted() {
        return bridge.started();
    }

    @Override
    public long getActiveTicks() {
        return bridge.activeTicks();
    }

    @Override
    public int getBadOmenLevel() {
        return bridge.badOmenLevel();
    }

    @Override
    public void setBadOmenLevel(int badOmenLevel) {
        if (badOmenLevel < 0 || badOmenLevel > MAX_OMEN) {
            throw new IllegalArgumentException("Bad Omen level must be between 0 and " + MAX_OMEN);
        }
        AsyncGuard.run(server, "Raid#setBadOmenLevel", () -> bridge.badOmenLevel(badOmenLevel));
    }

    @Override
    public Location getLocation() {
        return server.objects().location(bridge.location());
    }

    @Override
    public RaidStatus getStatus() {
        return RaidStatus.valueOf(bridge.status().name());
    }

    @Override
    public int getSpawnedGroups() {
        return bridge.spawnedGroups();
    }

    @Override
    public int getTotalGroups() {
        return bridge.totalGroups();
    }

    @Override
    public int getTotalWaves() {
        return bridge.totalWaves();
    }

    @Override
    public float getTotalHealth() {
        return bridge.totalHealth();
    }

    @Override
    public Set<UUID> getHeroes() {
        return bridge.heroes();
    }

    @Override
    public List<Raider> getRaiders() {
        return raiders(server, bridge.raiders());
    }

    /** The raiders among these entities, as Bukkit hands them out. */
    static List<Raider> raiders(ErisServer server, List<EntityBridge> entities) {
        List<Raider> raiders = new ArrayList<>(entities.size());
        for (EntityBridge entity : entities) {
            Raider raider = raider(server, entity);
            if (raider != null) {
                raiders.add(raider);
            }
        }
        return raiders;
    }

    /** The raider this entity is, or null when it is none. */
    static Raider raider(ErisServer server, EntityBridge entity) {
        return server.objects().entity(entity) instanceof Raider raider ? raider : null;
    }

    @Override
    public int getId() {
        return bridge.id();
    }

    @Override
    public BossBar getBossBar() {
        throw new UnsupportedOperationException("Raid#getBossBar is not supported by Eris");
    }

    @Override
    public PersistentDataContainer getPersistentDataContainer() {
        throw new UnsupportedOperationException(
                "Raid#getPersistentDataContainer is not supported by Eris");
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ErisRaid raid
                && raid.bridge.id() == bridge.id()
                && raid.bridge.location().worldKey().equals(bridge.location().worldKey());
    }

    @Override
    public int hashCode() {
        return Objects.hash(bridge.id(), bridge.location().worldKey());
    }
}
