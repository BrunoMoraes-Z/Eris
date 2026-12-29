// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.RaidBridge;
import dev.brms.eris.mc1211.platform.mixin.RaidAccess;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.raid.Raid;
import net.minecraft.world.entity.raid.Raider;

/**
 * A raid for plugins. It holds the game object, so the reads of a raid that is gone answer its last
 * values, and a raid that is not yet in the world's map (at the trigger) is whole.
 */
final class McRaid implements RaidBridge {

    private final ErisGameBridge bridge;
    private final Raid raid;
    private final String worldKey;

    McRaid(ErisGameBridge bridge, Raid raid) {
        this.bridge = bridge;
        this.raid = raid;
        this.worldKey = raid.getLevel().dimension().location().toString();
    }

    Raid game() {
        return raid;
    }

    /** The living raiders of the raid in the order they were made. */
    static List<Raider> ordered(Set<Raider> raiders) {
        List<Raider> list = new ArrayList<>(raiders);
        list.sort(Comparator.comparingInt(Raider::getId));
        return list;
    }

    private RaidAccess access() {
        return (RaidAccess) raid;
    }

    @Override
    public int id() {
        return raid.getId();
    }

    @Override
    public boolean started() {
        return raid.isStarted();
    }

    @Override
    public long activeTicks() {
        return access().eris$ticksActive();
    }

    @Override
    public int badOmenLevel() {
        return raid.getRaidOmenLevel();
    }

    @Override
    public void badOmenLevel(int level) {
        bridge.requireMainThread("Raid#setBadOmenLevel");
        if (raid.isStopped()) {
            return;
        }
        raid.setRaidOmenLevel(Math.max(0, Math.min(level, raid.getMaxRaidOmenLevel())));
        if (raid.getLevel() instanceof net.minecraft.server.level.ServerLevel server) {
            server.getRaids().setDirty();
        }
    }

    @Override
    public LocationRecord location() {
        BlockPos center = raid.getCenter();
        return new LocationRecord(worldKey, center.getX(), center.getY(), center.getZ(), 0, 0);
    }

    @Override
    public Status status() {
        if (raid.isStopped()) {
            return Status.STOPPED;
        }
        if (raid.isVictory()) {
            return Status.VICTORY;
        }
        return raid.isLoss() ? Status.LOSS : Status.ONGOING;
    }

    @Override
    public int spawnedGroups() {
        return raid.getGroupsSpawned();
    }

    @Override
    public int totalGroups() {
        return access().eris$numGroups() + (raid.getRaidOmenLevel() > 1 ? 1 : 0);
    }

    @Override
    public int totalWaves() {
        return access().eris$numGroups();
    }

    @Override
    public float totalHealth() {
        return raid.getHealthOfLivingRaiders();
    }

    @Override
    public Set<UUID> heroes() {
        return Set.copyOf(access().eris$heroes());
    }

    @Override
    public List<EntityBridge> raiders() {
        List<EntityBridge> raiders = new ArrayList<>();
        for (Raider raider : ordered(raid.getAllRaiders())) {
            raiders.add(bridge.entity(raider));
        }
        return raiders;
    }
}
