// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.bridge.MoveThreshold;
import dev.brms.eris.mc1211.platform.MoveSupport;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import java.util.Set;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundMoveVehiclePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.RelativeMovement;
import net.neoforged.neoforge.common.util.FakePlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * ADR-030, the player movement gates on {@code ServerGamePacketListenerImpl}.
 *
 * <ul>
 *   <li>{@code handleMovePlayer}, after the second {@code absMoveTo(DDDFF)} (the accepted position;
 *       ordinal 0 is the passenger branch). Reason: NeoForge has no player-move event and Bukkit's
 *       {@code PlayerMoveEvent} must be able to cancel or rewrite it. {@code MixinExtras} cannot
 *       return from the enclosing method, which a cancel needs to skip the fall-damage tail exactly
 *       as Paper does, so this is an {@code @Inject}.
 *   <li>{@code handleMoveVehicle}, before the chunk tracking call: the same event for a driven
 *       vehicle (ADR-030 slice 2).
 *   <li>{@code teleport(DDDFFSet)}: a {@code @WrapMethod} so a plugin's decision comes after every
 *       mod event (G1), and a {@code TAIL} inject that resets the last-reported position.
 *   <li>The vanilla correction teleports ("moved wrongly", "moved too quickly", sleeping,
 *       accept-teleport resend): a {@code @WrapOperation} that marks them exempt (D3). Narrower
 *       than wrapping the whole handler: a mod teleport raised inside {@code player.move} is still
 *       gated.
 * </ul>
 */
@Mixin(value = ServerGamePacketListenerImpl.class, priority = MoveMixinPriority.VALUE)
abstract class ServerGamePacketListenerImplMoveMixin {

    @Shadow public ServerPlayer player;

    @Shadow
    public abstract void teleport(double x, double y, double z, float yaw, float pitch);

    // The last position reported to the move hook (Paper's lastPosX/Y/Z, lastYaw/Pitch). Touched
    // only while PlatformHooks.MOVE is active.
    @Unique private double eris$lastX;
    @Unique private double eris$lastY;
    @Unique private double eris$lastZ;
    @Unique private float eris$lastYaw;
    @Unique private float eris$lastPitch;
    @Unique private boolean eris$seeded;
    @Unique private int eris$generation;
    @Unique private ServerLevel eris$level;

