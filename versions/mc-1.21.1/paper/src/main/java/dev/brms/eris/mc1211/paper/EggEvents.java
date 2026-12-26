// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.event.entity.ThrownEggHatchEvent;
import dev.brms.eris.bridge.EggThrow;
import org.bukkit.entity.Egg;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerEggThrowEvent;

/**
 * The egg events (ADR-062 section 5): {@code PlayerEggThrowEvent} and then, as {@code
 * ThrownEgg#onHit} of Paper 1.21.1 build 133 does (verified with {@code javap}), {@code
 * ThrownEggHatchEvent} with what the first one left. Difference from Paper: the hook only knows
 * eggs of real players, so an egg of a dispenser or a mob fires no {@code ThrownEggHatchEvent}.
 */
final class EggEvents {

    /** No entity type has this key, so the platform hatches nothing for it. */
    private static final String NO_TYPE = "eris:unknown";

    private final ErisServer server;
    private final ErisPluginManager manager;

    EggEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    void onThrow(EggThrow hook) {
        if (!manager.hasListeners(PlayerEggThrowEvent.class)
                && !manager.hasListeners(ThrownEggHatchEvent.class)) {
            return;
        }
        Player player = (Player) server.objects().entity(hook.player());
        Egg egg = server.objects().egg(hook.egg());
        boolean hatching = hook.hatching();
        byte count = hatching ? (byte) hook.hatches() : 0;
        EntityType type = ErisEntity.typeOf(hook.hatchingType());
        PlayerEggThrowEvent thrown = new PlayerEggThrowEvent(player, egg, hatching, count, type);
        manager.callEvent(thrown);
        ThrownEggHatchEvent hatch =
                new ThrownEggHatchEvent(
                        egg,
                        thrown.isHatching(),
                        // As Paper: a throw switched off passes no count on.
                        thrown.isHatching() ? thrown.getNumHatches() : (byte) 0,
                        thrown.getHatchingType());
        manager.callEvent(hatch);
        EntityType chosen = hatch.getHatchingType();
        hook.outcome(
                hatch.isHatching(),
                hatch.getNumHatches(),
                chosen == EntityType.UNKNOWN ? NO_TYPE : chosen.getKey().toString());
    }
}
