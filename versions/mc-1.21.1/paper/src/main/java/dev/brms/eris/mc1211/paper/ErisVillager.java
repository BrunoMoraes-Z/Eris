// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedVillager;

/**
 * A villager: a {@code Merchant} through {@link ErisAbstractVillager} (ADR-071 W1). Its profession,
 * type, level and experience throw until the bridge carries them: a plugin that picks up and
 * restores villagers, or spares those with a profession, would destroy a trader on an invented
 * answer. Writes of the profession and type are ignored.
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

    // Neither of these makes a plugin destroy or hand out a villager: they answer neutrally.

    @Override
    public int getRestocksToday() {
        return 0;
    }

    @Override
    public com.destroystokyo.paper.entity.villager.Reputation getReputation(java.util.UUID player) {
        return new com.destroystokyo.paper.entity.villager.Reputation();
    }

    @Override
    public java.util.Map<java.util.UUID, com.destroystokyo.paper.entity.villager.Reputation>
            getReputations() {
        return java.util.Map.of();
    }
}
