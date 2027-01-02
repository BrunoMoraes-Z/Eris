// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import net.minecraft.core.Direction;
import net.minecraft.world.entity.monster.Shulker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Target: the peek and attached face of {@code Shulker}. Reason: {@code ShulkerBridge} (ADR-071
 * "Mob data"). Only invokers: nothing is injected.
 */
@Mixin(value = Shulker.class, priority = ProtectionMixinPriority.VALUE)
public interface ShulkerAccess {

    @Invoker("getRawPeekAmount")
    int eris$rawPeek();

    /** The game's own setter, with its armour, sound and game event. */
    @Invoker("setRawPeekAmount")
    void eris$setRawPeek(int percent);

    @Invoker("setAttachFace")
    void eris$setAttachFace(Direction face);
}
