// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.potion;

import com.google.common.base.Preconditions;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.potion.PotionEffectType;

/**
 * The effect conversions of Paper's {@code CraftPotionEffectType}, which ProtocolLib's effect
 * converter looks up by shape (signatures of build 133, {@code javap}). In Paper this class is also
 * the implementation of every {@code PotionEffectType}; in Eris those are the binding's, so a cast
 * of an effect type to this class still fails. Safe on any thread once the server has started.
 */
public final class CraftPotionEffectType {

    private CraftPotionEffectType() {}

    /** The effect type of a game effect holder. */
    public static PotionEffectType minecraftHolderToBukkit(Holder<MobEffect> minecraft) {
        return minecraftToBukkit(minecraft.value());
    }

    /** The registry's effect type of a game effect. */
    public static PotionEffectType minecraftToBukkit(MobEffect minecraft) {
        Preconditions.checkArgument(minecraft != null);
        ResourceLocation key = BuiltInRegistries.MOB_EFFECT.getKey(minecraft);
        Preconditions.checkState(key != null, "Unregistered mob effect %s", minecraft);
        PotionEffectType bukkit =
                Registry.EFFECT.get(new NamespacedKey(key.getNamespace(), key.getPath()));
        Preconditions.checkState(bukkit != null, "No potion effect type for %s", key);
        return bukkit;
    }

    /** The game effect of an effect type. */
    public static MobEffect bukkitToMinecraft(PotionEffectType bukkit) {
        Preconditions.checkArgument(bukkit != null);
        return BuiltInRegistries.MOB_EFFECT
                .getOptional(ResourceLocation.parse(bukkit.getKey().toString()))
                .orElseThrow();
    }

    /** The registry holder of an effect type. */
    public static Holder<MobEffect> bukkitToMinecraftHolder(PotionEffectType bukkit) {
        return BuiltInRegistries.MOB_EFFECT.wrapAsHolder(bukkitToMinecraft(bukkit));
    }
}
