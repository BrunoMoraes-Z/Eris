// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityDeath;
import dev.brms.eris.bridge.PlayerBridge;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.PlayerDeathEvent;

/**
 * {@code EntityDeathEvent} and {@code PlayerDeathEvent} (ADR-044). The death is not cancellable (it
 * already happened) and the experience and the death message are already out, so only the drops can
 * be changed.
 *
 * <p>The item-loss rule: a plugin that asks to keep the items of a player (keep inventory, items to
 * keep) or cancels the death cannot be obeyed, and applying its list edits alone would destroy or
 * copy items. Then every edit is discarded and the game's drops fall as they are.
 */
final class DeathEvents {

    static final String KEEP_UNSUPPORTED =
            "A plugin asked to keep the items of a dead player or to cancel a death. Eris does not"
                    + " support that yet: the items drop as usual and no item is lost.";

    private final ErisServer server;
    private final ErisPluginManager manager;
    private final System.Logger logger;
    private boolean warned;

    DeathEvents(ErisServer server, ErisPluginManager manager, System.Logger logger) {
        this.server = server;
        this.manager = manager;
        this.logger = logger;
    }

    void onDeath(EntityDeath death) {
        boolean player = death.entity() instanceof PlayerBridge;
        if (!manager.hasListeners(player ? PlayerDeathEvent.class : EntityDeathEvent.class)) {
            return;
        }
        LivingEntity entity = (LivingEntity) server.objects().entity(death.entity());
        Entity killer = death.killer().map(server.objects()::entity).orElse(null);
        var source = new ErisDamageSource(death.damageTypeKey(), killer);
        DeathDropList drops = new DeathDropList(server, death.drops());
        EntityDeathEvent event;
        if (player) {
            PlayerDeathEvent died =
                    new PlayerDeathEvent((Player) entity, source, drops, 0, (Component) null);
            died.setKeepInventory(death.keepsInventory());
            event = died;
        } else {
            event = new EntityDeathEvent(entity, source, drops);
        }
        try {
            manager.callEvent(event);
            if (!asksToKeep(event, death.keepsInventory())) {
                drops.writeBack();
            } else if (!warned) {
                warned = true;
                logger.log(System.Logger.Level.WARNING, KEEP_UNSUPPORTED);
            }
        } finally {
            drops.close();
        }
    }

    private static boolean asksToKeep(EntityDeathEvent event, boolean gameKeeps) {
        return event.isCancelled()
                || event instanceof PlayerDeathEvent died
                        && (died.getKeepInventory() != gameKeeps
                                || !died.getItemsToKeep().isEmpty());
    }
}
