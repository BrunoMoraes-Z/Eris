// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.ExperienceOrbData;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.ExperienceOrb;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target: {@code ExperienceOrb}. Reason: {@code ExperienceOrbBridge} (ADR-071 G3): the private
 * count, and a value above what the game saves. Only an orb a plugin wrote, or one loaded with the
 * key, ever writes the key; every other orb saves as the game does.
 *
 * <p>Saving and loading look at the data only, so a world keeps the value when it runs without
 * plugins (ADR-019 decision 3).
 */
@Mixin(value = ExperienceOrb.class, priority = ProtectionMixinPriority.VALUE)
abstract class ExperienceOrbDataMixin implements ExperienceOrbData {

    @Unique private static final String ERIS_KEY = "ErisValue";

    @Shadow public int value;

    @Shadow private int count;

    @Unique private boolean eris$keepValue;

    @Override
    public int eris$count() {
        return count;
    }

    @Override
    public void eris$count(int wanted) {
        count = wanted;
    }

    @Override
    public void eris$keepValue() {
        eris$keepValue = true;
    }

    @Override
    public boolean eris$valueWritten() {
        return eris$keepValue;
    }

    /**
     * Target: the tail of {@code addAdditionalSaveData}. Reason: the game writes a short, which a
     * larger value would turn negative. The short is written as its maximum, so that a server
     * without Eris still pays something, and the whole value beside it.
     */
    @Inject(method = "addAdditionalSaveData", at = @At("TAIL"), require = 1)
    private void eris$save(CompoundTag tag, CallbackInfo ci) {
        if (eris$keepValue && value > Short.MAX_VALUE) {
            tag.putShort("Value", Short.MAX_VALUE);
            tag.putInt(ERIS_KEY, value);
        }
    }

    /**
     * Target: the tail of {@code merge}. Reason: the orb that stays may be one a mod wrote and the
     * one that goes one a plugin wrote; the value must stay kept.
     */
    @Inject(method = "merge", at = @At("TAIL"), require = 1)
    private void eris$keepOnMerge(ExperienceOrb source, CallbackInfo ci) {
        if (((ExperienceOrbData) source).eris$valueWritten()) {
            eris$keepValue = true;
        }
    }

    /**
     * Target: the tail of {@code readAdditionalSaveData}. Reason: takes the whole value back, only
     * while the game's short still is the one it was written beside: {@code /data merge} wins.
     */
    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"), require = 1)
    private void eris$load(CompoundTag tag, CallbackInfo ci) {
        if (tag.contains(ERIS_KEY, Tag.TAG_INT)) {
            int whole = tag.getInt(ERIS_KEY);
            if (whole > Short.MAX_VALUE && value == Short.MAX_VALUE) {
                value = whole;
                eris$keepValue = true;
            }
        }
    }
}
