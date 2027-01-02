// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import java.util.UUID;
import net.minecraft.world.entity.animal.Fox;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * ADR-071 track E1. Target: {@code Fox#addTrustedUUID}. Reason: Paper gives a cub its trust before
 * {@code EntityBreedEvent}.
 */
@Mixin(value = Fox.class, priority = ProtectionMixinPriority.VALUE)
public interface FoxTrustAccess {

    @Invoker("addTrustedUUID")
    void eris$trust(UUID player);
}
