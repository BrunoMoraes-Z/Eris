// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.event.inventory.PrepareResultEvent;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.MenuResult;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.inventory.PrepareGrindstoneEvent;
import org.bukkit.event.inventory.PrepareSmithingEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.view.AnvilView;

/**
 * The Bukkit events behind the station result hook (ADR-070, track A): {@code PrepareAnvilEvent},
 * {@code PrepareSmithingEvent}, {@code PrepareGrindstoneEvent} and, for the stonecutter, loom and
 * cartography table, {@code PrepareResultEvent}.
 */
final class MenuEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    MenuEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    void onPrepare(MenuResult hook) {
        // One handler list serves all of them, and crafting has an event of its own.
        if (!manager.hasListeners(PrepareResultEvent.class)
                || hook.kind() == MenuResult.Kind.CRAFTING) {
            return;
        }
        InventoryBridge station = hook.station();
        int slot = hook.resultSlot();
        ItemSnapshot was = station.get(slot);
        List<ItemSnapshot> inputs = inputs(station, slot);
        Player player = server.objects().player(hook.player());
        ErisInventoryView view =
                ErisInventoryView.of(
                        server,
                        player,
                        server.objects().inventory(station),
                        (ErisInventory) player.getInventory(),
                        false,
                        hook.view().legacyTitle());
        // A copy, as Paper's: what counts is what getResult() answers after the event.
        ItemStack shown = was.isEmpty() ? null : server.items().stack(was);
        PrepareResultEvent event =
                switch (hook.kind()) {
                    case ANVIL -> new PrepareAnvilEvent((AnvilView) view, shown);
                    case SMITHING -> new PrepareSmithingEvent(view, shown);
                    case GRINDSTONE -> new PrepareGrindstoneEvent(view, shown);
                    default -> new PrepareResultEvent(view, shown);
                };
        manager.callEvent(event);
        ItemSnapshot decided = server.items().snapshotOf(event.getResult());
        if (!same(decided, was)) {
            station.set(slot, decided);
        } else if (!same(station.get(slot), was) && inputs.equals(inputs(station, slot))) {
            // Paper writes the event's result over whatever the slot was given directly. With
            // changed inputs the slot holds what the game computed for them, which stays.
            station.set(slot, was);
        }
    }

    private static List<ItemSnapshot> inputs(InventoryBridge station, int resultSlot) {
        List<ItemSnapshot> inputs = new ArrayList<>(resultSlot);
        for (int i = 0; i < resultSlot; i++) {
            inputs.add(station.get(i));
        }
        return inputs;
    }

    private static boolean same(ItemSnapshot one, ItemSnapshot other) {
        return one.isEmpty() ? other.isEmpty() : one.equals(other);
    }
}
