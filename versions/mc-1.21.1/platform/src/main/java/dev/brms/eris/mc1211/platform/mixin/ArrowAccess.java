// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.alchemy.PotionContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Target: {@code Arrow}. Reason: the potion of an arrow, which {@code EntityBridge#arrowPotion}
 * reads and writes, is private to the class.
 */
@Mixin(value = Arrow.class, priority = ProtectionMixinPriority.VALUE)
public interface ArrowAccess {

    @Invoker("getPotionContents")
    PotionContents eris$potionContents();

    @Invoker("setPotionContents")
    void eris$setPotionContents(PotionContents contents);
}
