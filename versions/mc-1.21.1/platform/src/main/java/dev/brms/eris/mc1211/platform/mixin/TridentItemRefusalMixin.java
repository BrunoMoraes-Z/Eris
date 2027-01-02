// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Cancellable;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import dev.brms.eris.mc1211.platform.KeptTrident;
import dev.brms.eris.mc1211.platform.PluginSpawnRefusal;
import dev.brms.eris.mc1211.platform.ShotMixinSupport;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ThrownTrident;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target: {@code addFreshEntity} in {@code TridentItem#releaseUsing}. Reason: a refused throw keeps
 * the trident, as on Paper, and the point of durability the game takes before the throw (Paper
 * takes it only after a successful one). The durability is read around the {@code hurtAndBreak}
 * call. The game cannot break the trident there ({@code isTooDamagedToUse} refuses the last point);
 * a plugin's damage can, and {@code TridentItemWearMixin} then throws nothing.
 */
@Mixin(value = TridentItem.class, priority = ProtectionMixinPriority.VALUE)
abstract class TridentItemRefusalMixin {

    @WrapOperation(
            method = "releaseUsing",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/ItemStack;hurtAndBreak(ILnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/EquipmentSlot;)V"),
            require = 1)
    private void eris$damage(
            ItemStack stack,
            int amount,
            LivingEntity holder,
            EquipmentSlot slot,
            Operation<Void> original,
            @Share("damage") LocalIntRef before) {
        if (PluginSpawnRefusal.armed() || ShotMixinSupport.launch() != null) {
            // One more than the damage, so that 0 means "not read".
            before.set(stack.getDamageValue() + 1);
        }
        original.call(stack, amount, holder, slot);
    }

    @WrapOperation(
            method = "releaseUsing",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$refused(
            Level level,
            Entity entity,
            Operation<Boolean> original,
            @Local(argsOnly = true) LivingEntity thrower,
            @Local(argsOnly = true) ItemStack trident,
            @Share("damage") LocalIntRef before,
            @Share("keep") LocalBooleanRef keep,
            @Cancellable CallbackInfo ci) {
        ShotMixinSupport.Handler shots = ShotMixinSupport.launch();
        ShotMixinSupport.Launch verdict = ShotMixinSupport.Launch.GO;
        // What the throw's own wear left: only that is taken back, never a handler's value.
        int used = trident.getDamageValue();
        if (shots != null && thrower instanceof Player player) {
            // Asked with the durability the throw has not taken yet, as on Paper: a handler
            // that kicks saves the player with this stack.
            int unused = before.get() - 1;
            if (unused >= 0) {
                trident.setDamageValue(unused);
            }
            verdict = shots.launch(player, entity, trident, thrower.getUsedItemHand(), false);
            if (unused >= 0
                    && verdict == ShotMixinSupport.Launch.GO
                    && trident.getDamageValue() == unused) {
                trident.setDamageValue(used);
            }
        }
        boolean added;
        if (verdict == ShotMixinSupport.Launch.REFUSED) {
            PluginSpawnRefusal.mark(entity);
            added = false;
        } else {
            added = original.call(level, entity);
        }
        // Whether the trident is kept does not depend on a mod letting it join.
        if (verdict == ShotMixinSupport.Launch.KEEP
                && thrower instanceof Player player
                && !player.hasInfiniteMaterials()) {
            keep.set(true);
            // The throw costs neither the trident nor durability (given back before the
            // question), and gives no second one.
            if (entity instanceof ThrownTrident thrown) {
                KeptTrident.mark(thrown);
            }
        }
        // As Paper: the projectile carries the stack as the handler left it.
        if (shots != null
                && verdict != ShotMixinSupport.Launch.REFUSED
                && !trident.isEmpty()
                && entity instanceof ThrownTrident thrown) {
            ((ShotArrowAccess) thrown).eris$pickupStack(trident.copy());
        }
        if (!added && PluginSpawnRefusal.refused(entity)) {
            // A refusal of the launch hook found the durability given back already.
            if (before.get() > 0
                    && verdict == ShotMixinSupport.Launch.GO
                    && trident.getDamageValue() == used) {
                trident.setDamageValue(before.get() - 1);
            }
            if (thrower instanceof Player player) {
                PluginSpawnRefusal.resync(player);
            }
            ci.cancel();
        }
        return added;
    }

    /** Target: {@code removeItem}. Reason: a plugin may let the thrower keep the trident. */
    @WrapWithCondition(
            method = "releaseUsing",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/player/Inventory;removeItem(Lnet/minecraft/world/item/ItemStack;)V"),
            require = 1)
    private boolean eris$remove(
            Inventory inventory, ItemStack stack, @Share("keep") LocalBooleanRef keep) {
        if (!keep.get()) {
            return true;
        }
        PluginSpawnRefusal.resync(inventory.player);
        return false;
    }
}
