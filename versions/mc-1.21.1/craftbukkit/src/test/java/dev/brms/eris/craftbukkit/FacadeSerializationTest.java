// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.craftbukkit;

import static org.assertj.core.api.Assertions.assertThat;

import org.bukkit.configuration.serialization.ConfigurationSerializable;
import org.bukkit.configuration.serialization.ConfigurationSerialization;
import org.junit.jupiter.api.Test;

/** The facade's objects are saved in a configuration under Paper's type names. */
class FacadeSerializationTest {

    private String alias(String name) throws ClassNotFoundException {
        return ConfigurationSerialization.getAlias(
                Class.forName(name, false, getClass().getClassLoader())
                        .asSubclass(ConfigurationSerializable.class));
    }

    @Test
    void stacksAndPlayersUsePapersNames() throws Exception {
        assertThat(alias("org.bukkit.craftbukkit.inventory.CraftItemStack"))
                .isEqualTo("org.bukkit.inventory.ItemStack");
        assertThat(alias("org.bukkit.craftbukkit.entity.CraftPlayer")).isEqualTo("Player");
        assertThat(alias("org.bukkit.craftbukkit.entity.CraftHumanEntity$Delegate"))
                .isEqualTo("Player");
    }
}
