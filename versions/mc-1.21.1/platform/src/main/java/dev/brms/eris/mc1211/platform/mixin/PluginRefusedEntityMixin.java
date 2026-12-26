// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.PluginRefusable;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** The mark {@code PluginSpawnRefusal} reads: one field, never saved. */
@Mixin(value = Entity.class, priority = 1000)
abstract class PluginRefusedEntityMixin implements PluginRefusable {

    @Unique private boolean eris$pluginRefused;

    @Override
    public boolean eris$pluginRefused() {
        return eris$pluginRefused;
    }

    @Override
    public void eris$pluginRefused(boolean refused) {
        eris$pluginRefused = refused;
    }
}
