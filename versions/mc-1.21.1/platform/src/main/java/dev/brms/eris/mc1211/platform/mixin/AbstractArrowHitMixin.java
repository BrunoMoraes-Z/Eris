// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.PiercingIgnore;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/**
 * Target: {@code AbstractArrow}. Reason: a piercing arrow whose entity hit a plugin refused
 * (ADR-065) goes into the arrow's own ignore list, as on Paper. No injector: nothing to require.
 */
@Mixin(value = AbstractArrow.class, priority = ProtectionMixinPriority.VALUE)
abstract class AbstractArrowHitMixin implements PiercingIgnore {

    @Shadow private IntOpenHashSet piercingIgnoreEntityIds;

    @Override
    public void eris$ignore(Entity entity) {
        if (piercingIgnoreEntityIds == null) {
            piercingIgnoreEntityIds = new IntOpenHashSet(5);
        }
        piercingIgnoreEntityIds.add(entity.getId());
    }
}
