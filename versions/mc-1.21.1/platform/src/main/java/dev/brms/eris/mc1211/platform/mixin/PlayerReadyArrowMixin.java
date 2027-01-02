// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.ShotMixinSupport;
import java.util.function.Predicate;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Target: {@code Player#getProjectile}. Reason: {@code PlayerReadyArrowEvent} (ADR-071 track I3),
 * which Paper puts into both tests of this lookup, so that a refused stack is passed over. The
 * lookup only reads: mods call it to look, and nothing here changes or consumes a stack.
 */
@Mixin(value = Player.class, priority = ProtectionMixinPriority.VALUE)
abstract class PlayerReadyArrowMixin {

    /**
     * Target: the argument, at the head. Reason: the record of an earlier lookup must be gone
     * before the first read of the item. A variable modifier allocates nothing.
     */
    @ModifyVariable(method = "getProjectile", at = @At("HEAD"), argsOnly = true, require = 1)
    private ItemStack eris$starting(ItemStack weapon) {
        if (ShotMixinSupport.ready() != null) {
            ShotMixinSupport.starting();
        }
        return weapon;
    }

    /**
     * Target: every read of the weapon's item. Reason: after a handler emptied the stack (dropped
     * the weapon) the game would cast air to a weapon and throw.
     */
    @ModifyExpressionValue(
            method = "getProjectile",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/ItemStack;getItem()Lnet/minecraft/world/item/Item;"),
            require = 1)
    private Item eris$item(Item item, @Local(argsOnly = true) ItemStack weapon) {
        return ShotMixinSupport.ready() == null ? item : ShotMixinSupport.weaponItem(weapon, item);
    }

    /** Target: the test of the two hands. */
    @ModifyExpressionValue(
            method = "getProjectile",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/ProjectileWeaponItem;getSupportedHeldProjectiles(Lnet/minecraft/world/item/ItemStack;)Ljava/util/function/Predicate;"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private Predicate<ItemStack> eris$held(
            Predicate<ItemStack> supported, @Local(argsOnly = true) ItemStack weapon) {
        return ShotMixinSupport.ready() == null
                ? supported
                : ShotMixinSupport.filter((Player) (Object) this, weapon, supported, true);
    }

    /** Target: the test of the rest of the inventory. */
    @ModifyExpressionValue(
            method = "getProjectile",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/ProjectileWeaponItem;getAllSupportedProjectiles(Lnet/minecraft/world/item/ItemStack;)Ljava/util/function/Predicate;"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private Predicate<ItemStack> eris$carried(
            Predicate<ItemStack> supported, @Local(argsOnly = true) ItemStack weapon) {
        return ShotMixinSupport.ready() == null
                ? supported
                : ShotMixinSupport.filter((Player) (Object) this, weapon, supported, false);
    }

    /** Target: the arrow a creative player shoots out of nothing. */
    @ModifyExpressionValue(
            method = "getProjectile",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/ProjectileWeaponItem;getDefaultCreativeAmmo(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStack;"),
            require = 1)
    private ItemStack eris$fallback(ItemStack ammo) {
        ShotMixinSupport.fallback(ammo);
        return ammo;
    }

    /** After NeoForge's {@code LivingGetProjectileEvent}, which may answer another stack. */
    @ModifyReturnValue(method = "getProjectile", at = @At("RETURN"), require = 1)
    private ItemStack eris$answer(ItemStack ammo, @Local(argsOnly = true) ItemStack weapon) {
        return ShotMixinSupport.ready() == null
                ? ammo
                : ShotMixinSupport.answer((Player) (Object) this, weapon, ammo);
    }
}
