// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedCreature;

/**
 * A {@code Creature} that is neither an animal nor a monster (a villager). Plugins branch on these
 * types with {@code instanceof} (GriefPrevention protects livestock by {@code Animals}); the
 * members they add to the entity chain throw a clear {@link UnsupportedOperationException} until
 * the bridge carries them. Picked by {@link ErisObjects} from the API's class of the entity type,
 * so a mod's entity (no API class) stays a plain living entity. Under the CraftBukkit facade the
 * facade's class owns one of these and forwards to it.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisCreature extends UnsupportedCreature {

    public ErisCreature(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
    }

    // Target and leash read the bridge (ADR-027); Paper's shapes live in ErisLivingEntity.

    @Override
    public org.bukkit.entity.LivingEntity getTarget() {
        return targetImpl();
    }

    @Override
    public void setTarget(org.bukkit.entity.LivingEntity target) {
        setTargetImpl(target);
    }

    @Override
    public boolean isLeashed() {
        return leashedImpl();
    }

    @Override
    public org.bukkit.entity.Entity getLeashHolder() {
        return leashHolderImpl();
    }

    @Override
    public boolean setLeashHolder(org.bukkit.entity.Entity holder) {
        return setLeashHolderImpl(holder);
    }

    // Lootable (ADR-051), as Paper's CraftMob: the table or the seed, never one through the other.

    @Override
    public org.bukkit.loot.LootTable getLootTable() {
        return EntityLoot.table(erisServer(), entityBridge());
    }

    @Override
    public long getSeed() {
        return EntityLoot.seed(erisServer(), entityBridge());
    }

    @Override
    public void setLootTable(org.bukkit.loot.LootTable table) {
        EntityLoot.setMobTable(erisServer(), entityBridge(), table);
    }

    /** Paper's CraftMob lacks this overload; both fields are written. */
    @Override
    public void setLootTable(org.bukkit.loot.LootTable table, long seed) {
        EntityLoot.setMobTable(erisServer(), entityBridge(), table);
        EntityLoot.setMobSeed(erisServer(), entityBridge(), seed);
    }

    @Override
    public void setSeed(long seed) {
        EntityLoot.setMobSeed(erisServer(), entityBridge(), seed);
    }
}
