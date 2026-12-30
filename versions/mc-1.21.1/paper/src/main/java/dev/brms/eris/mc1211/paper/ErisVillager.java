// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedVillager;

/**
 * A villager: a {@code Merchant} through {@link ErisAbstractVillager} (ADR-071 W1). Profession,
 * level and the rest of its own members are not implemented.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisVillager extends UnsupportedVillager {

    public ErisVillager(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
    }

    // A plugin that decorates a villager it found must not fail on these (EssentialsX's mob data).

    @Override
    public void setProfession(org.bukkit.entity.Villager.Profession profession) {
        erisServer().objects().ignoreWrite("Villager#setProfession");
    }

    @Override
    public void setVillagerType(org.bukkit.entity.Villager.Type type) {
        erisServer().objects().ignoreWrite("Villager#setVillagerType");
    }
}
