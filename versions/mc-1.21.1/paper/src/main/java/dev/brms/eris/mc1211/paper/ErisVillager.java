// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedVillager;

/**
 * A villager: a {@code Merchant} through {@link ErisAbstractVillager} (ADR-071 W1). Profession,
 * level and the rest of its own reads answer neutrally; their writes are not implemented or are
 * ignored.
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

    // What the bridge does not carry answers a neutral value: a read in a listener never throws.

    @Override
    public org.bukkit.entity.Villager.Profession getProfession() {
        return org.bukkit.entity.Villager.Profession.NONE;
    }

    @Override
    public org.bukkit.entity.Villager.Type getVillagerType() {
        return org.bukkit.entity.Villager.Type.PLAINS;
    }

    @Override
    public int getVillagerLevel() {
        return 1;
    }

    @Override
    public int getVillagerExperience() {
        return 0;
    }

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
