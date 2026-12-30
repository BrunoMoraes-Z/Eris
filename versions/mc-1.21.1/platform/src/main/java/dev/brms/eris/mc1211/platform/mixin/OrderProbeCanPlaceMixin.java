// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.brms.eris.mc1211.platform.OrderProbe;
import net.minecraft.world.item.BlockItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Test only: a mod at the default priority that refuses a placement around the game's check of
 * {@code BlockItem#canPlace} (ADR-071 B6). Applied only with {@code eris.test.mixinProbe}.
 */
@Mixin(BlockItem.class)
abstract class OrderProbeCanPlaceMixin {

    @ModifyReturnValue(method = "canPlace", at = @At("RETURN"), require = 1)
    private boolean probe$canPlace(boolean buildable) {
        return !OrderProbe.PLACE_REFUSED && buildable;
    }
}
