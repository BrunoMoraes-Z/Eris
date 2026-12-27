// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import net.minecraft.world.entity.ItemBasedSteering;
import net.minecraft.world.entity.animal.Pig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Target: {@code Pig}. Reason: {@code LivingEntityBridge#setSaddled} takes the saddle off, which
 * only the private steering state does.
 */
@Mixin(value = Pig.class, priority = ProtectionMixinPriority.VALUE)
public interface PigAccess {

    @Accessor("steering")
    ItemBasedSteering eris$steering();
}
