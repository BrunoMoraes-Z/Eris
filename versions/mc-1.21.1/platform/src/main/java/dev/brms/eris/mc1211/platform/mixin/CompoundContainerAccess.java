// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Target: the two halves of {@code CompoundContainer} (private fields). Reason: a double chest
 * keeps its own stacks only when both halves do, which decides how a write through an inventory
 * view reaches it (ADR-049 section 3). Accessors: they change no behaviour and inject into no call
 * site.
 */
@Mixin(value = CompoundContainer.class, priority = 1000)
public interface CompoundContainerAccess {

    @Accessor("container1")
    Container eris$first();

    @Accessor("container2")
    Container eris$second();
}
