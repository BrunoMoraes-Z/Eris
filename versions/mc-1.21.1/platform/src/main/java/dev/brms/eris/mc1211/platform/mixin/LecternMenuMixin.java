// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.LecternAt;
import dev.brms.eris.mc1211.platform.LecternMixinSupport;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.LecternMenu;
import net.minecraft.world.level.block.entity.LecternBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-062: taking the book from a lectern's screen ({@code PlayerTakeLecternBookEvent}). */
@Mixin(value = LecternMenu.class, priority = ProtectionMixinPriority.VALUE)
abstract class LecternMenuMixin implements LecternAt {

    @Unique private LecternBlockEntity eris$lectern;

    @Override
    public void eris$lectern(LecternBlockEntity lectern) {
        eris$lectern = lectern;
    }

    @Override
    public LecternBlockEntity eris$lectern() {
        return eris$lectern;
    }

    /**
     * Target: the {@code mayBuild} test of button 3 in {@code clickMenuButton}. Reason: answering
     * false is the game's own way to leave the book, after the build permission test.
     */
    @ModifyExpressionValue(
            method = "clickMenuButton(Lnet/minecraft/world/entity/player/Player;I)Z",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/player/Player;mayBuild()Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$takeBook(boolean mayBuild, @Local(argsOnly = true) Player player) {
        LecternMixinSupport.Take handler = LecternMixinSupport.take();
        if (handler == null || !mayBuild || eris$lectern == null) {
            return mayBuild;
        }
        return LecternMixinSupport.mayTake(handler, player, eris$lectern);
    }
}
