// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.EntityBlockChange;
import dev.brms.eris.bridge.EntityBlockForm;
import dev.brms.eris.bridge.EntityBlockUse;
import dev.brms.eris.bridge.EntityWorldHooks;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.EntityWorldMixinSupport;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The hooks of entities that change blocks (ADR-045), decided at the action site by their Mixins
 * after every mod had its say, so a cancel is final. Each switch ({@link EntityWorldMixinSupport})
 * is on only while a plugin listens.
 *
 * <p>A listener may remove the entity or change the block itself: the game's action then no longer
 * applies to what was asked about, and the answer is a refusal.
 */
final class ErisEntityWorldHooks implements EntityWorldHooks, EntityWorldMixinSupport.Handler {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<EntityBlockChange> changeHook;
    private final SimpleHookPoint<EntityBlockUse> useHook;
    private final SimpleHookPoint<EntityBlockForm> formHook;
    private final ActivatingHookPoint<EntityBlockChange> changeActive;
    private final ActivatingHookPoint<EntityBlockUse> useActive;
    private final ActivatingHookPoint<EntityBlockForm> formActive;
    private final Set<String> failures = ConcurrentHashMap.newKeySet();
    // Guarded by this.
    private boolean closed;

    ErisEntityWorldHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.changeHook = new SimpleHookPoint<>("entity.changeBlock", logger);
        this.useHook = new SimpleHookPoint<>("entity.useBlock", logger);
        this.formHook = new SimpleHookPoint<>("entity.formBlock", logger);
        this.changeActive = new ActivatingHookPoint<>(changeHook, this::sync);
        this.useActive = new ActivatingHookPoint<>(useHook, this::sync);
        this.formActive = new ActivatingHookPoint<>(formHook, this::sync);
    }

    @Override
    public HookPoint<EntityBlockChange> changeBlock() {
        return changeActive;
    }

    @Override
    public HookPoint<EntityBlockUse> useBlock() {
        return useActive;
    }

    @Override
    public HookPoint<EntityBlockForm> formBlock() {
        return formActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        EntityWorldMixinSupport.set(
                changeHook.hasSubscribers() ? this : null,
                useHook.hasSubscribers() ? this : null,
                formHook.hasSubscribers() ? this : null);
    }

    synchronized void close() {
        closed = true;
        EntityWorldMixinSupport.clear(this);
    }

    @Override
    public boolean changeRefused(
            ServerLevel level,
            Entity entity,
            BlockPos pos,
            BlockState newState,
            EntityBlockChange.Kind kind) {
        try {
            if (!changeHook.hasSubscribers() || PromotionGuard.active()) {
                return false;
            }
            BlockState before = level.getBlockState(pos);
            boolean wasRemoved = entity.isRemoved();
            EntityBlockChange payload =
                    new EntityBlockChange(
                            kind,
                            bridge.entity(entity),
                            worldKey(level),
                            coord(pos),
                            () -> McBlocks.format(newState));
            changeHook.fire(payload);
            return payload.cancelled() || moot(level, entity, pos, before, wasRemoved);
        } catch (Throwable t) {
            failed("change", t);
            return false;
        }
    }

    @Override
    public boolean useRefused(ServerLevel level, Entity entity, BlockPos pos) {
        try {
            if (!useHook.hasSubscribers() || PromotionGuard.active()) {
                return false;
            }
            BlockState before = level.getBlockState(pos);
            boolean wasRemoved = entity.isRemoved();
            EntityBlockUse payload =
                    new EntityBlockUse(bridge.entity(entity), worldKey(level), coord(pos));
            useHook.fire(payload);
            return payload.cancelled() || moot(level, entity, pos, before, wasRemoved);
        } catch (Throwable t) {
            failed("use", t);
            return false;
        }
    }

    @Override
    public BlockState formed(ServerLevel level, Entity entity, BlockPos pos, BlockState proposed) {
        try {
            if (!formHook.hasSubscribers() || PromotionGuard.active()) {
                return proposed;
            }
            BlockState before = level.getBlockState(pos);
            boolean wasRemoved = entity.isRemoved();
            EntityBlockForm payload =
                    new EntityBlockForm(
                            bridge.entity(entity),
                            worldKey(level),
                            coord(pos),
                            () -> McBlocks.format(proposed));
            formHook.fire(payload);
            if (payload.cancelled() || moot(level, entity, pos, before, wasRemoved)) {
                return null;
            }
            if (!payload.edited()) {
                return proposed;
            }
            Optional<BlockState> edited = McBlocks.parse(payload.newState());
            if (edited.isEmpty()) {
                failed("form", new IllegalArgumentException("Unknown state " + payload.newState()));
                return proposed;
            }
            return edited.get();
        } catch (Throwable t) {
            failed("form", t);
            return proposed;
        }
    }

    private static boolean moot(
            ServerLevel level, Entity entity, BlockPos pos, BlockState before, boolean wasRemoved) {
        return (!wasRemoved && entity.isRemoved()) || level.getBlockState(pos) != before;
    }

    private void failed(String what, Throwable t) {
        if (failures.add(what)) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris entity world hook '"
                            + what
                            + "' failed and was skipped (the game goes on): "
                            + t);
        }
    }

    private static String worldKey(ServerLevel level) {
        return level.dimension().location().toString();
    }

    private static BlockCoord coord(BlockPos pos) {
        return new BlockCoord(pos.getX(), pos.getY(), pos.getZ());
    }
}
