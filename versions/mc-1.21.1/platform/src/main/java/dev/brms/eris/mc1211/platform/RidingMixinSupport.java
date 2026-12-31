// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/**
 * Entry of the riding Mixins into the bridge (ADR-062). Each hook switch is one volatile handler
 * field, null unless a plugin listens. A handler never throws.
 */
public final class RidingMixinSupport {

    /** An entity about to ride another. */
    public interface Mount {
        /**
         * @return true when a plugin refused it
         */
        boolean mountRefused(Entity rider, Entity mount);
    }

    /** An entity about to leave what it rides. */
    public interface Dismount {
        /**
         * @param cancellable whether a refusal would count now
         * @return true when a plugin refused it
         */
        boolean dismountRefused(Entity rider, Entity mount, boolean cancellable);
    }

    private static volatile Mount mount;
    private static volatile Dismount dismount;

    /**
     * How many refusals of one rider count in one server tick, anew after each player packet that
     * can cause an exit. More than one click and the game ask for, and few enough to end a mod that
     * asks again from inside its own call (two calls deep for each refusal).
     */
    public static final int REFUSALS_PER_TICK = 8;

    // Server thread only. The depth of the restore of a joining player's saved ride, and whether a
    // handler separated two of its parts.
    private static int restoring;
    private static boolean separated;

    // Server thread only. Above 0 while the entities of a saved ride are loaded into the world.
    private static int loading;

    // Server thread only, all levels together. Above 0 while a chunk is promoted to full or its
    // entities are added. No safe point resets it.
    private static int chunkLoads;

    // Server thread only. Above 0 while dismount handlers run.
    private static int dismounts;

    // Server thread only. Counts the player packets that can cause an exit, while plugins listen.
    private static int packets;

    private RidingMixinSupport() {}

    /** Around the load of a joining player's saved ride, with or without a mount listener. */
    public static void loadingSavedRide(int delta) {
        loading += delta;
    }

    /**
     * Whether the entity joining the world now is part of a saved ride: refusing its spawn would
     * destroy it and its contents.
     */
    public static boolean loadingSavedRide() {
        return loading > 0;
    }

    /** For a handler's own spawns: they are not part of the ride. Returns what to restore. */
    public static int suspendSavedRide() {
        int was = loading;
        loading = 0;
        return was;
    }

    /**
     * For the same handlers: what they mount themselves is judged as usual. Returns what to
     * restore.
     */
    public static int suspendRestoring() {
        int was = restoring;
        restoring = 0;
        return was;
    }

    /**
     * Around the whole promotion of a chunk to full, and around the addition of the entities a
     * chunk brings, their rides included. Nothing suspends it, unlike the saved ride: the load is
     * still on the stack while a mod's listener runs, so what that listener mounts or spawns is not
     * asked about either.
     */
    public static void loadingChunk(int delta) {
        chunkLoads += delta;
    }

    /**
     * Whether a chunk is being promoted or is adding its entities now: no plugin handler may run,
     * one that loads a chunk would wait for itself. Server thread.
     */
    public static boolean chunkLoading() {
        return chunkLoads > 0;
    }

