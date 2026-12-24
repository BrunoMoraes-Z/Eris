// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import dev.brms.eris.bridge.HangingBreak;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.item.context.UseOnContext;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * Entry of the hanging and object damage Mixins into the bridge (ADR-039 section 5). Each hook
 * switch is one volatile handler field, null unless a plugin listens. A handler never throws and
 * never turns a "no" of the game or of a mod into a "yes".
 */
public final class HangingMixinSupport {

    /** A real player about to hang a painting or a frame. */
    public interface Place {
        /** {@code hanging} passed the game's own test and is not in the world yet. */
        boolean placeRefused(
                ServerPlayer player,
                HangingEntity hanging,
                BlockPos support,
                Direction face,
                InteractionHand hand);
    }

    /** A block-attached entity about to break. */
    public interface Break {
        /**
         * @param remover the responsible entity, or null
         * @return true when a plugin refused it, or removed the entity itself
         */
        boolean breakRefused(Entity entity, HangingBreak.Cause cause, Entity remover);
    }

    /** Damage about to act on a frame's item, a crystal or a stand. */
    public interface Damage {
        /**
         * @return true when a plugin refused it, or removed the entity itself
         */
        boolean damageRefused(Entity victim, DamageSource source, float amount);
    }

    private static volatile Place place;
    private static volatile Break breaking;
    private static volatile Damage damage;

    private HangingMixinSupport() {}

    public static Place place() {
        return place;
    }

    public static Break breaking() {
        return breaking;
    }

    public static Damage damage() {
        return damage;
    }

    public static void set(Place placeHandler, Break breakHandler, Damage damageHandler) {
        place = placeHandler;
        breaking = breakHandler;
        damage = damageHandler;
    }

    /** Switches off what {@code handler} still holds; a newer handler's switches stay. */
    public static void clear(Object handler) {
        if (place == handler) {
            place = null;
        }
        if (breaking == handler) {
            breaking = null;
        }
        if (damage == handler) {
            damage = null;
        }
    }

    /**
     * A hanging item is about to place its entity: whether a plugin refused it. Real players only
     * (ADR-016). On a refusal the client, which predicted the used item, is sent its inventory
     * again.
     */
    public static boolean placeRefused(Place handler, HangingEntity hanging, UseOnContext context) {
        if (!(context.getPlayer() instanceof ServerPlayer player) || player instanceof FakePlayer) {
            return false;
        }
        ServerLevel level = FireMixinSupport.serverLevel(context.getLevel());
        if (level == null) {
            return false;
        }
        // The game records block snapshots while an item is used: a plugin's own writes during
        // the event must not become part of this use.
        boolean capturing = level.captureBlockSnapshots;
        level.captureBlockSnapshots = false;
        boolean refused;
        try {
            refused =
                    handler.placeRefused(
                            player,
                            hanging,
                            context.getClickedPos(),
                            context.getClickedFace(),
                            context.getHand());
        } finally {
            level.captureBlockSnapshots = capturing;
        }
        // A mod may build a player that is no FakePlayer and still has no connection.
        if (refused && player.connection != null) {
            player.containerMenu.sendAllDataToRemote();
        }
        return refused;
    }

    /** Whether a plugin refused the break of {@code entity}; false off the server thread. */
    public static boolean breakRefused(
            Break handler, Entity entity, HangingBreak.Cause cause, Entity remover) {
        ServerLevel level = FireMixinSupport.serverLevel(entity.level());
        if (level == null) {
            return false;
        }
        boolean capturing = level.captureBlockSnapshots;
        level.captureBlockSnapshots = false;
        try {
            return handler.breakRefused(entity, cause, remover);
        } finally {
            level.captureBlockSnapshots = capturing;
        }
    }

    /** Whether a plugin refused the damage; false off the server thread. */
    public static boolean damageRefused(
            Damage handler, Entity victim, DamageSource source, float amount) {
        ServerLevel level = FireMixinSupport.serverLevel(victim.level());
        if (level == null) {
            return false;
        }
        boolean capturing = level.captureBlockSnapshots;
        level.captureBlockSnapshots = false;
        try {
            return handler.damageRefused(victim, source, amount);
        } finally {
            level.captureBlockSnapshots = capturing;
        }
    }
}
