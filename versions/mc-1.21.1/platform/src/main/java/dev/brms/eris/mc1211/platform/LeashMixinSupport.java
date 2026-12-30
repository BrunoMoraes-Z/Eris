// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import dev.brms.eris.bridge.EntityUnleash;
import net.minecraft.network.protocol.game.ClientboundSetEntityLinkPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * Entry of the leash Mixins into the bridge (ADR-071 track B1). Each switch is one volatile
 * handler, null unless a plugin listens. Players are real players only (ADR-016).
 */
public final class LeashMixinSupport {

    /** A player is about to tie an entity to a holder. */
    public interface Leash {
        /** False when a plugin refused. Never throws. */
        boolean leashes(Entity entity, Entity holder, ServerPlayer player, boolean offHand);
    }

    /** What happens to a lead about to come off. */
    public enum Outcome {
        /** A plugin keeps it on. */
        REFUSED,
        /** It comes off and drops as an item. */
        DROP,
        /** It comes off without an item. */
        KEEP
    }

    /** A lead is about to come off. */
    public interface Unleash {
        /**
         * @param player null when no player takes it off
         * @param drop whether the game would drop the lead item
         */
        Outcome unleash(
                Entity entity,
                EntityUnleash.Reason reason,
                ServerPlayer player,
                boolean offHand,
                boolean drop);
    }

    private static volatile Leash leash;
    private static volatile Unleash unleash;
    // Server thread: the hand of the lead item used on a fence.
    private static boolean fenceOffHand;

    private LeashMixinSupport() {}

    public static Leash leash() {
        return leash;
    }

    public static void setLeash(Leash handler) {
        leash = handler;
    }

    public static void clearLeash(Leash handler) {
        if (leash == handler) {
            leash = null;
        }
    }

    public static Unleash unleash() {
        return unleash;
    }

    public static void setUnleash(Unleash handler) {
        unleash = handler;
    }

    public static void clearUnleash(Unleash handler) {
        if (unleash == handler) {
            unleash = null;
        }
    }

    /** Whether events about {@code entity} may be raised from this thread. */
    public static boolean onServer(Entity entity) {
        return entity.level() instanceof ServerLevel level && level.getServer().isSameThread();
    }

    /** The real player behind {@code player}, or null. */
    public static ServerPlayer real(Player player) {
        return player instanceof ServerPlayer real
                        && !(real instanceof FakePlayer)
                        && real.server.isSameThread()
                ? real
                : null;
    }

    /** Puts the client's leash line back after a refusal. */
    public static void resend(ServerPlayer player, Entity entity) {
        if (player.connection != null && entity instanceof Leashable leashable) {
            player.connection.send(
                    new ClientboundSetEntityLinkPacket(entity, leashable.getLeashHolder()));
        }
    }

    public static boolean fenceOffHand() {
        return fenceOffHand;
    }

    public static void fenceOffHand(boolean offHand) {
        fenceOffHand = offHand;
    }
}
