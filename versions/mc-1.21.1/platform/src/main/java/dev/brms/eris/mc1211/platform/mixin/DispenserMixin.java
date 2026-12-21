// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.DispenserMixinSupport;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DispenseItemBehavior;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.DropperBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code DispenseItemBehavior#dispense} call inside {@code DispenserBlock#dispenseFrom}
 * and {@code DropperBlock#dispenseFrom} (the dropper overrides the method and calls its own
 * behaviour). Reason: NeoForge has no dispenser event, and Bukkit's {@code BlockDispenseEvent} must
 * be able to cancel a dispense and replace its item or velocity before the behaviour runs, for
 * vanilla and mod behaviours alike (ADR-027 section 6). The wrap calls the original with its
 * original arguments unless a plugin listens, so another mod's wrap of the same call chains. With
 * no plugin runtime the handler is null and the wrap is one volatile read.
 */
@Mixin(
        value = {DispenserBlock.class, DropperBlock.class},
        priority = 1000)
abstract class DispenserMixin {

    @WrapOperation(
            method = "dispenseFrom",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/core/dispenser/DispenseItemBehavior;dispense(Lnet/minecraft/core/dispenser/BlockSource;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStack;"),
            require = 1)
    private ItemStack eris$dispense(
            DispenseItemBehavior behavior,
            BlockSource source,
            ItemStack stack,
            Operation<ItemStack> original) {
        DispenserMixinSupport.Handler handler = DispenserMixinSupport.handler();
        if (handler == null) {
            return original.call(behavior, source, stack);
        }
        // The Operation stays in this shell: dispense is not inlined, so passing the Operation
        // into it would make it escape on every dispense while a plugin listens. It answers with
        // the final stack, null (run the original), or runScoped() (run it inside the scope).
        ItemStack result = DispenserMixinSupport.dispense(handler, behavior, source, stack);
        if (result == null) {
            return original.call(behavior, source, stack);
        }
        if (result != DispenserMixinSupport.runScoped()) {
            return result;
        }
        try {
            return original.call(behavior, source, stack);
        } finally {
            DispenserMixinSupport.exitScope();
        }
    }
}
