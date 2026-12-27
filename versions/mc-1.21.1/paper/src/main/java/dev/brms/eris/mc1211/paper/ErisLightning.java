// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.LightningInfo;
import dev.brms.eris.bridge.PlayerBridge;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LightningStrike;
import org.bukkit.entity.Player;

/** A lightning bolt (ADR-022): an entity that answers the {@code LightningStrike} type. */
@SuppressWarnings({"unchecked", "this-escape", "deprecation"})
final class ErisLightning extends ErisEntity implements LightningStrike {

    private final ErisServer erisServer;
    private final boolean effect;
    private final PlayerBridge causingPlayer;

    ErisLightning(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
        this.erisServer = server;
        // Read once: nothing holds a refused bolt, so the bridge may not answer later.
        LightningInfo info = bridge.lightning().orElse(null);
        this.effect = info != null && info.effect();
        this.causingPlayer = info == null ? null : info.causingPlayer().orElse(null);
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
        return causingPlayer == null ? null : erisServer.objects().player(causingPlayer);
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
        return getCausingPlayer();
    }

    /**
     * As {@code CraftLightningStrike$1} of build 133: never silent, and {@code sendMessage} is left
     * to the API, which throws.
     */
    private static final LightningStrike.Spigot SPIGOT =
            new LightningStrike.Spigot() {
                @Override
                public boolean isSilent() {
                    return false;
                }
            };

    @Override
    public LightningStrike.Spigot spigot() {
        return SPIGOT;
    }
}
