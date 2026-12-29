// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BorderCenter;
import dev.brms.eris.bridge.BorderFinish;
import dev.brms.eris.bridge.BorderSize;
import dev.brms.eris.bridge.GameRuleChange;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.SpawnChanged;
import dev.brms.eris.bridge.TimeSkip;
import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.bridge.WorldSaving;
import io.papermc.paper.event.world.WorldGameRuleChangeEvent;
import io.papermc.paper.event.world.border.WorldBorderBoundsChangeEvent;
import io.papermc.paper.event.world.border.WorldBorderBoundsChangeFinishEvent;
import io.papermc.paper.event.world.border.WorldBorderCenterChangeEvent;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.event.world.SpawnChangeEvent;
import org.bukkit.event.world.TimeSkipEvent;
import org.bukkit.event.world.WorldSaveEvent;

/**
 * The Bukkit events of a world's own state and of its border (ADR-070 track W). Each handler checks
 * for a listener before it builds anything.
 */
final class WorldStateEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    WorldStateEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    private ErisWorld world(WorldBridge world) {
        return server.objects().world(world);
    }

    void onSave(WorldSaving saving) {
        if (manager.hasListeners(WorldSaveEvent.class)) {
            manager.callEvent(new WorldSaveEvent(world(saving.world())));
        }
    }

    void onTimeSkip(TimeSkip skip) {
        if (!manager.hasListeners(TimeSkipEvent.class)) {
            return;
        }
        TimeSkipEvent event =
                new TimeSkipEvent(
                        world(skip.world()),
                        TimeSkipEvent.SkipReason.valueOf(skip.cause().name()),
                        skip.amount());
        manager.callEvent(event);
        skip.amount(event.getSkipAmount());
        skip.cancelled(event.isCancelled());
    }

    void onSpawnChange(SpawnChanged changed) {
        if (!manager.hasListeners(SpawnChangeEvent.class)) {
            return;
        }
        ErisWorld world = world(changed.world());
        LocationRecord at = changed.previous();
        manager.callEvent(
                new SpawnChangeEvent(
                        world, new Location(world, at.x(), at.y(), at.z(), at.yaw(), at.pitch())));
    }

    /** A rule of a mod has no constant for the event and is changed without one. */
    void onGameRule(GameRuleChange change) {
        if (!manager.hasListeners(WorldGameRuleChangeEvent.class)) {
            return;
        }
        GameRule<?> rule = GameRule.getByName(change.rule());
        if (rule == null) {
            return;
        }
        WorldGameRuleChangeEvent event =
                new WorldGameRuleChangeEvent(
                        world(change.world()),
                        change.sender().map(server.objects()::sender).orElse(null),
                        rule,
                        change.value());
        manager.callEvent(event);
        change.value(event.getValue());
        change.cancelled(event.isCancelled());
    }

    void onBorderCenter(BorderCenter change) {
        if (!manager.hasListeners(WorldBorderCenterChangeEvent.class)) {
            return;
        }
        ErisWorld world = world(change.world());
        WorldBorderCenterChangeEvent event =
                new WorldBorderCenterChangeEvent(
                        world,
                        world.getWorldBorder(),
                        new Location(world, change.oldX(), 0, change.oldZ()),
                        new Location(world, change.newX(), 0, change.newZ()));
        manager.callEvent(event);
        change.newX(event.getNewCenter().getX());
        change.newZ(event.getNewCenter().getZ());
        change.cancelled(event.isCancelled());
    }

    void onBorderSize(BorderSize change) {
        if (!manager.hasListeners(WorldBorderBoundsChangeEvent.class)) {
            return;
        }
        ErisWorld world = world(change.world());
        WorldBorderBoundsChangeEvent.Type type =
                change.moving() && change.from() != change.to()
                        ? WorldBorderBoundsChangeEvent.Type.STARTED_MOVE
                        : WorldBorderBoundsChangeEvent.Type.INSTANT_MOVE;
        WorldBorderBoundsChangeEvent event =
                new WorldBorderBoundsChangeEvent(
                        world,
                        world.getWorldBorder(),
                        type,
                        change.from(),
                        change.to(),
                        change.millis());
        manager.callEvent(event);
        // Only what a listener changed: the event's setters clamp, and a mod's value stays.
        if (event.getNewSize() != change.to()) {
            change.to(event.getNewSize());
        }
        change.millis(event.getDuration());
        change.cancelled(event.isCancelled());
    }

    void onBorderFinish(BorderFinish finish) {
        if (!manager.hasListeners(WorldBorderBoundsChangeFinishEvent.class)) {
            return;
        }
        ErisWorld world = world(finish.world());
        manager.callEvent(
                new WorldBorderBoundsChangeFinishEvent(
                        world,
                        world.getWorldBorder(),
                        finish.from(),
                        finish.to(),
                        finish.millis()));
    }
}