    /** Whether the calling thread is the server's, the only one the depths here are counted on. */
    public static boolean onServerThread() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        return server != null && server.isSameThread();
    }

    /** A new saved ride is about to be loaded. */
    public static void newSavedRide() {
        separated = false;
    }

    /** Around the loading and boarding of a saved ride, its passengers included. */
    public static void restoring(int delta) {
        restoring += delta;
    }

    /**
     * Whether the game must not discard the saved ride it could not put its player back on: a
     * plugin took one part away from the other, and the parts stay where they are.
     */
    public static boolean keepSavedRide() {
        return separated;
    }

    /** A player packet that can cause an exit is handled now: a refusal budget of its own. */
    public static void playerPacket() {
        packets++;
    }

    public static Mount mount() {
        return mount;
    }

    public static Dismount dismount() {
        return dismount;
    }

    public static void set(Mount mountHandler, Dismount dismountHandler) {
        mount = mountHandler;
        dismount = dismountHandler;
    }

    /** Switches off what {@code handler} still holds; a newer handler's switches stay. */
    public static void clear(Object handler) {
        if (mount == handler) {
            mount = null;
        }
        if (dismount == handler) {
            dismount = null;
        }
    }

    /**
     * Whether plugins are asked about this rider: on the server thread, in a world and not a fake
     * player. A rider spawned with its ride is in no world yet; one that comes with a chunk already
     * is, see {@link #loadingChunk}.
     */
    public static boolean asks(Entity rider) {
        return rider.isAddedToLevel()
                && chunkLoads == 0
                && !(rider instanceof FakePlayer)
                && FireMixinSupport.serverLevel(rider.level()) != null;
    }

    /**
     * {@link Mount#mountRefused}, and afterwards the conditions the handlers can break: true means
     * the ride must not start.
     */
    public static boolean mountRefused(Mount handler, Entity rider, Entity mountEntity) {
        ServerLevel level = (ServerLevel) rider.level();
        net.minecraft.world.level.Level mountLevel = mountEntity.level();
        // While a saved ride is restored the game discards a vehicle its player cannot board, so a
        // plugin's refusal is not honoured. What the handlers mount themselves is judged as usual.
        int saved = suspendRestoring();
        boolean refused;
        boolean capturing = level.captureBlockSnapshots;
        level.captureBlockSnapshots = false;
        try {
            refused = handler.mountRefused(rider, mountEntity);
        } finally {
            level.captureBlockSnapshots = capturing;
            restoring = saved;
        }
        boolean apart =
                rider.isRemoved()
                        || mountEntity.isRemoved()
                        || rider.level() != level
                        || mountEntity.level() != mountLevel;
        if (saved > 0) {
            // Never a rider in one world and its mount in another.
            apart |= rider.level() != mountEntity.level();
            separated |= apart;
            return apart;
        }
        if (refused || apart) {
            return true;
        }
        // The game tested for a loop before the handlers ran.
        return isVehicleOf(rider, mountEntity);
    }

    /** Whether {@code vehicle} is among what {@code rider} rides, directly or through others. */
    public static boolean isVehicleOf(Entity vehicle, Entity rider) {
        for (Entity e = rider.getVehicle(); e != null; e = e.getVehicle()) {
            if (e == vehicle) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether {@code rider} boarding {@code target} would close a loop the game cannot see. While
     * dismount handlers run, the one leaving has no vehicle but is still on the passenger list, so
     * the game's own test, which follows vehicles, lets its mount board it and then recurses
     * without end. False, at no cost, outside those handlers.
     */
    public static boolean boardsOwnPassenger(Entity rider, Entity target) {
        return dismounts > 0 && carries(rider, target);
    }

    private static boolean carries(Entity from, Entity wanted) {
        for (Entity passenger : from.getPassengers()) {
            if (passenger == wanted || carries(passenger, wanted)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether a refused exit can be honoured: nothing forces it and both sides can go on riding
     * together.
     */
    public static boolean cancellable(Entity rider, Entity mountEntity) {
        // A limit per rider, tick and player packet: a mod that asks again until the rider is off
        // (AE2 spatial storage recurses) gets its way in the end, a player who clicks again does
        // not.
        return !((RidingGuard) rider).eris$exitForced()
                && ((RidingGuard) rider).eris$refusals(tick(rider), packets) < REFUSALS_PER_TICK
                && !((RidingGuard) mountEntity).eris$exitForced()
                && stays(rider)
                && stays(mountEntity)
                && rider.level() == mountEntity.level();
    }

    private static boolean stays(Entity entity) {
        return !entity.isRemoved()
                && !(entity instanceof LivingEntity living && living.isDeadOrDying())
                && !(entity instanceof ServerPlayer player && player.hasDisconnected());
    }

    /**
     * {@link Dismount#dismountRefused} with the rider unable to mount anything while the handlers
     * run; true only when the refusal still counts afterwards.
     */
    public static boolean dismountRefused(Dismount handler, Entity rider, Entity mountEntity) {
        ServerLevel level = (ServerLevel) rider.level();
        boolean cancellable = cancellable(rider, mountEntity);
        RidingGuard guard = (RidingGuard) rider;
        boolean nested = guard.eris$dismounting();
        guard.eris$dismounting(true);
        boolean capturing = level.captureBlockSnapshots;
        level.captureBlockSnapshots = false;
        boolean refused;
        dismounts++;
        try {
            refused = handler.dismountRefused(rider, mountEntity, cancellable);
        } finally {
            dismounts--;
            level.captureBlockSnapshots = capturing;
            guard.eris$dismounting(nested);
        }
        // A handler may have removed one side or sent it away: keeping the ride then would leave a
        // ghost rider.
        boolean kept =
                refused
                        && cancellable
                        && cancellable(rider, mountEntity)
                        && rider.level() == level
                        && mountEntity.getPassengers().contains(rider)
                        // Restoring the ride must not close a loop.
                        && !isVehicleOf(rider, mountEntity);
        if (kept) {
            guard.eris$refused(tick(rider), packets);
        }
        return kept;
    }

    /** Whether a plugin's refusal kept this rider on in the current tick. */
    public static boolean refusedNow(Entity rider) {
        return rider.level() instanceof ServerLevel
                && ((RidingGuard) rider).eris$refusedIn(tick(rider));
    }

    private static int tick(Entity entity) {
        return ((ServerLevel) entity.level()).getServer().getTickCount();
    }
}
