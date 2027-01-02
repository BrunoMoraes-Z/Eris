// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import java.util.Map;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemCooldowns;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Target: {@code ItemCooldowns}. Reason: whether a handler set a cooldown of its own shows only in
 * the identity of the entry; two cooldowns of the same length look alike from outside. The game
 * does not say how long one still runs either (ADR-072).
 */
@Mixin(value = ItemCooldowns.class, priority = ProtectionMixinPriority.VALUE)
public interface ShotCooldownsAccess {

    @Accessor("cooldowns")
    Map<Item, Object> eris$entries();

    /** The clock of the ends of {@link #eris$entries()} (ADR-072: the ticks left). */
    @Accessor("tickCount")
    int eris$tick();
}
