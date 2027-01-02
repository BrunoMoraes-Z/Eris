// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.event.player.PlayerAttackEntityCooldownResetEvent;
import com.destroystokyo.paper.event.player.PlayerConnectionCloseEvent;
import com.destroystokyo.paper.event.player.PlayerSetSpawnEvent;
import com.destroystokyo.paper.event.player.PlayerStartSpectatingEntityEvent;
import com.destroystokyo.paper.event.player.PlayerStopSpectatingEntityEvent;
import dev.brms.eris.bridge.AttackCooldownReset;
import dev.brms.eris.bridge.BedFail;
import dev.brms.eris.bridge.ConnectionClosed;
import dev.brms.eris.bridge.DeepSleep;
import dev.brms.eris.bridge.PlayerAttack;
import dev.brms.eris.bridge.RecipeDiscover;
import dev.brms.eris.bridge.SpawnPointSet;
import dev.brms.eris.bridge.Spectate;
import dev.brms.eris.bridge.StopUsing;
import io.papermc.paper.event.player.PlayerBedFailEnterEvent;
import io.papermc.paper.event.player.PlayerDeepSleepEvent;
import io.papermc.paper.event.player.PlayerStopUsingItemEvent;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerRecipeDiscoverEvent;
import org.bukkit.event.player.PlayerSpawnChangeEvent;

/**
 * The Bukkit and Paper events of ADR-071 track B5. Each handler checks for a listener before it
 * builds anything.
 */
