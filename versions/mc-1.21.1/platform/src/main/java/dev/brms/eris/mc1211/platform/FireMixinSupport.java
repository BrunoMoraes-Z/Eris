// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import dev.brms.eris.bridge.BlockIgnite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * Entry of the fire Mixins into the bridge (ADR-039). Each hook switch is one volatile handler
 * field, null unless a plugin listens to an event that site can fire, so a server without such
 * plugins pays one volatile read and the Mixin keeps the game's own value. A handler never throws
 * and never turns a "no" of the game or of a mod into a "yes".
 */
public final class FireMixinSupport {

    /** What the Mixins call; implemented by the bridge's fire hooks. */
    public interface Handler {
        /**
         * Fire is about to appear at {@code pos}.
         *
         * @param source the igniting block, or null
         * @param entity the igniting entity, or null
         * @return true when a plugin refused it
         */
        boolean igniteRefused(
                ServerLevel level,
                BlockPos pos,
                BlockIgnite.Cause cause,
                BlockPos source,
                Entity entity);

        /**
         * The fire at {@code source} is about to set {@code state} at {@code target}. Returns false
         * when the game must not do it: a plugin refused, or the handler wrote a different state
         * itself.
         */
        boolean spread(
                ServerLevel level, BlockPos target, BlockState state, int flags, BlockPos source);

        /** The fire on side {@code face} of {@code pos} is about to burn the block there. */
        boolean burnRefused(ServerLevel level, BlockPos pos, Direction face);
    }

    private static volatile Handler ignite;
    private static volatile Handler spreading;
    private static volatile Handler burn;

    private FireMixinSupport() {}

    /** The switch of the ignition sites other than fire spread. */
    public static Handler ignite() {
        return ignite;
    }

    /** The switch of the spread site: on while ignite or spread has a subscriber. */
    public static Handler spreading() {
        return spreading;
    }

    public static Handler burn() {
        return burn;
    }

    /** Switches off what {@code handler} still holds; a newer handler's switches stay. */
    public static void clear(Handler handler) {
        if (ignite == handler) {
            ignite = null;
        }
        if (spreading == handler) {
            spreading = null;
        }
        if (burn == handler) {
            burn = null;
        }
    }

    public static void set(Handler igniteHandler, Handler spreadHandler, Handler burnHandler) {
        ignite = igniteHandler;
        spreading = spreadHandler;
        burn = burnHandler;
    }

    /** The server level of a hook site, or null off the server thread or outside a server. */
    public static ServerLevel serverLevel(Level level) {
        return level instanceof ServerLevel server && server.getServer().isSameThread()
                ? server
                : null;
    }

    /** {@link #serverLevel(Level)} for the sites that only hand an accessor. */
    public static ServerLevel serverLevel(LevelAccessor level) {
        return level instanceof ServerLevel server && server.getServer().isSameThread()
                ? server
                : null;
    }

    /**
     * A flint and steel or a fire charge is about to place fire at the clicked face: whether a
     * plugin refused it. Real players only (ADR-016): a fake player, a dispenser or a machine
     * without a player keeps the game's behaviour. On a refusal the client, which predicted the
     * fire and the item use, is sent the block and its inventory again.
     */
    public static boolean useRefused(UseOnContext context, BlockIgnite.Cause cause) {
        Handler handler = ignite;
        if (handler == null
                || !(context.getPlayer() instanceof ServerPlayer player)
                || player instanceof FakePlayer) {
            return false;
        }
        ServerLevel level = serverLevel(context.getLevel());
        if (level == null) {
            return false;
        }
        BlockPos pos = context.getClickedPos().relative(context.getClickedFace());
        // The game records block snapshots while an item is used: a plugin's own writes during
        // the event must not become part of this placement, or be left unsent when it fails.
        boolean capturing = level.captureBlockSnapshots;
        level.captureBlockSnapshots = false;
        boolean refused;
        try {
            refused = handler.igniteRefused(level, pos, cause, null, player);
        } finally {
            level.captureBlockSnapshots = capturing;
        }
        if (!refused) {
            return false;
        }
        // A mod may build a player that is no FakePlayer and still has no connection.
        if (player.connection != null) {
            player.connection.send(new ClientboundBlockUpdatePacket(level, pos));
            player.containerMenu.sendAllDataToRemote();
        }
        return true;
    }
}
