// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import dev.brms.eris.mc1211.platform.MenuMixinSupport;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Targets: the level event and the {@code broadcastChanges} of the {@code slotsChanged} lambda, the
 * {@code getEnchantmentList} of the {@code clickMenuButton} lambda, and {@code clickMenuButton}.
 * Reason: {@code PrepareItemEnchantEvent} once the offers are computed (after the level events of
 * mods), {@code EnchantItemEvent} before anything is taken, and the offers computed in the middle
 * of a take are only asked about when it is done (ADR-070). With no handler each returns at once.
 */
@Mixin(value = EnchantmentMenu.class, priority = 1100)
abstract class EnchantmentMenuMixin implements MenuMixinSupport.Bookshelves {

    @Unique private int eris$bookshelves;

    @Override
    public int eris$bookshelves() {
        return eris$bookshelves;
    }

    /**
     * The power of the shelves is only an argument of the level event here, and is kept from it.
     */
    @WrapOperation(
            method = "lambda$slotsChanged$0",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/event/EventHooks;"
                                            + "onEnchantmentLevelSet("
                                            + "Lnet/minecraft/world/level/Level;"
                                            + "Lnet/minecraft/core/BlockPos;II"
                                            + "Lnet/minecraft/world/item/ItemStack;I)I"),
            require = 1)
    private int eris$power(
            Level level,
            BlockPos table,
            int row,
            int power,
            ItemStack item,
            int cost,
            Operation<Integer> original) {
        if (MenuMixinSupport.offers() != null) {
            eris$bookshelves = power;
        }
        return original.call(level, table, row, power, item, cost);
    }

    @Inject(
            method = "lambda$slotsChanged$0",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/inventory/EnchantmentMenu;"
                                            + "broadcastChanges()V"),
            require = 1)
    private void eris$offered(CallbackInfo ci) {
        if (MenuMixinSupport.offers() != null) {
            MenuMixinSupport.offered((EnchantmentMenu) (Object) this);
        }
    }

    @WrapMethod(method = "clickMenuButton")
    private boolean eris$scope(Player player, int button, Operation<Boolean> original) {
        if (MenuMixinSupport.offers() == null || !(player instanceof ServerPlayer)) {
            return original.call(player, button);
        }
        EnchantmentMenu self = (EnchantmentMenu) (Object) this;
        MenuMixinSupport.Scope outer = MenuMixinSupport.enter(self);
        try {
            // Offers a mod changed are still owed: a refusal holds before the press takes.
            AbstractContainerMenu open = player.containerMenu;
            if (MenuMixinSupport.flush(self)
                    && (player.containerMenu != open || !player.isAlive())) {
                player.containerMenu.sendAllDataToRemote();
                return false;
            }
            boolean pressed = original.call(player, button);
            MenuMixinSupport.flush(self);
            return pressed;
        } finally {
            MenuMixinSupport.leave(outer);
        }
    }

    @ModifyExpressionValue(
            method = "lambda$clickMenuButton$1",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/inventory/EnchantmentMenu;"
                                            + "getEnchantmentList("
                                            + "Lnet/minecraft/core/RegistryAccess;"
                                            + "Lnet/minecraft/world/item/ItemStack;II)"
                                            + "Ljava/util/List;"),
            require = 1)
    private List<EnchantmentInstance> eris$enchant(
            List<EnchantmentInstance> list,
            @Local(argsOnly = true) Player player,
            @Local(argsOnly = true, ordinal = 0) int button,
            @Local(argsOnly = true, ordinal = 0) LocalRef<ItemStack> item,
            @Local(argsOnly = true, ordinal = 1) LocalRef<ItemStack> lapis) {
        MenuMixinSupport.EnchantHandler handler = MenuMixinSupport.enchant();
        if (handler == null) {
            return list;
        }
        ItemStack[] stacks = {item.get(), lapis.get()};
        List<EnchantmentInstance> decided =
                handler.enchant((EnchantmentMenu) (Object) this, player, button, stacks, list);
        item.set(stacks[0]);
        lapis.set(stacks[1]);
        return decided;
    }
}
