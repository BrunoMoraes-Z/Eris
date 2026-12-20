// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.mc1211.paper.generated.UnsupportedMenuType;
import org.bukkit.NamespacedKey;

/** A menu type by key (ADR-020); {@code InventoryType}'s constants need every vanilla one. */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation"})
final class ErisMenuType extends UnsupportedMenuType
        implements org.bukkit.inventory.MenuType.Typed {

    private final NamespacedKey key;

    ErisMenuType(String key) {
        this.key = NamespacedKey.fromString(key);
    }

    @Override
    public NamespacedKey getKey() {
        return key;
    }

    @Override
    public org.bukkit.inventory.InventoryView create(
            org.bukkit.entity.HumanEntity player, String title) {
        throw Unsupported.method("MenuType.Typed#create(HumanEntity, String)");
    }

    @Override
    public org.bukkit.inventory.MenuType.Typed typed() {
        return this;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ErisMenuType other && key.equals(other.key);
    }

    @Override
    public int hashCode() {
        return key.hashCode();
    }

    @Override
    public String toString() {
        return "MenuType{" + key + "}";
    }
}
