// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import java.util.UUID;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.alchemy.PotionContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Target: {@code AreaEffectCloud}. Reason: the members {@code AreaEffectCloudBridge} (ADR-065)
 * reads and writes that the class keeps private.
 */
@Mixin(value = AreaEffectCloud.class, priority = ProtectionMixinPriority.VALUE)
public interface AreaEffectCloudAccess {

    @Accessor("potionContents")
    PotionContents eris$potionContents();

    @Accessor("reapplicationDelay")
    int eris$reapplicationDelay();

    @Accessor("reapplicationDelay")
    void eris$setReapplicationDelay(int ticks);

    @Accessor("ownerUUID")
    UUID eris$ownerUuid();

    @Accessor("ownerUUID")
    void eris$setOwnerUuid(UUID uuid);

    @Accessor("owner")
    void eris$setOwner(LivingEntity owner);
}
