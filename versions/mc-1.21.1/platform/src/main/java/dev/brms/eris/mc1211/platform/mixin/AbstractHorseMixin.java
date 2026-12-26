// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.brms.eris.mc1211.platform.HorseTemperCarrier;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * ADR-057 section 8: Paper's per-horse maximum domestication. The field stays 0 on a horse no
 * plugin and no saved data gave a value, so each hook is then one field check.
 *
 * <p>Saving and loading look at the data only, so a world keeps the key when it runs without
 * plugins (ADR-019 decision 3). Only the effect needs plugins to be running.
 */
@Mixin(value = AbstractHorse.class, priority = HorseMixinPriority.VALUE)
abstract class AbstractHorseMixin implements HorseTemperCarrier {

    @Unique private volatile int eris$maxTemper;

    @Override
    public int eris$maxTemper() {
        return eris$maxTemper;
    }

    @Override
    public void eris$setMaxTemper(int max) {
        eris$maxTemper = max;
    }

    /**
     * Target: the return of {@code AbstractHorse#getMaxTemper}. Reason: the game has no per-horse
     * maximum, only the method. {@code Llama} overrides it, see {@code LlamaMixin}.
     */
    @ModifyReturnValue(method = "getMaxTemper", at = @At("RETURN"), require = 1)
    private int eris$ownMaximum(int original) {
        int set = eris$maxTemper;
        return set == 0 || !PlatformHooks.DOMESTICATION.active() ? original : set;
    }

    /**
     * Target: the tail of {@code AbstractHorse#addAdditionalSaveData}. Reason: the value is saved
     * under Paper's key, only when it differs from what the class answers by itself, so a horse of
     * a Paper world, which always has the key, loses it again when it says nothing.
     */
    @Inject(method = "addAdditionalSaveData", at = @At("TAIL"), require = 1)
    private void eris$saveMaximum(CompoundTag tag, CallbackInfo ci) {
        int set = eris$maxTemper;
        if (set == 0) {
            return;
        }
        // With the field unset, the method answers the class's own value, a mod's override
        // included. Asked at save time: during a load a mod's horse is not complete yet.
        eris$maxTemper = 0;
        int own;
        try {
            own = ((AbstractHorse) (Object) this).getMaxTemper();
        } finally {
            eris$maxTemper = set;
        }
        if (set != own) {
            tag.putInt(KEY, set);
        }
    }

    /**
     * Target: the tail of {@code AbstractHorse#readAdditionalSaveData}. Reason: reads Paper's key.
     * A value that could not have been set (0 or less) is ignored.
     */
    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"), require = 1)
    private void eris$loadMaximum(CompoundTag tag, CallbackInfo ci) {
        if (tag.contains(KEY, Tag.TAG_ANY_NUMERIC)) {
            eris$maxTemper = Math.max(0, tag.getInt(KEY));
        }
    }
}
