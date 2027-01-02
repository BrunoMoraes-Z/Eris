// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockPhysics;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.PhysicsMixinSupport;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * The physics hook (ADR-071 H1), asked by the Mixins at every neighbour update while a plugin
 * listens. Nothing is pooled or remembered per position: a handler that changes blocks starts
 * nested questions, as on Paper.
 */
final class ErisPhysicsHooks implements PhysicsMixinSupport.Handler {

    private final System.Logger logger;
    private final SimpleHookPoint<BlockPhysics> hook;
    private final ActivatingHookPoint<BlockPhysics> active;
    // Server thread only. Making the key text allocates, and almost every update is in one world.
    private ResourceKey<Level> lastDimension;
    private String lastKey;
    // Server thread only. One supplier per state, so a question allocates none; bounded by the
    // block states of the game.
    private final Map<BlockState, Supplier<String>> texts = new IdentityHashMap<>();
    private boolean failed;
    // Guarded by this.
    private boolean closed;

    ErisPhysicsHooks(System.Logger logger) {
        this.logger = logger;
        this.hook = new SimpleHookPoint<>("block.physics", logger);
        this.active = new ActivatingHookPoint<>(hook, this::sync);
    }

    HookPoint<BlockPhysics> physics() {
        return active;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        if (hook.hasSubscribers()) {
            PhysicsMixinSupport.set(this);
        } else {
            PhysicsMixinSupport.clear(this);
        }
    }

    synchronized void close() {
        closed = true;
        PhysicsMixinSupport.clear(this);
    }

    @Override
    public boolean refused(
            Level level, BlockState changed, BlockPos pos, BlockPos source, boolean guardChange) {
        try {
            // Nothing is asked off the server thread (world generation, mods' own threads) or
            // while a chunk is promoted; the update then happens as without a listener.
            if (!hook.hasSubscribers()
                    || !(level instanceof ServerLevel server)
                    || !server.getServer().isSameThread()
                    || PromotionGuard.active()) {
                return false;
            }
            // One chunk lookup for the read before and the read after, and one that loads
            // nothing: an update may name a block in a chunk the game has not read.
            LevelChunk chunk =
                    guardChange || changed == null
                            ? server.getChunkSource()
                                    .getChunkNow(
                                            SectionPos.blockToSectionCoord(pos.getX()),
                                            SectionPos.blockToSectionCoord(pos.getZ()))
                            : null;
            // A block that names no state is asked about for the one in the world.
            if (chunk == null && changed == null) {
                return false;
            }
            BlockState current = chunk == null ? null : chunk.getBlockState(pos);
            BlockState reported = changed == null ? current : changed;
            String key = key(server);
            BlockRef block = ref(key, pos);
            BlockPhysics payload =
                    new BlockPhysics(
                            block, text(reported), source.equals(pos) ? block : ref(key, source));
            // A handler's own writes are not part of a capture of a mod or the game around this.
            boolean capturing = server.captureBlockSnapshots;
            server.captureBlockSnapshots = false;
            try {
                hook.fire(payload);
            } finally {
                server.captureBlockSnapshots = capturing;
            }
            // Handing a replaced block its old state's reaction could remove or drop what the
            // handler put there.
            return payload.cancelled()
                    || guardChange && chunk != null && chunk.getBlockState(pos) != current;
        } catch (Throwable t) {
            if (!failed) {
                failed = true;
                logger.log(
                        System.Logger.Level.WARNING,
                        "Eris block hook 'physics' failed and was skipped (the game goes on): "
                                + t);
            }
            return false;
        }
    }

    private Supplier<String> text(BlockState state) {
        Supplier<String> text = texts.get(state);
        if (text == null) {
            String formatted = McBlocks.format(state);
            text = () -> formatted;
            texts.put(state, text);
        }
        return text;
    }

    private String key(ServerLevel level) {
        ResourceKey<Level> dimension = level.dimension();
        if (dimension != lastDimension) {
            lastKey = dimension.location().toString();
            lastDimension = dimension;
        }
        return lastKey;
    }

    private static BlockRef ref(String key, BlockPos pos) {
        return new BlockRef(key, new BlockCoord(pos.getX(), pos.getY(), pos.getZ()));
    }
}
