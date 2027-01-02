// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import net.minecraft.world.entity.ItemBasedSteering;
import net.minecraft.world.entity.monster.Strider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Target: {@code Strider}. Reason: as {@link PigAccess}, for the strider's saddle. */
@Mixin(value = Strider.class, priority = ProtectionMixinPriority.VALUE)
public interface StriderAccess {

    @Accessor("steering")
    ItemBasedSteering eris$steering();
}
