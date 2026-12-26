// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import net.minecraft.world.entity.animal.horse.AbstractHorse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Target: the protected flag methods of {@code AbstractHorse}. Reason: ADR-057 section 8, the open
 * mouth has no public reader or writer, and {@code setStanding} also stops the grazing, which
 * Paper's forced rearing does not.
 */
@Mixin(value = AbstractHorse.class, priority = HorseMixinPriority.VALUE)
public interface AbstractHorseFlagsAccess {

    @Invoker("getFlag")
    boolean eris$getFlag(int flag);

    @Invoker("setFlag")
    void eris$setFlag(int flag, boolean value);
}
