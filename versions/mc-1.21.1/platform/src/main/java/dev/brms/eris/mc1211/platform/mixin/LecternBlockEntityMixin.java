// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.brms.eris.mc1211.platform.LecternAt;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.block.entity.LecternBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-062: tells a lectern's menu which lectern it is of. */
@Mixin(value = LecternBlockEntity.class, priority = ProtectionMixinPriority.VALUE)
abstract class LecternBlockEntityMixin {

    /**
     * Target: the menu {@code createMenu} returns. Reason: the menu does not know its position. One
     * field write when a lectern is opened, whether or not a plugin listens yet.
     */
    @ModifyReturnValue(method = "createMenu", at = @At("RETURN"), require = 1)
    private AbstractContainerMenu eris$rememberLectern(AbstractContainerMenu menu) {
        if (menu instanceof LecternAt at) {
            at.eris$lectern((LecternBlockEntity) (Object) this);
        }
        return menu;
    }
}
