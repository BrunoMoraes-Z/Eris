// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.DeathDrops;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.EntityDeath;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LiveStack;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.PlayerDeath;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;

/**
 * {@code EntityDeathEvent} and {@code PlayerDeathEvent} (ADR-044). A death cannot be cancelled, and
 * experience and, for other entities, the death message are not offered.
 *
 * <p>A real player's event fires with the inventory still full (section 4a): the answer of the
 * plugins is handed to the platform, which gives every item one place. For other entities the drops
 * are already out of them, so a request that cannot be obeyed (cancel, and for a fake player keep
 * inventory or items to keep) discards every edit: applying the list alone would destroy items.
 */
final class DeathEvents {

    static final String KEEP_UNSUPPORTED =
            "A plugin asked to keep the items of a dead player or to cancel a death. Eris does not"
                    + " support that yet: the items drop as usual and no item is lost.";

    static final String UNREADABLE =
            "A plugin put a stack into the death drops or the items to keep that cannot be read. It"
                    + " is skipped and everything else applies.";

    private final ErisServer server;
    private final ErisPluginManager manager;
    private final System.Logger logger;
    private boolean warnedKeep;
    private boolean warnedUnreadable;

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
        DeathDropList drops = drops(death.drops(), null);
        var source = source(death.damageTypeKey(), death.killer());
        EntityDeathEvent event =
                player
                        ? new PlayerDeathEvent((Player) entity, source, drops, 0, (Component) null)
                        : new EntityDeathEvent(entity, source, drops);
        try {
            manager.callEvent(event);
            if (!event.isCancelled() && !keeps(event)) {
                drops.writeBack();
            } else if (!warnedKeep) {
                warnedKeep = true;
                logger.log(System.Logger.Level.WARNING, KEEP_UNSUPPORTED);
            }
        } finally {
            drops.close();
        }
    }

    private static boolean keeps(EntityDeathEvent event) {
        return event instanceof PlayerDeathEvent died
                && (died.getKeepInventory() || !died.getItemsToKeep().isEmpty());
    }

    void onPlayerDeath(PlayerDeath death) {
        if (!manager.hasListeners(PlayerDeathEvent.class)) {
            return;
        }
        Player player = server.objects().player(death.player());
        DeathStacks held = new DeathStacks(death.player().inventory());
        // Before the first listener runs: a read of the inventory must find the listed stacks.
        for (int i = 0; i < death.drops().size(); i++) {
            LiveStack listed = death.drops().live(i);
            if (listed != null) {
                held.listed(listed);
            }
        }
        DeathDropList drops = drops(death.drops(), held);
        PlayerDeathEvent event =
                new PlayerDeathEvent(
                        player,
                        source(death.damageTypeKey(), death.killer()),
                        drops,
                        0,
                        (Component) null);
        event.setKeepInventory(death.gameKeepsInventory());
        DeathStacks outer = server.objects().dying(held);
        try {
            manager.callEvent(event);
            if (event.isCancelled()) {
                death.cancelled(true); // the platform discards everything and warns
                return;
            }
            // Everything is read before the first write to the payload.
            List<ItemSnapshot> keep = itemsToKeep(event);
            drops.writeBack();
            death.keepInventory(event.getKeepInventory());
            death.itemsToKeep(keep);
        } finally {
            server.objects().dying(outer);
            held.detachAll();
            drops.close();
        }
    }

    private List<ItemSnapshot> itemsToKeep(PlayerDeathEvent event) {
        List<ItemSnapshot> keep = new ArrayList<>();
        for (ItemStack stack : event.getItemsToKeep()) {
            try {
                ItemSnapshot snapshot = server.items().snapshotOf(stack);
                if (!snapshot.isEmpty()) {
                    keep.add(snapshot);
                }
            } catch (RuntimeException | LinkageError broken) {
                unreadable();
            }
        }
        return keep;
    }

    private DeathDropList drops(DeathDrops payload, DeathStacks held) {
        return new DeathDropList(server, payload, held, this::unreadable);
    }

    private ErisDamageSource source(String damageTypeKey, Optional<EntityBridge> killer) {
        Entity entity = killer.map(server.objects()::entity).orElse(null);
        return new ErisDamageSource(damageTypeKey, entity);
    }

    private void unreadable() {
        if (!warnedUnreadable) {
            warnedUnreadable = true;
            logger.log(System.Logger.Level.WARNING, UNREADABLE);
        }
    }
}
