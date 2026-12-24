// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import org.bukkit.configuration.serialization.ConfigurationSerialization;
import org.bukkit.inventory.ItemStack;

/**
 * The type names of configuration files. Eris writes Paper's names ({@code
 * org.bukkit.inventory.ItemStack}, {@code ItemMeta}, {@code Player}, {@code PlayerProfile}; Bukkit
 * registers the first itself) and still reads the class names that earlier builds wrote by mistake.
 * Bukkit calls {@code deserialize} by reflection, so a class registered here must be public.
 */
final class SavedTypes {

    private static final String OWN = "dev.brms.eris.mc1211.paper.";

    private SavedTypes() {}

    static void register() {
        ConfigurationSerialization.registerClass(ErisItemMeta.class);
        // These also register the class name itself, which covers the old files that name
        // ErisOfflinePlayer and ErisPlayerProfile.
        ConfigurationSerialization.registerClass(ErisOfflinePlayer.class);
        ConfigurationSerialization.registerClass(ErisPlayerProfile.class);

        // Old files: stacks (detached, slot mirror, the facade's) and online players.
        ConfigurationSerialization.registerClass(ItemStack.class, OWN + "ErisObjects$1");
        ConfigurationSerialization.registerClass(ItemStack.class, OWN + "ErisObjects$2");
        ConfigurationSerialization.registerClass(
                ItemStack.class, "org.bukkit.craftbukkit.inventory.CraftItemStack");
        ConfigurationSerialization.registerClass(ErisOfflinePlayer.class, OWN + "ErisPlayer");
        ConfigurationSerialization.registerClass(
                ErisOfflinePlayer.class, "org.bukkit.craftbukkit.entity.CraftPlayer");
    }
}
