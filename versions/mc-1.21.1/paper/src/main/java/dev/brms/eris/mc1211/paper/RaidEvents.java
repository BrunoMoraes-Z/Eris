// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.RaidFinish;
import dev.brms.eris.bridge.RaidStop;
import dev.brms.eris.bridge.RaidTrigger;
import dev.brms.eris.bridge.RaidWave;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.entity.Player;
import org.bukkit.entity.Raider;
import org.bukkit.event.raid.RaidFinishEvent;
import org.bukkit.event.raid.RaidSpawnWaveEvent;
import org.bukkit.event.raid.RaidStopEvent;
import org.bukkit.event.raid.RaidTriggerEvent;

/**
 * The Bukkit raid events (ADR-070 track R). Each handler checks for a listener before it builds
 * anything.
 */
final class RaidEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    RaidEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    void onTrigger(RaidTrigger trigger) {
        if (!manager.hasListeners(RaidTriggerEvent.class)) {
            return;
        }
        ErisRaid raid = new ErisRaid(server, trigger.raid());
        RaidTriggerEvent event =
                new RaidTriggerEvent(raid, raid.world(), server.objects().player(trigger.player()));
        manager.callEvent(event);
        trigger.cancelled(event.isCancelled());
    }

    void onWave(RaidWave wave) {
        if (!manager.hasListeners(RaidSpawnWaveEvent.class)) {
            return;
        }
        ErisRaid raid = new ErisRaid(server, wave.raid());
        Raider leader = wave.leader().map(entity -> ErisRaid.raider(server, entity)).orElse(null);
        manager.callEvent(
                new RaidSpawnWaveEvent(
                        raid, raid.world(), leader, ErisRaid.raiders(server, wave.raiders())));
    }

    void onFinish(RaidFinish finish) {
        if (!manager.hasListeners(RaidFinishEvent.class)) {
            return;
        }
        ErisRaid raid = new ErisRaid(server, finish.raid());
        List<Player> winners = new ArrayList<>();
        for (PlayerBridge winner : finish.winners()) {
            winners.add(server.objects().player(winner));
        }
        manager.callEvent(new RaidFinishEvent(raid, raid.world(), winners));
    }

    void onStop(RaidStop stop) {
        if (!manager.hasListeners(RaidStopEvent.class)) {
            return;
        }
        ErisRaid raid = new ErisRaid(server, stop.raid());
        manager.callEvent(
                new RaidStopEvent(
                        raid, raid.world(), RaidStopEvent.Reason.valueOf(stop.reason().name())));
    }
}
