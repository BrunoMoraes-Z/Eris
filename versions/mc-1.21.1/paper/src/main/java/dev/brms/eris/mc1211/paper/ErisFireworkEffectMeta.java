// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ItemSnapshot;
import org.bukkit.FireworkEffect;
import org.bukkit.configuration.serialization.DelegateDeserialization;
import org.bukkit.inventory.meta.FireworkEffectMeta;

/** Meta of a firework star ({@code firework_explosion}). */
@DelegateDeserialization(ErisItemMeta.class)
@SuppressWarnings({"deprecation", "removal", "unchecked"})
final class ErisFireworkEffectMeta extends ErisItemMeta implements FireworkEffectMeta {

    static final String EXPLOSION = "minecraft:firework_explosion";

    ErisFireworkEffectMeta(ErisServer server, ItemSnapshot data) {
        super(server, data);
    }

    @Override
    public void setEffect(FireworkEffect effect) {
        if (effect == null) {
            clear(EXPLOSION);
        } else {
            put(EXPLOSION, FireworkData.write(effect));
        }
    }

    @Override
    public boolean hasEffect() {
        return getEffect() != null;
    }

    @Override
    public FireworkEffect getEffect() {
        return FireworkData.read(tree(EXPLOSION));
    }

    @Override
    public ErisFireworkEffectMeta clone() {
        return (ErisFireworkEffectMeta) super.clone();
    }
}
