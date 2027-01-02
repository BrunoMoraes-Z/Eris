// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.event.entity.CreeperIgniteEvent;
import com.destroystokyo.paper.event.entity.EndermanAttackPlayerEvent;
import com.destroystokyo.paper.event.entity.EndermanEscapeEvent;
import dev.brms.eris.bridge.CreeperIgnite;
import dev.brms.eris.bridge.EndermanEscape;
import dev.brms.eris.bridge.EndermanStare;
import dev.brms.eris.bridge.EntityToggle;
import dev.brms.eris.bridge.HorseJump;
import dev.brms.eris.bridge.MobAnger;
import dev.brms.eris.bridge.PoseChange;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.Enderman;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.PigZombie;
import org.bukkit.entity.Pose;
import org.bukkit.event.entity.EntityPoseChangeEvent;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.entity.EntityToggleSwimEvent;
import org.bukkit.event.entity.HorseJumpEvent;
import org.bukkit.event.entity.PigZombieAngerEvent;

/**
 * The Bukkit events of ADR-071 track E2 (movement states of mobs). Each handler checks for a
 * listener before it builds anything. A mob whose wrapper has not the type an event needs, such as
 * a mod's own, raises none.
 */
@SuppressWarnings({
    "deprecation",
    "removal"
}) // Paper marks some of these events and still fires them
final class MobMovementEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    MobMovementEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    void onGlide(EntityToggle hook) {
        if (!manager.hasListeners(EntityToggleGlideEvent.class)
                || !(server.objects().entity(hook.entity()) instanceof LivingEntity living)) {
            return;
        }
        var event = new EntityToggleGlideEvent(living, hook.on());
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
    }

    void onSwim(EntityToggle hook) {
        if (!manager.hasListeners(EntityToggleSwimEvent.class)
                || !(server.objects().entity(hook.entity()) instanceof LivingEntity living)) {
            return;
        }
        var event = new EntityToggleSwimEvent(living, hook.on());
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
    }

    void onPose(PoseChange hook) {
        if (!manager.hasListeners(EntityPoseChangeEvent.class)) {
            return;
        }
        Pose pose = pose(hook.pose());
        if (pose != null) {
            manager.callEvent(
                    new EntityPoseChangeEvent(server.objects().entity(hook.entity()), pose));
        }
    }

    /** The Bukkit constant of a game pose, or null for one that has none, such as a mod's. */
    static Pose pose(String game) {
        if (game.equals("CROUCHING")) {
            return Pose.SNEAKING;
        }
        for (Pose pose : Pose.values()) {
            if (pose.name().equals(game)) {
                return pose;
            }
        }
        return null;
    }

    void onHorseJump(HorseJump hook) {
        if (!manager.hasListeners(HorseJumpEvent.class)
                || !(server.objects().entity(hook.horse()) instanceof AbstractHorse horse)) {
            return;
        }
        var event = new HorseJumpEvent(horse, hook.power());
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
    }

    void onIgnite(CreeperIgnite hook) {
        if (!manager.hasListeners(CreeperIgniteEvent.class)
                || !(server.objects().entity(hook.creeper()) instanceof Creeper creeper)) {
            return;
        }
        var event = new CreeperIgniteEvent(creeper, hook.ignited());
        hook.cancelled(!event.callEvent());
        hook.ignited(event.isIgnited());
    }

    /** The anger of a warden belongs to another track. */
    void onAnger(MobAnger hook) {
        if (hook.kind() != MobAnger.Kind.ZOMBIFIED_PIGLIN
                || !manager.hasListeners(PigZombieAngerEvent.class)
                || !(server.objects().entity(hook.entity()) instanceof PigZombie piglin)) {
            return;
        }
        var event =
                new PigZombieAngerEvent(
                        piglin,
                        hook.target().map(server.objects()::entity).orElse(null),
                        hook.newAnger());
        manager.callEvent(event);
        hook.newAnger(event.getNewAnger());
        hook.cancelled(event.isCancelled());
    }

    void onStare(EndermanStare hook) {
        if (!manager.hasListeners(EndermanAttackPlayerEvent.class)
                || !(server.objects().entity(hook.enderman()) instanceof Enderman enderman)) {
            return;
        }
        var event = new EndermanAttackPlayerEvent(enderman, server.objects().player(hook.player()));
        event.setCancelled(hook.cancelled());
        hook.cancelled(!event.callEvent());
    }

    void onEscape(EndermanEscape hook) {
        if (!manager.hasListeners(EndermanEscapeEvent.class)
                || !(server.objects().entity(hook.enderman()) instanceof Enderman enderman)) {
            return;
        }
        var event =
                new EndermanEscapeEvent(
                        enderman, EndermanEscapeEvent.Reason.valueOf(hook.reason().name()));
        hook.cancelled(!event.callEvent());
    }
}