@SuppressWarnings({"deprecation", "removal"}) // PlayerSpawnChangeEvent, plugins listen to it
final class PlayerMomentEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    PlayerMomentEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    /**
     * As Paper: Bukkit's event first, whose place, force and cancel seed Paper's, which decides.
     * Bukkit calls Paper's {@code PLAYER_RESPAWN} {@code RESET}.
     */
    void onSpawnPoint(SpawnPointSet set) {
        boolean bukkit = manager.hasListeners(PlayerSpawnChangeEvent.class);
        boolean paper = manager.hasListeners(PlayerSetSpawnEvent.class);
        if (!bukkit && !paper) {
            return;
        }
        Player player = server.objects().player(set.player());
        Location initial = set.location().map(server.objects()::location).orElse(null);
        Location location = initial == null ? null : initial.clone();
        boolean forced = set.forced();
        boolean cancelled = false;
        if (bukkit) {
            PlayerSpawnChangeEvent event =
                    new PlayerSpawnChangeEvent(
                            player,
                            location,
                            forced,
                            set.cause() == SpawnPointSet.Cause.PLAYER_RESPAWN
                                    ? PlayerSpawnChangeEvent.Cause.RESET
                                    : PlayerSpawnChangeEvent.Cause.valueOf(set.cause().name()));
            manager.callEvent(event);
            location = event.getNewSpawn();
            forced = event.isForced();
            cancelled = event.isCancelled();
        }
        if (paper) {
            Component message =
                    set.messageJson()
                            .map(json -> GsonComponentSerializer.gson().deserialize(json))
                            .orElse(null);
            PlayerSetSpawnEvent event =
                    new PlayerSetSpawnEvent(
                            player,
                            PlayerSetSpawnEvent.Cause.valueOf(set.cause().name()),
                            location,
                            forced,
                            set.notifyPlayer(),
                            message);
            event.setCancelled(cancelled);
            manager.callEvent(event);
            cancelled = event.isCancelled();
            location = event.getLocation();
            forced = event.isForced();
            set.notifyPlayer(event.willNotifyPlayer());
            if (event.getNotification() != message) {
                set.messageJson(
                        java.util.Optional.ofNullable(event.getNotification())
                                .map(text -> GsonComponentSerializer.gson().serialize(text)));
            }
        }
        set.cancelled(cancelled);
        set.forced(forced);
        if (!java.util.Objects.equals(location, initial)) {
            if (location == null) {
                set.location(java.util.Optional.empty());
            } else {
                // A location without a world stays in the dimension of the change.
                if (location.getWorld() == null && initial != null) {
                    location.setWorld(initial.getWorld());
                }
                set.location(java.util.Optional.of(server.objects().record(location)));
            }
        }
    }

    void onStopUsing(StopUsing stop) {
        if (!manager.hasListeners(PlayerStopUsingItemEvent.class)) {
            return;
        }
        manager.callEvent(
                new PlayerStopUsingItemEvent(
                        server.objects().player(stop.player()),
                        server.objects().itemStack(stop.item()),
                        stop.ticks()));
    }

    void onAttack(PlayerAttack attack) {
        if (!manager.hasListeners(PrePlayerAttackEntityEvent.class)) {
            return;
        }
        PrePlayerAttackEntityEvent event =
                new PrePlayerAttackEntityEvent(
                        server.objects().player(attack.player()),
                        server.objects().entity(attack.target()),
                        attack.willAttack());
        manager.callEvent(event);
        attack.cancelled(event.isCancelled());
    }

    void onBedFail(BedFail fail) {
        if (!manager.hasListeners(PlayerBedFailEnterEvent.class)) {
            return;
        }
        Block bed =
                server.objects()
                        .worldByKey(fail.block().worldKey())
                        .getBlockAt(
                                fail.block().pos().x(),
                                fail.block().pos().y(),
                                fail.block().pos().z());
        Component message =
                fail.messageJson()
                        .map(json -> GsonComponentSerializer.gson().deserialize(json))
                        .orElse(null);
        PlayerBedFailEnterEvent event =
                new PlayerBedFailEnterEvent(
                        server.objects().player(fail.player()),
                        PlayerBedFailEnterEvent.FailReason.valueOf(fail.reason().name()),
                        bed,
                        fail.explode(),
                        message);
        manager.callEvent(event);
        fail.cancelled(event.isCancelled());
        fail.explode(event.getWillExplode());
        if (event.getMessage() != message) {
            fail.messageJson(
                    java.util.Optional.ofNullable(event.getMessage())
                            .map(text -> GsonComponentSerializer.gson().serialize(text)));
        }
    }

    void onDeepSleep(DeepSleep sleep) {
        if (!manager.hasListeners(PlayerDeepSleepEvent.class)) {
            return;
        }
        PlayerDeepSleepEvent event =
                new PlayerDeepSleepEvent(server.objects().player(sleep.player()));
        manager.callEvent(event);
        sleep.cancelled(event.isCancelled());
    }

    /**
     * Watching oneself again is the stop event; anything else is the start event, whose current
     * target is the player when nothing was watched, as on Paper.
     */
    void onSpectate(Spectate spectate) {
        if (spectate.next().isEmpty()) {
            if (spectate.previous().isPresent()
                    && manager.hasListeners(PlayerStopSpectatingEntityEvent.class)) {
                PlayerStopSpectatingEntityEvent event =
                        new PlayerStopSpectatingEntityEvent(
                                server.objects().player(spectate.player()),
                                server.objects().entity(spectate.previous().get()));
                manager.callEvent(event);
                spectate.cancelled(event.isCancelled());
            }
            return;
        }
        if (!manager.hasListeners(PlayerStartSpectatingEntityEvent.class)) {
            return;
        }
        Player player = server.objects().player(spectate.player());
        Entity current = spectate.previous().map(server.objects()::entity).orElse(player);
        PlayerStartSpectatingEntityEvent event =
                new PlayerStartSpectatingEntityEvent(
                        player, current, server.objects().entity(spectate.next().get()));
        manager.callEvent(event);
        spectate.cancelled(event.isCancelled());
    }

    void onCooldownReset(AttackCooldownReset reset) {
        if (!manager.hasListeners(PlayerAttackEntityCooldownResetEvent.class)) {
            return;
        }
        PlayerAttackEntityCooldownResetEvent event =
                new PlayerAttackEntityCooldownResetEvent(
                        server.objects().player(reset.player()),
                        server.objects().entity(reset.target()),
                        reset.strength());
        manager.callEvent(event);
        reset.cancelled(event.isCancelled());
    }

    void onConnectionClosed(ConnectionClosed closed) {
        if (!manager.hasListeners(PlayerConnectionCloseEvent.class)) {
            return;
        }
        manager.callEvent(
                new PlayerConnectionCloseEvent(
                        closed.uuid(), closed.name(), closed.address(), false));
    }

    void onRecipeDiscover(RecipeDiscover discover) {
        if (!manager.hasListeners(PlayerRecipeDiscoverEvent.class)) {
            return;
        }
        PlayerRecipeDiscoverEvent event =
                new PlayerRecipeDiscoverEvent(
                        server.objects().player(discover.player()),
                        NamespacedKey.fromString(discover.recipeKey()));
        manager.callEvent(event);
        discover.cancelled(event.isCancelled());
    }
}
