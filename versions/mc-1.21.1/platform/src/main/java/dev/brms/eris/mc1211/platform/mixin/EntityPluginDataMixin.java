// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.brms.eris.mc1211.platform.EntityPluginData;
import dev.brms.eris.mc1211.platform.EntityPluginDataCarrier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target: {@code Entity#saveWithoutId} and {@code Entity#load}. Reason: plugin data is stored as on
 * Paper in the root compound {@code BukkitValues} (ADR-019), and NeoForge has no event for the save
 * or the load of an entity's data.
 *
 * <p>Deliberately not behind a "plugins are active" check (ADR-019 decision 3): the hooks look at
 * the data only, so it survives the last save and a start without plugins. An entity without data
 * saves and loads as on official NeoForge. A mod entity that overrides either method without
 * calling {@code super} keeps no data.
 */
@Mixin(value = Entity.class, priority = ProtectionMixinPriority.VALUE)
abstract class EntityPluginDataMixin implements EntityPluginDataCarrier {

    // Volatile: read off the server thread.
    @Unique private volatile EntityPluginData eris$pluginData;

    @Override
    public EntityPluginData eris$pluginData() {
        return eris$pluginData;
    }

    @Override
    public void eris$pluginData(EntityPluginData data) {
        eris$pluginData = data;
    }

    @ModifyReturnValue(
            method =
                    "saveWithoutId(Lnet/minecraft/nbt/CompoundTag;)Lnet/minecraft/nbt/CompoundTag;",
            at = @At("RETURN"),
            require = 1)
    private CompoundTag eris$save(CompoundTag saved) {
        if (eris$pluginData != null) {
            EntityPluginData.save((Entity) (Object) this, saved);
        }
        return saved;
    }

    @Inject(method = "load(Lnet/minecraft/nbt/CompoundTag;)V", at = @At("TAIL"), require = 1)
    private void eris$load(CompoundTag tag, CallbackInfo ci) {
        EntityPluginData.load((Entity) (Object) this, tag);
    }
}
