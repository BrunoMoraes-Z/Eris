// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.world.entity.Entity;

/** Added to every arrow by a Mixin: a piercing arrow passes {@code entity} from now on. */
public interface PiercingIgnore {
    void eris$ignore(Entity entity);
}
