// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import dev.brms.eris.mc1211.platform.PortalMixinSupport;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.PortalForcer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Target: {@code PortalForcer}. Reason: the radii and {@code canCreatePortal} of {@code
 * PlayerPortalEvent} and {@code EntityPortalEvent}, and {@code PortalCreateEvent} of a nether pair
 * (ADR-064). The builder's writes come after its last read, so they are collected and written once
 * the plugins agreed; mods that wrap the call of {@code createPortal} still apply.
 */
@Mixin(value = PortalForcer.class, priority = ProtectionMixinPriority.VALUE)
abstract class PortalForcerMixin {

    @Shadow @Final protected ServerLevel level;

    /** Target: the radius local of the search. */
    @ModifyVariable(
            method = "findClosestPortalPosition",
            at = @At("STORE"),
            ordinal = 0,
            require = 1)
    private int eris$searchRadius(int radius) {
        PortalMixinSupport.Scope scope = PortalMixinSupport.scope(level);
        return scope == null || scope.searchRadius() == PortalMixinSupport.Scope.UNSET
                ? radius
                : scope.searchRadius();
    }

    @Inject(method = "createPortal", at = @At("HEAD"), cancellable = true, require = 1)
    private void eris$mayNotCreate(CallbackInfoReturnable<Optional<?>> cir) {
        PortalMixinSupport.Scope scope = PortalMixinSupport.scope(level);
        if (scope != null && !scope.canCreate()) {
            scope.refuse();
            cir.setReturnValue(Optional.empty());
        }
    }

    @WrapOperation(
            method = "createPortal",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/core/BlockPos;spiralAround(Lnet/minecraft/core/BlockPos;ILnet/minecraft/core/Direction;Lnet/minecraft/core/Direction;)Ljava/lang/Iterable;"),
            require = 1)
    private Iterable<BlockPos.MutableBlockPos> eris$creationRadius(
            BlockPos center,
            int radius,
            Direction first,
            Direction second,
            Operation<Iterable<BlockPos.MutableBlockPos>> original) {
        PortalMixinSupport.Scope scope = PortalMixinSupport.scope(level);
        boolean unset = scope == null || scope.creationRadius() == PortalMixinSupport.Scope.UNSET;
        return original.call(center, unset ? radius : scope.creationRadius(), first, second);
    }

    @WrapWithCondition(
            method = "createPortal",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;setBlockAndUpdate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"),
            require = 1)
    private boolean eris$holdPlatform(
            ServerLevel target,
            BlockPos pos,
            BlockState state,
            @Share("writes") LocalRef<List<PortalMixinSupport.Write>> writes) {
        return !eris$held(writes, pos, state, 3);
    }

    /** Both {@code setBlock} calls: the frame and the portal blocks. */
    @WrapWithCondition(
            method = "createPortal",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"),
            require = 2)
    private boolean eris$holdFrame(
            ServerLevel target,
            BlockPos pos,
            BlockState state,
            int flags,
            @Share("writes") LocalRef<List<PortalMixinSupport.Write>> writes) {
        return !eris$held(writes, pos, state, flags);
    }

    private boolean eris$held(
            LocalRef<List<PortalMixinSupport.Write>> writes,
            BlockPos pos,
            BlockState state,
            int flags) {
        if (writes.get() == null) {
            PortalMixinSupport.Portals hook = PortalMixinSupport.portals();
            if (hook == null || !hook.watchesCreation() || !level.getServer().isSameThread()) {
                return false;
            }
            writes.set(new ArrayList<>());
        }
        writes.get().add(new PortalMixinSupport.Write(pos.immutable(), state, flags));
        return true;
    }

    @ModifyReturnValue(method = "createPortal", at = @At("TAIL"), require = 1)
    private Optional<?> eris$ask(
            Optional<?> built, @Share("writes") LocalRef<List<PortalMixinSupport.Write>> writes) {
        List<PortalMixinSupport.Write> held = writes.get();
        if (held == null) {
            return built;
        }
        PortalMixinSupport.Portals hook = PortalMixinSupport.portals();
        PortalMixinSupport.Scope scope = PortalMixinSupport.scope(level);
        if (hook != null && !hook.pair(level, scope, held)) {
            if (scope != null) {
                scope.refuse();
            }
            return Optional.empty();
        }
        for (PortalMixinSupport.Write write : held) {
            level.setBlock(write.pos(), write.state(), write.flags());
        }
        return built;
    }
}
