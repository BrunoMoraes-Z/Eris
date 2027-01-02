// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import dev.brms.eris.bridge.SpawnPointSet;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * Entry of the player state Mixins into the bridge (ADR-071 track B5): respawn point, attack, bed
 * failure, deep sleep, spectating, attack cooldown, closed connection and recipe unlock. One
 * volatile handler, null unless a plugin listens to one of these. The player methods require a real
 * player (ADR-016). A handler never throws: it answers with the game's own behaviour.
 */
public final class PlayerMomentMixinSupport {

    /** What a change of a respawn point asks for; a handler writes what a plugin changed. */
    public static final class Spawn {
        public ResourceKey<Level> dimension;

        /** Null removes the point. */
        public BlockPos position;

        public float angle;
        public boolean forced;

        /** Whether the game sends its own message. */
        public boolean notify;

        /** A plugin refused: only a lost point keeps this answer for later. */
        public boolean refused;

        public Spawn(
                ResourceKey<Level> dimension,
                BlockPos position,
                float angle,
                boolean forced,
                boolean notify) {
            this.dimension = dimension;
            this.position = position;
            this.angle = angle;
            this.forced = forced;
            this.notify = notify;
        }
    }

    /** What the Mixins call; implemented by the bridge's hooks. */
    public interface Handler {
        /** The respawn point is about to change. False when a plugin refused. */
        boolean spawnPoint(ServerPlayer player, SpawnPointSet.Cause cause, Spawn change);

        /** The player is about to attack. True when a plugin refused. */
        boolean refuseAttack(ServerPlayer player, Entity target, boolean willAttack);

        /** A hit is about to reset the attack cooldown. True when a plugin refused. */
        boolean refuseCooldownReset(ServerPlayer player, Entity target);

        /**
         * A sleep attempt at {@code bed} failed. True when the game's message must not follow:
         * refused, turned into an explosion, or answered with a plugin's message.
         */
        boolean bedFailed(ServerPlayer player, BlockPos bed, Player.BedSleepingProblem problem);

        /** The bed is about to explode. True when it must not. */
        boolean keepBed(ServerPlayer player, BlockPos bed);

        /** The sleeper is about to count as sleeping deeply. True when a plugin refused. */
        boolean refuseDeepSleep(ServerPlayer player);

        /** The camera is about to change. True when a plugin refused. */
        boolean refuseSpectate(ServerPlayer player, Entity previous, Entity next);

        /** A connection was closed and its disconnect handled. */
        void disconnected(Connection connection);

        /** A recipe is about to be unlocked. True when a plugin refused. */
        boolean refuseRecipe(ServerPlayer player, ResourceLocation recipe);
    }

    private static volatile Handler handler;

    // Told each new player object of a respawn, whoever listens (ADR-009 Amendment J).
    // One per bridge: a second bridge on the server must not take the first one's place.
    private static final List<Consumer<ServerPlayer>> PLACED = new CopyOnWriteArrayList<>();

    // The cause note of the next respawn point change. Server thread only.
    private static ServerPlayer causePlayer;
    private static SpawnPointSet.Cause cause;
    private static int copying;

    private PlayerMomentMixinSupport() {}

    public static Handler handler() {
        return handler;
    }

    public static void set(Handler next) {
        handler = next;
    }

    /** Adds one to be told when a respawn has put its new player object in the player list. */
    public static void addPlacedListener(Consumer<ServerPlayer> listener) {
        PLACED.add(listener);
    }

    public static void removePlacedListener(Consumer<ServerPlayer> listener) {
        PLACED.remove(listener);
    }

    /** {@code player} is the new object of a respawn and is in the player list. */
    public static void placed(ServerPlayer player) {
        for (Consumer<ServerPlayer> listener : PLACED) {
            listener.accept(player);
        }
    }

    /** Switches off what {@code held} still holds; a newer handler stays. */
    public static void clear(Handler held) {
        if (handler == held) {
            handler = null;
        }
    }

    public static boolean real(Player player) {
        return player instanceof ServerPlayer server
                && !(server instanceof FakePlayer)
                && server.server.isSameThread();
    }

    /** Notes why {@code player}'s respawn point is about to change. Only while a plugin listens. */
    public static void note(ServerPlayer player, SpawnPointSet.Cause why) {
        if (handler != null && player.server.isSameThread()) {
            causePlayer = player;
            cause = why;
        }
    }

    /**
     * Runs {@code change} with its cause noted and then puts back the note there was: a plugin's
     * change inside a sleep attempt leaves the attempt's note alone.
     */
    public static void withCause(ServerPlayer player, SpawnPointSet.Cause why, Runnable change) {
        ServerPlayer outerPlayer = causePlayer;
        SpawnPointSet.Cause outer = cause;
        note(player, why);
        try {
            change.run();
        } finally {
            causePlayer = outerPlayer;
            cause = outer;
        }
    }

    /** Drops a note of {@code player} that no change took. */
    public static void forget(ServerPlayer player) {
        if (causePlayer == player) {
            causePlayer = null;
            cause = null;
        }
    }

    /** The noted cause of the change of {@code player}, which the note then no longer holds. */
    public static SpawnPointSet.Cause takeCause(ServerPlayer player) {
        if (causePlayer != player) {
            return SpawnPointSet.Cause.UNKNOWN;
        }
        SpawnPointSet.Cause taken = cause;
        forget(player);
        return taken;
    }

    /**
     * NeoForge builds a new player object at a respawn and copies the point to it, which is not a
     * change a plugin hears of.
     */
    public static void copying(int delta) {
        copying += delta;
    }

    public static boolean isCopying() {
        return copying > 0;
    }

    public static boolean refuseRecipe(Handler hook, ServerPlayer player, ResourceLocation recipe) {
        return real(player) && hook.refuseRecipe(player, recipe);
    }
}
