// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;

/** Sound keys as the bridge takes them (ADR-056). */
final class Sounds {

    private Sounds() {}

    /**
     * The registry entry of the key (vanilla or a mod's), else a direct holder, so that a sound of a
     * resource pack plays. {@code null} when the key is no resource location.
     */
    static Holder<SoundEvent> holder(String soundKey) {
        ResourceLocation id = ResourceLocation.tryParse(soundKey);
        if (id == null) {
            return null;
        }
        var registered = BuiltInRegistries.SOUND_EVENT.getHolder(id);
        return registered.isPresent()
                ? registered.get()
                : Holder.direct(SoundEvent.createVariableRangeEvent(id));
    }
}
