// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LightningStrike;
import org.bukkit.entity.Player;

/** A lightning bolt (ADR-022): an entity that answers the {@code LightningStrike} type. */
@SuppressWarnings({"unchecked", "this-escape", "deprecation"})
final class ErisLightning extends ErisEntity implements LightningStrike {

    private final boolean effect;

    ErisLightning(ErisServer server, EntityBridge bridge, boolean effect) {
        super(server, bridge);
        this.effect = effect;
    }

    @Override
    public boolean isEffect() {
        return effect;
    }

    @Override
    public int getFlashes() {
        return 1;
    }

    @Override
    public void setFlashes(int flashes) {
        throw Unsupported.method("LightningStrike#setFlashes(int)");
    }

    @Override
    public int getLifeTicks() {
        return 0;
    }

    @Override
    public void setLifeTicks(int lifeTicks) {
        throw Unsupported.method("LightningStrike#setLifeTicks(int)");
    }

    @Override
    public Player getCausingPlayer() {
        return null;
    }

    @Override
    public void setCausingPlayer(Player player) {
        throw Unsupported.method("LightningStrike#setCausingPlayer(Player)");
    }

    @Override
    public int getFlashCount() {
        return getFlashes();
    }

    @Override
    public void setFlashCount(int count) {
        setFlashes(count);
    }

    @Override
    public Entity getCausingEntity() {
        return null;
    }

    @Override
    public LightningStrike.Spigot spigot() {
        return new LightningStrike.Spigot();
    }
}
