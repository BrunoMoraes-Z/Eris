// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.LecternTake;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.LecternMixinSupport;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.LecternBlockEntity;

/** The lectern hook of ADR-062; its switch is on only while a plugin listens. */
final class ErisLecternHooks implements LecternMixinSupport.Take {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<LecternTake> hook;
    private final ActivatingHookPoint<LecternTake> active;
    private final AtomicBoolean failed = new AtomicBoolean();
    // Guarded by this.
    private boolean closed;

    ErisLecternHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.hook = new SimpleHookPoint<>("player.lecternTake", logger);
        this.active = new ActivatingHookPoint<>(hook, this::sync);
    }

    HookPoint<LecternTake> lecternTake() {
        return active;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        LecternMixinSupport.set(hook.hasSubscribers() ? this : null);
    }

    synchronized void close() {
        closed = true;
        LecternMixinSupport.clear(this);
    }

    @Override
    public boolean takeRefused(ServerPlayer player, LecternBlockEntity lectern) {
        try {
            if (!hook.hasSubscribers()) {
                return false;
            }
            BlockPos at = lectern.getBlockPos();
            LecternTake payload =
                    new LecternTake(
                            (PlayerBridge) bridge.entity(player),
                            new BlockRef(
                                    lectern.getLevel().dimension().location().toString(),
                                    new BlockCoord(at.getX(), at.getY(), at.getZ())),
                            bridge.itemCodec().snapshot(lectern.getBook().copy()));
            hook.fire(payload);
            return payload.cancelled();
        } catch (Throwable t) {
            if (failed.compareAndSet(false, true)) {
                logger.log(
                        System.Logger.Level.WARNING,
                        "Eris lectern hook failed and was skipped (the game goes on): " + t);
            }
            return false;
        }
    }
}
