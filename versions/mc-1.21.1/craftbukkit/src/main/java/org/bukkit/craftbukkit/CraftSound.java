// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit;

import com.google.common.base.Preconditions;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import org.bukkit.Sound;

/**
 * The sound conversions of Paper's {@code CraftSound}, which ProtocolLib's sound converter looks up
 * by shape (signatures and behaviour of build 133, {@code javap -c}). Safe on any thread.
 */
@SuppressWarnings("deprecation") // Sound#getKey: deprecated in the API, what Paper calls
public class CraftSound {

    /** The sound of a game sound; a sound with no API constant is refused. */
    public static Sound minecraftToBukkit(SoundEvent minecraft) {
        Preconditions.checkArgument(minecraft != null);
        ResourceLocation key =
                BuiltInRegistries.SOUND_EVENT.getResourceKey(minecraft).orElseThrow().location();
        Sound bukkit = Keys.BY_KEY.get(key.toString());
        Preconditions.checkArgument(bukkit != null);
        return bukkit;
    }

    /** The game sound of a sound. */
    public static SoundEvent bukkitToMinecraft(Sound bukkit) {
        Preconditions.checkArgument(bukkit != null);
        return BuiltInRegistries.SOUND_EVENT
                .getOptional(ResourceLocation.parse(bukkit.getKey().toString()))
                .orElseThrow();
    }

    /** The registry holder of a sound. */
    public static Holder<SoundEvent> bukkitToMinecraftHolder(Sound bukkit) {
        Holder<SoundEvent> holder =
                BuiltInRegistries.SOUND_EVENT.wrapAsHolder(bukkitToMinecraft(bukkit));
        if (holder instanceof Holder.Reference<SoundEvent> reference) {
            return reference;
        }
        throw new IllegalArgumentException("No registry holder for " + bukkit);
    }

    /** The path of the sound's key, as Paper answers. */
    public static String getSound(Sound sound) {
        return sound.getKey().getKey();
    }

    /** The sounds by key, without {@code org.bukkit.Registry}, which needs a running server. */
    private static final class Keys {

        static final Map<String, Sound> BY_KEY = index();

        private static Map<String, Sound> index() {
            Map<String, Sound> index = new HashMap<>();
            for (Sound sound : Sound.values()) {
                index.put(sound.getKey().toString(), sound);
            }
            return index;
        }
    }
}