    @Inject(
            method = "handleMovePlayer",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/server/level/ServerPlayer;absMoveTo(DDDFF)V",
                            ordinal = 1,
                            shift = At.Shift.AFTER),
            cancellable = true,
            require = 1)
    private void eris$move(ServerboundMovePlayerPacket packet, CallbackInfo ci) {
        // A tiny shell: it inlines, so with no plugin the CallbackInfo Mixin builds for a
        // cancellable inject never escapes and is scalar-replaced (NoPluginAllocationGameTests).
        // The slow path (349 bytes, never inlined) must not receive the CallbackInfo: passing it
        // would make it escape on every call, a subscriber present and the packet below the
        // threshold included (24 B per packet; found by the stability track). It answers whether
        // to cancel, and only the rarely taken branch touches the CallbackInfo.
        if (!PlatformHooks.MOVE.active()) {
            return;
        }
        if (eris$moveSlow(packet)) {
            ci.cancel();
        }
    }

    /** Returns true when the move must be cancelled. */
    @Unique
    private boolean eris$moveSlow(ServerboundMovePlayerPacket packet) {
        ServerPlayer p = this.player;
        if (!p.server.isSameThread()
                || p instanceof FakePlayer
                || ((LivingEntityAccess) p).eris$isImmobile()) {
            return false;
        }
        return eris$decide(
                p,
                packet.getX(p.getX()),
                packet.getY(p.getY()),
                packet.getZ(p.getZ()),
                packet.getYRot(p.getYRot()),
                packet.getXRot(p.getXRot()));
    }

    /**
     * Target: the chunk tracking call of {@code handleMoveVehicle}, after the vehicle's position
     * was accepted. Reason: Paper fires {@code PlayerMoveEvent} for a driven vehicle there, with
     * the packet's position, and protection plugins rely on it for riders of animals and boats.
     */
    @Inject(
            method = "handleMoveVehicle",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerChunkCache;move(Lnet/minecraft/server/level/ServerPlayer;)V"),
            cancellable = true,
            require = 1)
    private void eris$drive(ServerboundMoveVehiclePacket packet, CallbackInfo ci) {
        // A shell, as eris$move.
        if (!PlatformHooks.MOVE.active()) {
            return;
        }
        if (eris$driveSlow(packet)) {
            ci.cancel();
        }
    }

    /** Returns true when the rest of the packet's handling must be skipped. */
    @Unique
    private boolean eris$driveSlow(ServerboundMoveVehiclePacket packet) {
        ServerPlayer p = this.player;
        if (!p.server.isSameThread()
                || p instanceof FakePlayer
                || ((LivingEntityAccess) p).eris$isImmobile()) {
            return false;
        }
        return eris$decide(
                p, packet.getX(), packet.getY(), packet.getZ(), packet.getYRot(), packet.getXRot());
    }

    /** Paper's threshold, last position and verdict, shared by both packets. */
    @Unique
    private boolean eris$decide(
            ServerPlayer p, double x, double y, double z, float yaw, float pitch) {
        ServerLevel level = p.serverLevel();
        int generation = MoveSupport.generation();
        if (!eris$seeded || eris$generation != generation || eris$level != level) {
            // A position kept while the hook was off, or in another level, is never reported.
            eris$seed(x, y, z, yaw, pitch);
            return false;
        }
        if (!MoveThreshold.exceeds(
                eris$lastX,
                eris$lastY,
                eris$lastZ,
                eris$lastYaw,
                eris$lastPitch,
                x,
                y,
                z,
                yaw,
                pitch)) {
            return false;
        }
        MoveSupport.Handler handler = MoveSupport.handler();
        if (handler == null) {
            return false;
        }
        double fromX = eris$lastX;
        double fromY = eris$lastY;
        double fromZ = eris$lastZ;
        float fromYaw = eris$lastYaw;
        float fromPitch = eris$lastPitch;
        // As Paper: the last position moves before the event is called.
        eris$seed(x, y, z, yaw, pitch);
        MoveSupport.Verdict verdict =
                handler.move(p, fromX, fromY, fromZ, fromYaw, fromPitch, x, y, z, yaw, pitch);
        switch (verdict.kind()) {
            case VETO -> {
                // Paper's internalTeleport(from): no teleport event, a position packet instead.
                boolean begun = MoveSupport.beginExempt(p);
                try {
                    this.teleport(fromX, fromY, fromZ, fromYaw, fromPitch);
                } finally {
                    MoveSupport.endExempt(begun);
                }
                return true;
            }
            case HANDLED -> {
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    @Unique
    private void eris$seed(double x, double y, double z, float yaw, float pitch) {
        eris$lastX = x;
        eris$lastY = y;
        eris$lastZ = z;
        eris$lastYaw = yaw;
        eris$lastPitch = pitch;
        eris$seeded = true;
        eris$generation = MoveSupport.generation();
        eris$level = this.player.serverLevel();
    }

    // The analogue of Paper's internalTeleport reset: after a teleport the last position is the
    // destination.
    @Inject(method = "teleport(DDDFFLjava/util/Set;)V", at = @At("TAIL"), require = 1)
    private void eris$resetLast(
            double x,
            double y,
            double z,
            float yaw,
            float pitch,
            Set<RelativeMovement> relative,
            CallbackInfo ci) {
        if (PlatformHooks.MOVE.active() && this.player.server.isSameThread()) {
            eris$seed(x, y, z, yaw, pitch);
        }
    }

    // G1: every same-level move of a player ends here. The plugin decides last, after every mod
    // event and mod Mixin that ran before the call.
    @WrapMethod(method = "teleport(DDDFFLjava/util/Set;)V", require = 1)
    private void eris$gateTeleport(
            double x,
            double y,
            double z,
            float yaw,
            float pitch,
            Set<RelativeMovement> relative,
            Operation<Void> original) {
        if (!PlatformHooks.TELEPORT.active() || MoveSupport.skip(this.player)) {
            original.call(x, y, z, yaw, pitch, relative);
            return;
        }
        MoveSupport.Handler handler = MoveSupport.handler();
        if (handler == null) {
            original.call(x, y, z, yaw, pitch, relative);
            return;
        }
        ServerPlayer p = this.player;
        MoveSupport.Verdict verdict = handler.teleport(p, x, y, z, yaw, pitch);
        switch (verdict.kind()) {
            case VETO -> {
                handler.vetoed(p, "teleport");
                // The player stays where the server has them; a client that predicted is told.
                original.call(p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot(), Set.of());
            }
            case CHANGED -> {
                if (verdict.level() == p.serverLevel()) {
                    original.call(
                            verdict.x(),
                            verdict.y(),
                            verdict.z(),
                            verdict.yaw(),
                            verdict.pitch(),
                            Set.of());
                } else {
                    MoveSupport.relocate(p, verdict);
                }
            }
            case HANDLED -> {}
            default -> original.call(x, y, z, yaw, pitch, relative);
        }
    }

    // D3: the game's own corrections are never vetoed, so a plugin cannot fight an anti-cheat
    // rubber band. Three sites in handleMovePlayer.
    @WrapOperation(
            method = "handleMovePlayer",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;teleport(DDDFF)V"),
            require = 3)
    private void eris$correction(
            ServerGamePacketListenerImpl self,
            double x,
            double y,
            double z,
            float yaw,
            float pitch,
            Operation<Void> original) {
        // The Operation stays in this shell: a slow path that is not inlined would make it escape.
        if (!PlatformHooks.TELEPORT.active()) {
            original.call(self, x, y, z, yaw, pitch);
            return;
        }
        boolean begun = MoveSupport.beginExempt(self.getPlayer());
        try {
            original.call(self, x, y, z, yaw, pitch);
        } finally {
            MoveSupport.endExempt(begun);
        }
    }

    // The accept-teleport resend inside updateAwaitingTeleport (also reached from
    // handleMoveVehicle).
    @WrapOperation(
            method = "updateAwaitingTeleport",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;teleport(DDDFF)V"),
            require = 1)
    private void eris$resend(
            ServerGamePacketListenerImpl self,
            double x,
            double y,
            double z,
            float yaw,
            float pitch,
            Operation<Void> original) {
        // The Operation stays in this shell: a slow path that is not inlined would make it escape.
        if (!PlatformHooks.TELEPORT.active()) {
            original.call(self, x, y, z, yaw, pitch);
            return;
        }
        boolean begun = MoveSupport.beginExempt(self.getPlayer());
        try {
            original.call(self, x, y, z, yaw, pitch);
        } finally {
            MoveSupport.endExempt(begun);
        }
    }
}
