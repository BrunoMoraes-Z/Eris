// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.SignOpen;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.SignMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.SignBlockEntity;

/** The sign editor hook (ADR-071 track B1), fired by the sign Mixins. Server thread. */
final class ErisSignHooks implements SignMixinSupport.Open {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<SignOpen> open;
    private final ActivatingHookPoint<SignOpen> openActive;
    private boolean failed;
    // Guarded by this.
    private boolean closed;

    ErisSignHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.open = new SimpleHookPoint<>("block.signOpen", logger);
        this.openActive = new ActivatingHookPoint<>(open, this::sync);
    }

    HookPoint<SignOpen> open() {
        return openActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        if (open.hasSubscribers()) {
            SignMixinSupport.setOpen(this);
        } else {
            SignMixinSupport.clearOpen(this);
        }
    }

    synchronized void close() {
        closed = true;
        SignMixinSupport.clearOpen(this);
    }

    @Override
    public boolean opens(
            ServerPlayer player, SignBlockEntity sign, boolean front, SignOpen.Cause why) {
        try {
            if (!open.hasSubscribers()) {
                return true;
            }
            BlockPos at = sign.getBlockPos();
            SignOpen event =
                    new SignOpen(
                            bridge.wrap(player),
                            new BlockRef(
                                    sign.getLevel().dimension().location().toString(),
                                    new BlockCoord(at.getX(), at.getY(), at.getZ())),
                            front,
                            why);
            open.fire(event);
            return !event.cancelled();
        } catch (Throwable t) {
            if (!failed) {
                failed = true;
                logger.log(
                        System.Logger.Level.WARNING,
                        "Eris sign editor hook failed; the editor opens: " + t);
            }
            return true;
        }
    }
}
