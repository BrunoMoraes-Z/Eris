// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import net.minecraft.world.entity.PortalProcessor;
import net.minecraft.world.level.block.Portal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Target: {@code PortalProcessor}. Reason: which kind of portal an entity leaves through. */
@Mixin(value = PortalProcessor.class, priority = ProtectionMixinPriority.VALUE)
public interface PortalProcessorAccess {

    @Accessor("portal")
    Portal eris$portal();
}
