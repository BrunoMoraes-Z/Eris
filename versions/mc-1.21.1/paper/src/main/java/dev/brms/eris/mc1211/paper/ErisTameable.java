// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedTameable;
import java.util.UUID;
import org.bukkit.entity.AnimalTamer;

/**
 * A {@code Tameable}: a wolf, a cat, a parrot, a horse and its kin (Paper's {@code
 * CraftTameableAnimal} and {@code CraftAbstractHorse}), or a modded animal that carries owner and
 * tame state (ADR-025). Behaviour follows Paper 1.21.1 build 133 (checked with {@code javap}):
 * {@code getOwner} is the online player when there is one, otherwise the offline player of the
 * owner UUID, and {@code null} only when there is no owner; {@code setOwner(tamer)} tames and sets
 * the owner, {@code setOwner(null)} untames and clears it. Target and leash come from the bridge
 * (ADR-027).
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisTameable extends UnsupportedTameable {

    private final ErisServer server;
    private final EntityBridge bridge;

    public ErisTameable(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
        this.server = server;
        this.bridge = bridge;
    }

    @Override
    public boolean isTamed() {
        return bridge.tamed();
    }

    @Override
    public void setTamed(boolean tamed) {
        AsyncGuard.run(server, "Tameable#setTamed", () -> bridge.setTamed(tamed));
    }

    @Override
    public UUID getOwnerUniqueId() {
        return bridge.ownerUuid().orElse(null);
    }

    @Override
    public AnimalTamer getOwner() {
        UUID owner = getOwnerUniqueId();
        if (owner == null) {
            return null;
        }
        org.bukkit.entity.Player online = server.getPlayer(owner);
        return online != null ? online : server.getOfflinePlayer(owner);
    }

    @Override
    public void setOwner(AnimalTamer tamer) {
        UUID owner = tamer == null ? null : tamer.getUniqueId();
        AsyncGuard.run(server, "Tameable#setOwner", () -> bridge.setOwner(owner));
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

    @Override
    public org.bukkit.loot.LootTable getLootTable() {
        return lootTableImpl();
    }

    @Override
    public long getSeed() {
        return lootSeedImpl();
    }
}
