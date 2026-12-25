// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.brms.eris.bridge.RetainedWrapper;
import dev.brms.eris.mc1211.platform.EntityOriginData;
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
 * Paper in the root compound {@code BukkitValues} (ADR-019) and the entity's origin in {@code
 * Paper.Origin} (ADR-051), and NeoForge has no event for the save or the load of an entity's data.
 *
 * <p>Deliberately not behind a "plugins are active" check (ADR-019 decision 3): the hooks look at
 * the data only, so it survives the last save and a start without plugins. An entity without data
 * saves and loads as on official NeoForge. A mod entity that overrides either method without
 * calling {@code super} keeps no data.
 *
 * <p>Target: {@code Entity#restoreFrom}. Reason: the entity holds its plugin wrapper (ADR-059
 * decision 8), and a dimension change makes a new object with the same UUID, which must hold it
 * too. NeoForge has no event between the two objects. The slot is {@code Object}, so a mod that
 * reflects on {@code Entity} meets no Bukkit or Eris type, and it is never saved or synced. Without
 * plugins it stays null and the hook only tests that; no "plugins are active" check is needed. A
 * mod that overrides {@code restoreFrom} without calling {@code super}, or that re-creates an
 * entity some other way, drops the wrapper.
 */
@Mixin(value = Entity.class, priority = ProtectionMixinPriority.VALUE)
abstract class EntityPluginDataMixin implements EntityPluginDataCarrier {

    // Volatile: read off the server thread.
    @Unique private volatile EntityPluginData eris$pluginData;

    @Unique private volatile EntityOriginData eris$origin;

    @Unique private volatile Object eris$wrapper;

    @Override
    public Object eris$wrapper() {
        return eris$wrapper;
    }

    @Override
    public void eris$wrapper(Object wrapper) {
        eris$wrapper = wrapper;
        if (wrapper instanceof RetainedWrapper retained) {
            retained.heldBy(this);
        }
    }

    @Override
    public EntityOriginData eris$origin() {
        return eris$origin;
    }

    @Override
    public void eris$origin(EntityOriginData origin) {
        eris$origin = origin;
    }

    @Override
    public EntityPluginData eris$pluginData() {
        return eris$pluginData;
    }

    @Override
    public void eris$pluginData(EntityPluginData data) {
        eris$pluginData = data;
    }

    @Inject(
            method = "restoreFrom(Lnet/minecraft/world/entity/Entity;)V",
            at = @At("TAIL"),
            require = 1)
    private void eris$carryWrapper(Entity source, CallbackInfo ci) {
        Object wrapper = ((EntityPluginDataCarrier) source).eris$wrapper();
        if (wrapper != null) {
            eris$wrapper(wrapper);
        }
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
        EntityOriginData origin = eris$origin;
        if (origin != null) {
            origin.save(saved);
        }
        return saved;
    }

    @Inject(method = "load(Lnet/minecraft/nbt/CompoundTag;)V", at = @At("TAIL"), require = 1)
    private void eris$load(CompoundTag tag, CallbackInfo ci) {
        EntityPluginData.load((Entity) (Object) this, tag);
        EntityOriginData origin = EntityOriginData.read(tag);
        if (origin != null) {
            eris$origin = origin;
        }
    }
}
