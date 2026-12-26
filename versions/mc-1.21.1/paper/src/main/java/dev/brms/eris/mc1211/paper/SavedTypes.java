// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.nio.charset.StandardCharsets;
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

    /**
     * A string as a configuration file holds it. SnakeYAML writes a string with characters it calls
     * unprintable, control characters among them, as {@code !!binary} UTF-8 and loads it back as
     * {@code byte[]}.
     */
    static String text(Object value) {
        if (value instanceof byte[] bytes) {
            return new String(bytes, StandardCharsets.UTF_8);
        }
        return String.valueOf(value);
    }

    /**
     * The value to write for a string. U+0085 is printable for SnakeYAML but a line break when it
     * reads the file, so such a string is written as bytes, which {@link #text} reads.
     */
    static Object savable(String value) {
        return value.indexOf('\u0085') < 0 ? value : value.getBytes(StandardCharsets.UTF_8);
    }

    static void register() {
        ConfigurationSerialization.registerClass(ErisItemMeta.class);
        PaperSavedComponents.register();
        // These also register the class name itself, which covers the old files that name
        // ErisOfflinePlayer and ErisPlayerProfile.
        ConfigurationSerialization.registerClass(ErisOfflinePlayer.class);
        ConfigurationSerialization.registerClass(ErisPlayerProfile.class);

        // Old files: stacks of the binding, by the anonymous classes that held them, and of the
        // facade. The names are those of files already written and stay as literal strings,
        // whatever class bears one today. ErisObjects$1 is a detached stack; $2 a slot mirror, or
        // since ADR-044 the stack over a cell; $3 the slot mirror since ADR-044. The CraftFacade
        // ones are its default methods.
        for (String old :
                new String[] {
                    "dev.brms.eris.mc1211.paper.ErisObjects$1",
                    "dev.brms.eris.mc1211.paper.ErisObjects$2",
                    "dev.brms.eris.mc1211.paper.ErisObjects$3",
                    "dev.brms.eris.mc1211.paper.CraftFacade$1",
                    "dev.brms.eris.mc1211.paper.CraftFacade$2",
                    "dev.brms.eris.mc1211.paper.CraftFacade$3",
                    "org.bukkit.craftbukkit.inventory.CraftItemStack"
                }) {
            ConfigurationSerialization.registerClass(ItemStack.class, old);
        }
        // Online players. Delegate is the player object inside the facade's CraftPlayer, which its
        // own methods can hand out.
        ConfigurationSerialization.registerClass(
                ErisOfflinePlayer.class, "org.bukkit.craftbukkit.entity.CraftHumanEntity$Delegate");
        ConfigurationSerialization.registerClass(ErisOfflinePlayer.class, OWN + "ErisPlayer");
        ConfigurationSerialization.registerClass(
                ErisOfflinePlayer.class, "org.bukkit.craftbukkit.entity.CraftPlayer");
    }
}
