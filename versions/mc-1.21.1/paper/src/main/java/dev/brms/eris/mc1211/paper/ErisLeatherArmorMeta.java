// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ItemSnapshot;
import java.util.Map;
import org.bukkit.Color;
import org.bukkit.configuration.serialization.DelegateDeserialization;
import org.bukkit.inventory.meta.LeatherArmorMeta;

/** Meta of leather armour and wolf armour ({@code dyed_color}). */
@DelegateDeserialization(ErisItemMeta.class)
@SuppressWarnings({"deprecation", "removal", "unchecked"})
final class ErisLeatherArmorMeta extends ErisItemMeta implements LeatherArmorMeta {

    static final String DYED = "minecraft:dyed_color";

    ErisLeatherArmorMeta(ErisServer server, ItemSnapshot data) {
        super(server, data);
    }

    @Override
    public Color getColor() {
        Object tree = tree(DYED);
        if (tree instanceof Map<?, ?> map && map.get("rgb") instanceof Number n) {
            return Color.fromRGB(n.intValue() & 0xFFFFFF);
        }
        if (tree instanceof Number n) {
            return Color.fromRGB(n.intValue() & 0xFFFFFF);
        }
        return server().getItemFactory().getDefaultLeatherColor();
    }

    @Override
    public void setColor(Color color) {
        if (color == null) {
            clear(DYED);
            return;
        }
        Map<String, Object> root = compound(DYED);
        root.put("rgb", color.asRGB());
        put(DYED, root);
    }

    @Override
    public boolean isDyed() {
        return tree(DYED) != null;
    }

    @Override
    public ErisLeatherArmorMeta clone() {
        return (ErisLeatherArmorMeta) super.clone();
    }
}
