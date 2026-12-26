// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Target: {@code ThrowableItemProjectile#getDefaultItem()} (protected). Reason: a thrown item whose
 * stack is empty stands for its type's item, as Paper's {@code CraftThrowableProjectile#getItem}.
 * An invoker: no behaviour changes.
 */
@Mixin(value = ThrowableItemProjectile.class, priority = 1000)
public interface ThrowableItemProjectileAccess {

    @Invoker("getDefaultItem")
    Item eris$defaultItem();
}
