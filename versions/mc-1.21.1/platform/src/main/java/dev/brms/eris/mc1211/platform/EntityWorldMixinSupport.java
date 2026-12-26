// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import dev.brms.eris.bridge.EntityBlockChange;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * Entry of the Mixins of entities that change blocks (ADR-045) into the bridge. Each of the three
 * switches is one volatile handler field, null unless a plugin listens. A {@code FakePlayer} never
 * reaches a plugin (ADR-016), nor does anything off the server thread. A handler never throws and
 * never turns a "no" of the game or of a mod into a "yes".
 */
public final class EntityWorldMixinSupport {

    /** The plugin side of the three hooks. */
    public interface Handler {
        /** {@code entity} is about to set {@code newState} at {@code pos}: whether to refuse. */
        boolean changeRefused(
                ServerLevel level,
                Entity entity,
                BlockPos pos,
                BlockState newState,
                EntityBlockChange.Kind kind);

        /** {@code entity} is about to act on {@code pos} by touching it: whether to refuse. */
        boolean useRefused(ServerLevel level, Entity entity, BlockPos pos);

        /**
         * {@code entity} is about to form {@code proposed} at {@code pos}. Returns the state to
         * set, which a plugin may have replaced, or null when it refused.
         */
        BlockState formed(ServerLevel level, Entity entity, BlockPos pos, BlockState proposed);
    }

    private static volatile Handler change;
    private static volatile Handler use;
    private static volatile Handler form;

    private EntityWorldMixinSupport() {}

    public static Handler change() {
        return change;
    }

    public static Handler use() {
        return use;
    }

    public static Handler form() {
        return form;
    }

    public static void set(Handler changeHandler, Handler useHandler, Handler formHandler) {
        change = changeHandler;
        use = useHandler;
        form = formHandler;
    }

    /** Switches off what {@code handler} still holds; a newer handler's switches stay. */
    public static void clear(Object handler) {
        if (change == handler) {
            change = null;
        }
        if (use == handler) {
            use = null;
        }
        if (form == handler) {
            form = null;
        }
    }

    /** Whether a plugin refused that {@code entity} sets {@code newState} at {@code pos}. */
    public static boolean changeRefused(
            Handler handler, Level level, Entity entity, BlockPos pos, BlockState newState) {
        return changeRefused(handler, level, entity, pos, newState, EntityBlockChange.Kind.CHANGE);
    }

    /**
     * Whether a plugin refused that {@code entity} takes the block at {@code pos} away: what is
     * reported to be set is what the fluid of the block leaves behind.
     */
    public static boolean removalRefused(
            Handler handler, Level level, Entity entity, BlockPos pos, BlockState removed) {
        return changeRefused(
                handler, level, entity, pos, removed.getFluidState().createLegacyBlock());
    }

    /** Whether a plugin refused that {@code entity} finishes breaking the door at {@code pos}. */
    public static boolean doorRefused(Handler handler, Level level, Entity entity, BlockPos pos) {
        return changeRefused(
                handler,
                level,
                entity,
                pos,
                level.getBlockState(pos).getFluidState().createLegacyBlock(),
                EntityBlockChange.Kind.BREAK_DOOR);
    }

    private static boolean changeRefused(
            Handler handler,
            Level level,
            Entity entity,
            BlockPos pos,
            BlockState newState,
            EntityBlockChange.Kind kind) {
        ServerLevel server = level(level, entity);
        if (server == null) {
            return false;
        }
        // A mod may ask from inside a captured placement: a plugin's own writes during the event
        // must not become part of it.
        boolean capturing = server.captureBlockSnapshots;
        server.captureBlockSnapshots = false;
        try {
            return handler.changeRefused(server, entity, pos, newState, kind);
        } finally {
            server.captureBlockSnapshots = capturing;
        }
    }

    /** Whether a plugin refused that {@code entity} acts on {@code pos} by touching it. */
    public static boolean useRefused(Handler handler, Level level, Entity entity, BlockPos pos) {
        ServerLevel server = level(level, entity);
        if (server == null) {
            return false;
        }
        boolean capturing = server.captureBlockSnapshots;
        server.captureBlockSnapshots = false;
        try {
            return handler.useRefused(server, entity, pos);
        } finally {
            server.captureBlockSnapshots = capturing;
        }
    }

    /**
     * The state {@code entity} may form at {@code pos}: {@code proposed} itself when nobody is
     * asked, a plugin's replacement, or null when it refused.
     */
    public static BlockState formed(
            Handler handler, Level level, Entity entity, BlockPos pos, BlockState proposed) {
        ServerLevel server = level(level, entity);
        if (server == null) {
            return proposed;
        }
        boolean capturing = server.captureBlockSnapshots;
        server.captureBlockSnapshots = false;
        try {
            return handler.formed(server, entity, pos, proposed);
        } finally {
            server.captureBlockSnapshots = capturing;
        }
    }

    /** The server level of a site that asks plugins about {@code entity}, or null. */
    private static ServerLevel level(Level level, Entity entity) {
        return entity instanceof FakePlayer ? null : FireMixinSupport.serverLevel(level);
    }
}
