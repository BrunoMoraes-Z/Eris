// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.portal.PortalShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Target: {@code PortalShape}. Reason: the blocks a lit frame consists of, listed by {@code
 * PortalCreateEvent} (ADR-064).
 */
@Mixin(value = PortalShape.class, priority = ProtectionMixinPriority.VALUE)
public interface PortalShapeAccess {

    @Accessor("axis")
    Direction.Axis eris$axis();

    @Accessor("rightDir")
    Direction eris$rightDir();

    @Accessor("bottomLeft")
    BlockPos eris$bottomLeft();

    @Accessor("width")
    int eris$width();

    @Accessor("height")
    int eris$height();
}
