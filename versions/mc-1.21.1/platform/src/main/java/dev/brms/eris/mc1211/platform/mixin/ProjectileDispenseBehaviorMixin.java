// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.DispenseScope;
import dev.brms.eris.mc1211.platform.DispenserMixinSupport;
import net.minecraft.core.Direction;
import net.minecraft.core.Position;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.ProjectileDispenseBehavior;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code ProjectileDispenseBehavior#execute}, the one site that spawns a dispensed
 * projectile; this is the only Mixin that touches it (ADR-027 sections 5 and 6). Three wraps, each
 * calling the original with its original arguments unless a plugin runtime is open:
 *
 * <ul>
 *   <li>{@code Level#addFreshEntity}: records the dispenser of the projectile before it joins the
 *       world, so {@code ProjectileSource#getShooter} can answer a block source (Paper sets the
 *       field at the same point);
 *   <li>{@code ProjectileItem#asProjectile}: builds the projectile from the item a plugin put in
 *       {@code BlockDispenseEvent} when it edited the stack without changing its type;
 *   <li>{@code ProjectileItem#shoot}: aims with the velocity a plugin put in the event; power and
 *       uncertainty stay those of the configuration.
 * </ul>
 *
 * Reason: NeoForge has no dispenser event and a vanilla projectile has no block owner. A mod
 * behaviour that extends this class and calls {@code super.execute} is covered; one that overrides
 * {@code execute} without it is not, as on Paper. The edits live in {@link DispenseScope}, which
 * only the dispenser Mixin sets, so a projectile dispensed with no listener is untouched.
 */
@Mixin(value = ProjectileDispenseBehavior.class, priority = 1000)
abstract class ProjectileDispenseBehaviorMixin {

    @WrapOperation(
            method = "execute",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$source(
            Level level,
            Entity projectile,
            Operation<Boolean> original,
            @Local(argsOnly = true) BlockSource source) {
        DispenserMixinSupport.Handler handler = DispenserMixinSupport.handler();
        if (handler != null) {
            handler.projectileSource(source, projectile);
        }
        return original.call(level, projectile);
    }

    @WrapOperation(
            method = "execute",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/ProjectileItem;asProjectile(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/Position;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/core/Direction;)Lnet/minecraft/world/entity/projectile/Projectile;"),
            require = 1)
    private Projectile eris$item(
            ProjectileItem item,
            Level level,
            Position position,
            ItemStack stack,
            Direction direction,
            Operation<Projectile> original) {
        if (DispenserMixinSupport.handler() != null && DispenseScope.item() != null) {
            return original.call(item, level, position, DispenseScope.item(), direction);
        }
        return original.call(item, level, position, stack, direction);
    }

    @WrapOperation(
            method = "execute",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/ProjectileItem;shoot(Lnet/minecraft/world/entity/projectile/Projectile;DDDFF)V"),
            require = 1)
    private void eris$velocity(
            ProjectileItem item,
            Projectile projectile,
            double x,
            double y,
            double z,
            float power,
            float uncertainty,
            Operation<Void> original) {
        if (DispenserMixinSupport.handler() != null && DispenseScope.velocity() != null) {
            Vec3 velocity = DispenseScope.velocity();
            original.call(item, projectile, velocity.x, velocity.y, velocity.z, power, uncertainty);
            return;
        }
        original.call(item, projectile, x, y, z, power, uncertainty);
    }
}
