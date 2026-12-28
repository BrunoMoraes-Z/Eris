// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Cancellable;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import dev.brms.eris.mc1211.platform.AmmoRefund;
import dev.brms.eris.mc1211.platform.PluginSpawnRefusal;
import dev.brms.eris.mc1211.platform.ProjectileMixinSupport;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target: {@code ProjectileWeaponItem}, the shot of bows and crossbows and of the mod weapons that
 * use its {@code shoot} (one that overrides {@code shoot} is not covered). Reason: a refused
 * projectile ({@code ProjectileLaunchEvent}) must not cost the ammunition, which the game takes
 * before, nor the durability, which it takes after. Like Paper the shot ends there. The same site
 * asks {@code EntityShootBowEvent} (ADR-065) before the projectile is added.
 */
@Mixin(value = ProjectileWeaponItem.class, priority = ProtectionMixinPriority.VALUE)
abstract class ProjectileWeaponRefusalMixin {

    /** Target: the {@code isEmpty} test of the ammunition that opens {@code draw}. */
    @ModifyExpressionValue(
            method = "draw",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/item/ItemStack;isEmpty()Z",
                            ordinal = 0),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private static boolean eris$drawn(
            boolean empty,
            @Local(argsOnly = true, ordinal = 1) ItemStack ammo,
            @Local(argsOnly = true) LivingEntity shooter) {
        if (PluginSpawnRefusal.armed() && !empty) {
            AmmoRefund.drawn(ammo, shooter);
        }
        return empty;
    }

    /**
     * The intangible marker is read before the projectile is made: the arrow's constructor removes
     * it from the stack it receives, which a mod's arrow item may pass without a copy.
     */
    @WrapOperation(
            method = "shoot",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/ProjectileWeaponItem;createProjectile(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;Z)Lnet/minecraft/world/entity/projectile/Projectile;"),
            require = 1)
    private Projectile eris$made(
            ProjectileWeaponItem item,
            Level level,
            LivingEntity shooter,
            ItemStack weapon,
            ItemStack ammo,
            boolean crit,
            Operation<Projectile> original,
            @Share("free") LocalBooleanRef free) {
        if (PluginSpawnRefusal.armed()) {
            free.set(ammo.has(DataComponents.INTANGIBLE_PROJECTILE));
        }
        return original.call(item, level, shooter, weapon, ammo, crit);
    }

    /**
     * Target: the result of {@code useAmmo}, whose local is the number of items taken. Reason: a
     * refund gives back that number, not the size of the drawn stack.
     */
    @ModifyReturnValue(method = "useAmmo", at = @At("RETURN"), require = 1)
    private static ItemStack eris$took(
            ItemStack drawn, @Local int taken, @Local(argsOnly = true) LivingEntity shooter) {
        if (PluginSpawnRefusal.armed()) {
            AmmoRefund.took(drawn, taken, shooter);
        }
        return drawn;
    }

    @WrapOperation(
            method = "shoot",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$refused(
            ServerLevel level,
            Entity entity,
            Operation<Boolean> original,
            @Local(argsOnly = true, ordinal = 0) LivingEntity shooter,
            @Local(argsOnly = true) ItemStack weapon,
            @Local(argsOnly = true) List<ItemStack> shot,
            @Local(ordinal = 1) ItemStack ammo,
            @Local int index,
            @Local(argsOnly = true) InteractionHand hand,
            @Local(argsOnly = true, ordinal = 0) float force,
            @Share("launched") LocalBooleanRef launched,
            @Share("free") LocalBooleanRef free,
            @Cancellable CallbackInfo ci) {
        ProjectileMixinSupport.Bow hook = ProjectileMixinSupport.bow();
        if (hook != null && entity instanceof Projectile projectile) {
            ProjectileMixinSupport.Shot verdict =
                    hook.shoot(shooter, weapon, ammo, projectile, hand, force);
            if (verdict == ProjectileMixinSupport.Shot.REFUSED) {
                // A handler may have added the arrow itself: it flies, so it was paid for.
                if (projectile.isAddedToLevel()) {
                    AmmoRefund.forget();
                } else {
                    AmmoRefund.refused(
                            shooter, weapon, shot, index, ammo, launched.get(), free.get());
                }
                ci.cancel();
                return false;
            }
            if (verdict == ProjectileMixinSupport.Shot.REPLACED) {
                launched.set(true);
                if (index == shot.size() - 1) {
                    AmmoRefund.forget();
                }
                return true;
            }
        }
        boolean added = original.call(level, entity);
        if (!added && PluginSpawnRefusal.removedOnly(entity)) {
            // As Paper: a handler that removes the arrow, to replace it with something of its
            // own, spent the ammunition; the durability stays and the shot ends.
            AmmoRefund.forget();
            if (shooter instanceof Player player) {
                PluginSpawnRefusal.resync(player);
            }
            ci.cancel();
        } else if (!added && PluginSpawnRefusal.refused(entity)) {
            AmmoRefund.refused(shooter, weapon, shot, index, ammo, launched.get(), free.get());
            ci.cancel();
        } else {
            launched.set(true);
            if (PluginSpawnRefusal.armed() && index == shot.size() - 1) {
                AmmoRefund.forget();
            }
        }
        return added;
    }
}
