// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.bridge.PortalEnter;
import dev.brms.eris.mc1211.platform.PortalMixinSupport;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.portal.DimensionTransition;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code NetherPortalBlock}. Reason: {@code PlayerPortalEvent} and {@code
 * EntityPortalEvent} (ADR-064), asked before the search on the other side, whose centre, world and
 * radii a plugin may change.
 */
@Mixin(value = NetherPortalBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class NetherPortalBlockMixin {

    @WrapOperation(
            method = "getPortalDestination",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/NetherPortalBlock;getExitPortal(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;ZLnet/minecraft/world/level/border/WorldBorder;)Lnet/minecraft/world/level/portal/DimensionTransition;"),
            require = 1)
    private DimensionTransition eris$search(
            NetherPortalBlock block,
            ServerLevel level,
            Entity entity,
            BlockPos entry,
            BlockPos exit,
            boolean toNether,
            WorldBorder border,
            Operation<DimensionTransition> original) {
        PortalMixinSupport.Portals hook = PortalMixinSupport.portals();
        if (hook == null || !level.getServer().isSameThread()) {
            return original.call(block, level, entity, entry, exit, toNether, border);
        }
        PortalMixinSupport.Search search = hook.nether(entity, level, exit, toNether, border);
        if (search.scope() == null) {
            return null;
        }
        PortalMixinSupport.Scope previous = PortalMixinSupport.enter(search.scope());
        try {
            return original.call(
                    block,
                    search.level(),
                    entity,
                    entry,
                    search.exit(),
                    search.toNether(),
                    search.border());
        } finally {
            PortalMixinSupport.restore(previous);
        }
    }

    /**
     * Target: {@code entityInside}. Reason: {@code EntityPortalEnterEvent} (ADR-071); a refused
     * entity is not taken in.
     */
    @ModifyExpressionValue(
            method = "entityInside",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/Entity;canUsePortal(Z)Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$enter(
            boolean usable,
            @Local(argsOnly = true) Level level,
            @Local(argsOnly = true) BlockPos pos,
            @Local(argsOnly = true) Entity entity) {
        PortalMixinSupport.Entering hook = PortalMixinSupport.entering();
        return usable && (hook == null || hook.enter(entity, level, pos, PortalEnter.Type.NETHER));
    }

    /**
     * Target: the world on the other side, before anything is computed from it. Reason: {@code
     * EntityPortalReadyEvent} (ADR-071), which may refuse the travel or name another world.
     */
    @ModifyExpressionValue(
            method = "getPortalDestination",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/MinecraftServer;getLevel(Lnet/minecraft/resources/ResourceKey;)Lnet/minecraft/server/level/ServerLevel;"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private ServerLevel eris$ready(ServerLevel target, @Local(argsOnly = true) Entity entity) {
        PortalMixinSupport.Ready hook = PortalMixinSupport.ready();
        return hook == null ? target : hook.ready(entity, target);
    }

    /**
     * Target: what {@code createPortal} answered. Reason: a mod that wraps this call (FTB Chunks)
     * may answer a portal of its own, which {@code canCreatePortal = false} must refuse too.
     */
    @ModifyExpressionValue(
            method = "getExitPortal",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/portal/PortalForcer;createPortal(Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction$Axis;)Ljava/util/Optional;"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private Optional<?> eris$allowed(Optional<?> made, @Local(argsOnly = true) ServerLevel level) {
        PortalMixinSupport.Scope scope = PortalMixinSupport.scope(level);
        if (scope == null || scope.canCreate()) {
            return made;
        }
        scope.refuse();
        return Optional.empty();
    }

    /** Target: the error for an empty result. Reason: a plugin's refusal is no error. */
    @WrapWithCondition(
            method = "getExitPortal",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lorg/slf4j/Logger;error(Ljava/lang/String;)V",
                            remap = false),
            require = 1)
    private boolean eris$error(
            Logger logger, String message, @Local(argsOnly = true) ServerLevel level) {
        PortalMixinSupport.Scope scope = PortalMixinSupport.scope(level);
        return scope == null || !scope.refused();
    }
}
