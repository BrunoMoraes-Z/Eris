// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.bridge.PortalEnter;
import dev.brms.eris.mc1211.platform.PortalMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.EndPortalBlock;
import net.minecraft.world.level.portal.DimensionTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code EndPortalBlock#getPortalDestination}. Reason: {@code PortalCreateEvent} of the End
 * platform and the End portal of {@code PlayerPortalEvent} and {@code EntityPortalEvent} (ADR-064).
 * A player leaving the End returns earlier and fires neither, as on Paper.
 */
@Mixin(value = EndPortalBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class EndPortalBlockMixin {

    /**
     * Target: the shape test of {@code entityInside}. Reason: {@code EntityPortalEnterEvent}
     * (ADR-071), asked where Paper asks: a refused player sees no credits either.
     */
    @ModifyExpressionValue(
            method = "entityInside",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/phys/shapes/Shapes;joinIsNotEmpty(Lnet/minecraft/world/phys/shapes/VoxelShape;Lnet/minecraft/world/phys/shapes/VoxelShape;Lnet/minecraft/world/phys/shapes/BooleanOp;)Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$enter(
            boolean inside,
            @Local(argsOnly = true) Level level,
            @Local(argsOnly = true) BlockPos pos,
            @Local(argsOnly = true) Entity entity) {
        PortalMixinSupport.Entering hook = PortalMixinSupport.entering();
        return inside && (hook == null || hook.enter(entity, level, pos, PortalEnter.Type.ENDER));
    }

    @WrapWithCondition(
            method = "getPortalDestination",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/levelgen/feature/EndPlatformFeature;createEndPlatform(Lnet/minecraft/world/level/ServerLevelAccessor;Lnet/minecraft/core/BlockPos;Z)V"),
            require = 1)
    private boolean eris$platform(
            ServerLevelAccessor level,
            BlockPos origin,
            boolean drops,
            @Local(argsOnly = true) Entity entity) {
        PortalMixinSupport.Portals hook = PortalMixinSupport.portals();
        return hook == null
                || !(level instanceof ServerLevel server)
                || !server.getServer().isSameThread()
                || hook.platform(server, origin, entity);
    }

    @ModifyReturnValue(method = "getPortalDestination", at = @At("TAIL"), require = 1)
    private DimensionTransition eris$travel(
            DimensionTransition transition, @Local(argsOnly = true) Entity entity) {
        PortalMixinSupport.Portals hook = PortalMixinSupport.portals();
        return hook == null
                        || transition == null
                        || !transition.newLevel().getServer().isSameThread()
                ? transition
                : hook.end(entity, transition);
    }
}
