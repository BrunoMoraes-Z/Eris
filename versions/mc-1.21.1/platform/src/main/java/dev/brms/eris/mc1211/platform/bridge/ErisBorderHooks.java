// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BorderCenter;
import dev.brms.eris.bridge.BorderFinish;
import dev.brms.eris.bridge.BorderHooks;
import dev.brms.eris.bridge.BorderSize;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.BorderMixinSupport;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.border.WorldBorder;

/** World border hooks (ADR-070 track W), fired by the border Mixin on the server thread. */
final class ErisBorderHooks implements BorderHooks, BorderMixinSupport.Handler {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<BorderCenter> center;
    private final SimpleHookPoint<BorderSize> size;
    private final SimpleHookPoint<BorderFinish> finish;
    private final ActivatingHookPoint<BorderCenter> centerActive;
    private final ActivatingHookPoint<BorderSize> sizeActive;
    private final ActivatingHookPoint<BorderFinish> finishActive;
    // Guarded by this.
    private boolean closed;
    private boolean failed;

    ErisBorderHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.center = new SimpleHookPoint<>("world.border.center", logger);
        this.size = new SimpleHookPoint<>("world.border.size", logger);
        this.finish = new SimpleHookPoint<>("world.border.finish", logger);
        this.centerActive = new ActivatingHookPoint<>(center, this::sync);
        this.sizeActive = new ActivatingHookPoint<>(size, this::sync);
        this.finishActive = new ActivatingHookPoint<>(finish, this::sync);
    }

    @Override
    public HookPoint<BorderCenter> center() {
        return centerActive;
    }

    @Override
    public HookPoint<BorderSize> size() {
        return sizeActive;
    }

    @Override
    public HookPoint<BorderFinish> finish() {
        return finishActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        boolean wanted =
                center.hasSubscribers() || size.hasSubscribers() || finish.hasSubscribers();
        BorderMixinSupport.set(wanted ? this : null);
    }

    synchronized void close() {
        closed = true;
        BorderMixinSupport.clear(this);
    }

    /** The world of a border; null for one that is no loaded world's, or off the server thread. */
    private McWorld worldOf(WorldBorder border) {
        if (!bridge.server().isSameThread()) {
            return null;
        }
        for (ServerLevel level : bridge.server().getAllLevels()) {
            if (level.getWorldBorder() == border) {
                return bridge.worldOf(level);
            }
        }
        return null;
    }

    @Override
    public BorderCenter center(WorldBorder border, double x, double z) {
        try {
            McWorld world = center.hasSubscribers() ? worldOf(border) : null;
            if (world == null) {
                return null;
            }
            BorderCenter change =
                    new BorderCenter(world, border.getCenterX(), border.getCenterZ(), x, z);
            PromotionGuard.fire(center, change);
            return change;
        } catch (Throwable t) {
            failed(t);
            return null;
        }
    }

    @Override
    public BorderSize size(
            WorldBorder border, boolean moving, double from, double to, long millis) {
        try {
            McWorld world = size.hasSubscribers() ? worldOf(border) : null;
            if (world == null) {
                return null;
            }
            BorderSize change = new BorderSize(world, moving, from, to, millis);
            PromotionGuard.fire(size, change);
            return change;
        } catch (Throwable t) {
            failed(t);
            return null;
        }
    }

    @Override
    public void finished(WorldBorder border, double from, double to, double millis) {
        try {
            McWorld world = finish.hasSubscribers() ? worldOf(border) : null;
            if (world != null) {
                finish.fire(new BorderFinish(world, from, to, millis));
            }
        } catch (Throwable t) {
            failed(t);
        }
    }

    private void failed(Throwable t) {
        if (!failed) {
            failed = true;
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris world border hook failed and was skipped (the game goes on): " + t);
        }
    }
}
