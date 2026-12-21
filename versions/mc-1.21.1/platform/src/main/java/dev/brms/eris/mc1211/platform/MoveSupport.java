// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.portal.DimensionTransition;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * Entry of the movement Mixins into the bridge (ADR-030). The handler is null unless a plugin
 * listens to a movement hook, and every Mixin reads {@link PlatformHooks#MOVE} or {@link
 * PlatformHooks#TELEPORT} first, so a server without such plugins pays one volatile read and
 * returns. A handler never throws: on a failure it logs one line and answers {@link #ALLOW} (fail
 * open), so a bridge error never blocks a mod's teleport.
 *
 * <p>The counters below are main-thread state: every reader checks {@code isSameThread()} first.
 */
public final class MoveSupport {

    /** What a gate does after the hook ran. */
    public enum Kind {
        /** Run the game's code unchanged. */
        ALLOW,
        /** Do not move; the gate resends the player's position. */
        VETO,
        /** The handler already did what was needed; the gate only skips the game's move. */
        HANDLED,
        /** Move to {@link Verdict#level()} and the coordinates instead. */
        CHANGED
    }

    /** The outcome of one decision. Only {@link Kind#CHANGED} carries a destination. */
    public record Verdict(
            Kind kind, ServerLevel level, double x, double y, double z, float yaw, float pitch) {
        public static final Verdict ALLOW = new Verdict(Kind.ALLOW, null, 0, 0, 0, 0, 0);
        public static final Verdict VETO = new Verdict(Kind.VETO, null, 0, 0, 0, 0, 0);
        public static final Verdict HANDLED = new Verdict(Kind.HANDLED, null, 0, 0, 0, 0, 0);
    }

    /** What the Mixins call; implemented by the bridge. */
    public interface Handler {
        /**
         * A movement packet moved the player past Paper's threshold. {@link Kind#VETO} puts the
         * player back at {@code from}; {@link Kind#HANDLED} means the handler teleported the player
         * (a plugin changed the destination).
         */
        Verdict move(
                ServerPlayer player,
                double fromX,
                double fromY,
                double fromZ,
                float fromYaw,
                float fromPitch,
                double toX,
                double toY,
                double toZ,
                float toYaw,
                float toPitch);

        /** A same-level teleport to an absolute destination, before it happens. */
        Verdict teleport(ServerPlayer player, double x, double y, double z, float yaw, float pitch);

        /** A dimension change (or an ender pearl), after the mods' travel event. */
        Verdict dimension(ServerPlayer player, DimensionTransition transition);

        /** A game-originated teleport was vetoed; logged once per calling class. */
        void vetoed(ServerPlayer player, String kind);

        /** Called once per run when a gate was reached off the server thread. */
        void offThread(String where);
    }

    private static volatile Handler handler;
    private static volatile int generation;

    /** Main thread only: how many Eris-originated teleports are running (resync, move cancel). */
    private static int exempt;

    /** Main thread only: the player whose dimension change is being decided. */
    private static ServerPlayer deciding;

    private MoveSupport() {}

    /** The current handler, or null when no plugin listens to a movement hook. */
    public static Handler handler() {
        return handler;
    }

    public static void handler(Handler value) {
        handler = value;
    }

    /**
     * Removes the handler of a closing bridge and turns both gates off, unless another bridge took
     * over meanwhile (only tests open two).
     */
    public static void release(Handler owner) {
        if (handler == owner) {
            handler = null;
            PlatformHooks.MOVE.setActive(false);
            PlatformHooks.TELEPORT.setActive(false);
        }
    }

    /**
     * Counts activations of the move hook. A Mixin stores it with its last position and re-seeds
     * when it differs, so a position kept while the hook was off is never used.
     */
    public static int generation() {
        return generation;
    }

    /** Called when the move hook turns on. */
    public static void bumpGeneration() {
        generation++;
    }

    /**
     * Whether the gate must stay out of the way of this teleport: off thread (reported), fake
     * player, an Eris-originated teleport, or a move already decided for this player.
     */
    public static boolean skip(ServerPlayer player) {
        if (!player.server.isSameThread()) {
            Handler h = handler;
            if (h != null) {
                h.offThread("teleport");
            }
            return true;
        }
        return player instanceof FakePlayer || exempt > 0 || deciding == player;
    }

    /** Opens an Eris-originated teleport window; pair with {@link #endExempt()} in a finally. */
    public static void beginExempt() {
        exempt++;
    }

    public static void endExempt() {
        exempt--;
    }

    public static boolean exempt() {
        return exempt > 0;
    }

    /**
     * Marks the start of a dimension change this gate will decide. Returns false when the call is
     * not gated (off thread, fake player, exempt, nested); the caller then must not call {@link
     * #leave}.
     */
    public static boolean enter(ServerPlayer player) {
        if (!player.server.isSameThread()) {
            Handler h = handler;
            if (h != null) {
                h.offThread("changeDimension");
            }
            return false;
        }
        if (player instanceof FakePlayer || exempt > 0 || deciding != null) {
            return false;
        }
        deciding = player;
        return true;
    }

    public static void leave() {
        deciding = null;
    }

    /** Whether the dimension change of {@code player} is the one this gate is deciding. */
    public static boolean isDeciding(ServerPlayer player) {
        return deciding == player && exempt == 0;
    }

    /**
     * Sends the player's own position again, so a client that predicted a refused move is
     * corrected. The teleport is exempt: it is Eris's, not the game's.
     */
    public static void resync(ServerPlayer player) {
        exempt++;
        try {
            player.connection.teleport(
                    player.getX(),
                    player.getY(),
                    player.getZ(),
                    player.getYRot(),
                    player.getXRot());
        } finally {
            exempt--;
        }
    }

    /** Moves the player to the destination a plugin chose; exempt, the plugin already decided. */
    public static void relocate(ServerPlayer player, Verdict verdict) {
        exempt++;
        try {
            player.teleportTo(
                    verdict.level(),
                    verdict.x(),
                    verdict.y(),
                    verdict.z(),
                    verdict.yaw(),
                    verdict.pitch());
        } finally {
            exempt--;
        }
    }
}
