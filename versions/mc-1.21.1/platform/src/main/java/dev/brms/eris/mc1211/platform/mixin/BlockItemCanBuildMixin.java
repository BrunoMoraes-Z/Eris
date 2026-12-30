// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.BlockActionMixinSupport;
import dev.brms.eris.mc1211.platform.FireMixinSupport;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071 B6: {@code BlockCanBuildEvent} for a plain block item. The priority is below the default,
 * so what a mod adds to the verdict (an override, a later change of the value) stays outside and a
 * plugin's "yes" does not undo it.
 */
@Mixin(value = BlockItem.class, priority = 500)
abstract class BlockItemCanBuildMixin {

    /** Target: the return of {@code canPlace}. Reason: the game's verdict, asked once per use. */
    @ModifyReturnValue(method = "canPlace", at = @At("RETURN"), require = 1)
    private boolean eris$canBuild(
            boolean buildable,
            @Local(argsOnly = true) BlockPlaceContext context,
            @Local(argsOnly = true) BlockState state) {
        BlockActionMixinSupport.CanBuild handler = BlockActionMixinSupport.canBuild();
        if (handler == null) {
            return buildable;
        }
        ServerLevel level = FireMixinSupport.serverLevel(context.getLevel());
        return level == null
                ? buildable
                : handler.buildable(
                        level,
                        context.getClickedPos(),
                        state,
                        context.getPlayer(),
                        context.getHand(),
                        buildable);
    }
}
