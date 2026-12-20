// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.util;

import net.minecraft.resources.ResourceLocation;
import org.bukkit.NamespacedKey;

/**
 * Conversions between Bukkit's {@link NamespacedKey} and the game's {@link ResourceLocation}. The
 * member set is that of Paper 1.21.1 build 133 ({@code javap}: a public constructor and the four
 * static methods).
 */
public final class CraftNamespacedKey {

    public CraftNamespacedKey() {}

    /** The key of a text such as {@code minecraft:stone}, or null when the text is not a key. */
    public static NamespacedKey fromStringOrNull(String string) {
        if (string == null || string.isEmpty()) {
            return null;
        }
        ResourceLocation location = ResourceLocation.tryParse(string);
        return location == null ? null : fromMinecraft(location);
    }

    /**
     * The key of a text, as the game parses it.
     *
     * @throws net.minecraft.ResourceLocationException when the text is not a key
     */
    public static NamespacedKey fromString(String string) {
        return fromMinecraft(ResourceLocation.parse(string));
    }

    public static NamespacedKey fromMinecraft(ResourceLocation location) {
        return new NamespacedKey(location.getNamespace(), location.getPath());
    }

    public static ResourceLocation toMinecraft(NamespacedKey key) {
        return ResourceLocation.fromNamespaceAndPath(key.getNamespace(), key.getKey());
    }
}
