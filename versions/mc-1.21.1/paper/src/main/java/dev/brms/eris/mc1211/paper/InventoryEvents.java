// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ClickKind;
import dev.brms.eris.bridge.HeldSlotChange;
import dev.brms.eris.bridge.InventoryClick;
import dev.brms.eris.bridge.InventoryClose;
import dev.brms.eris.bridge.InventoryOpen;
import dev.brms.eris.bridge.ItemDrop;
import dev.brms.eris.bridge.ItemPickup;
import dev.brms.eris.bridge.ItemSnapshot;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;

/**
 * The Bukkit events behind the item and inventory hooks (ADR-020). Each handler checks for a
 * listener before it builds anything, so a plugin that does not listen costs nothing.
 *
 * <p>Known differences from Paper: {@code InventoryClickEvent} is fired for single clicks, not for
 * drags (no {@code InventoryDragEvent}); the action is derived from the click kind and the stacks
 * (no {@code PLACE_SOME} or {@code HOTBAR_MOVE_AND_READD} distinction); a cancelled {@code
 * InventoryOpenEvent} closes the screen after the open packet was sent.
 */
final class InventoryEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    InventoryEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    void onOpen(InventoryOpen open) {
        if (!manager.hasListeners(InventoryOpenEvent.class)) {
            return;
        }
        Player player = server.objects().player(open.player());
        ErisInventory top = server.objects().inventory(open.top());
        ErisInventoryView view =
                new ErisInventoryView(
                        server,
                        player,
                        top,
                        (ErisInventory) player.getInventory(),
                        false,
                        open.legacyTitle());
        InventoryOpenEvent event = new InventoryOpenEvent(view);
        manager.callEvent(event);
        open.cancelled(event.isCancelled());
    }

    void onClose(InventoryClose close) {
        if (!manager.hasListeners(InventoryCloseEvent.class)) {
            return;
        }
        Player player = server.objects().player(close.player());
        dev.brms.eris.bridge.OpenView open =
                new dev.brms.eris.bridge.OpenView(close.top(), "Container", null);
        manager.callEvent(new InventoryCloseEvent(server.objects().view(player, open)));
    }

    void onClick(InventoryClick click) {
        if (!manager.hasListeners(InventoryClickEvent.class) || click.click() == ClickKind.DRAG) {
            return;
        }
        Player player = server.objects().player(click.player());
        ErisInventory bottom = (ErisInventory) player.getInventory();
        boolean own = click.top().equals(click.player().inventory());
        ErisInventory top = own ? bottom : server.objects().inventory(click.top());
        ErisInventoryView view =
                new ErisInventoryView(server, player, top, bottom, own, "Container");
        int raw = click.rawSlot();
        InventoryType.SlotType slotType = slotType(raw, view, own);
        ClickType type = clickType(click.click());
        InventoryAction action = action(click);
        InventoryClickEvent event =
                click.click() == ClickKind.NUMBER_KEY
                        ? new InventoryClickEvent(
                                view, slotType, raw, type, action, click.hotbarButton())
                        : new InventoryClickEvent(view, slotType, raw, type, action);
        manager.callEvent(event);
        click.cancelled(event.isCancelled());
    }

    private static InventoryType.SlotType slotType(int raw, ErisInventoryView view, boolean own) {
        if (raw == -999 || raw < 0) {
            return InventoryType.SlotType.OUTSIDE;
        }
        if (!own && raw < view.getTopInventory().getSize()) {
            return InventoryType.SlotType.CONTAINER;
        }
        int slot = view.convertSlot(raw);
        return slot < 9 ? InventoryType.SlotType.QUICKBAR : InventoryType.SlotType.CONTAINER;
    }

    private static ClickType clickType(ClickKind kind) {
        return switch (kind) {
            case LEFT -> ClickType.LEFT;
            case RIGHT -> ClickType.RIGHT;
            case SHIFT_LEFT -> ClickType.SHIFT_LEFT;
            case SHIFT_RIGHT -> ClickType.SHIFT_RIGHT;
            case MIDDLE -> ClickType.MIDDLE;
            case DOUBLE_CLICK -> ClickType.DOUBLE_CLICK;
            case DROP -> ClickType.DROP;
            case CONTROL_DROP -> ClickType.CONTROL_DROP;
            case NUMBER_KEY -> ClickType.NUMBER_KEY;
            case SWAP_OFFHAND -> ClickType.SWAP_OFFHAND;
            case CREATIVE -> ClickType.CREATIVE;
            case WINDOW_BORDER_LEFT -> ClickType.WINDOW_BORDER_LEFT;
            case WINDOW_BORDER_RIGHT -> ClickType.WINDOW_BORDER_RIGHT;
            default -> ClickType.UNKNOWN;
        };
    }

    private static InventoryAction action(InventoryClick click) {
        ItemSnapshot cursor = click.cursor();
        ItemSnapshot clicked = click.clicked();
        boolean hasCursor = !cursor.isEmpty();
        boolean hasClicked = !clicked.isEmpty();
        return switch (click.click()) {
            case LEFT ->
                    !hasCursor && !hasClicked
                            ? InventoryAction.NOTHING
                            : !hasCursor
                                    ? InventoryAction.PICKUP_ALL
                                    : !hasClicked || cursor.similarTo(clicked)
                                            ? InventoryAction.PLACE_ALL
                                            : InventoryAction.SWAP_WITH_CURSOR;
            case RIGHT ->
                    !hasCursor && !hasClicked
                            ? InventoryAction.NOTHING
                            : !hasCursor
                                    ? InventoryAction.PICKUP_HALF
                                    : !hasClicked || cursor.similarTo(clicked)
                                            ? InventoryAction.PLACE_ONE
                                            : InventoryAction.SWAP_WITH_CURSOR;
            case SHIFT_LEFT, SHIFT_RIGHT ->
                    hasClicked ? InventoryAction.MOVE_TO_OTHER_INVENTORY : InventoryAction.NOTHING;
            case DOUBLE_CLICK -> InventoryAction.COLLECT_TO_CURSOR;
            case DROP -> hasClicked ? InventoryAction.DROP_ONE_SLOT : InventoryAction.NOTHING;
            case CONTROL_DROP ->
                    hasClicked ? InventoryAction.DROP_ALL_SLOT : InventoryAction.NOTHING;
            case NUMBER_KEY, SWAP_OFFHAND -> InventoryAction.HOTBAR_SWAP;
            case MIDDLE -> InventoryAction.CLONE_STACK;
            case WINDOW_BORDER_LEFT ->
                    hasCursor ? InventoryAction.DROP_ALL_CURSOR : InventoryAction.NOTHING;
            case WINDOW_BORDER_RIGHT ->
                    hasCursor ? InventoryAction.DROP_ONE_CURSOR : InventoryAction.NOTHING;
            default -> InventoryAction.UNKNOWN;
        };
    }

    void onDrop(ItemDrop drop) {
        if (!manager.hasListeners(PlayerDropItemEvent.class)) {
            return;
        }
        Player player = server.objects().player(drop.player());
        Item item = (Item) server.objects().entity(drop.itemEntity());
        PlayerDropItemEvent event = new PlayerDropItemEvent(player, item);
        manager.callEvent(event);
        drop.cancelled(event.isCancelled());
    }

    void onPickup(ItemPickup pickup) {
        if (!manager.hasListeners(org.bukkit.event.entity.EntityPickupItemEvent.class)) {
            return;
        }
        LivingEntity player = (LivingEntity) server.objects().player(pickup.player());
        Item item = (Item) server.objects().entity(pickup.itemEntity());
        var event = new org.bukkit.event.entity.EntityPickupItemEvent(player, item, 0);
        manager.callEvent(event);
        pickup.cancelled(event.isCancelled());
    }

    void onHeld(HeldSlotChange change) {
        if (!manager.hasListeners(PlayerItemHeldEvent.class)) {
            return;
        }
        Player player = server.objects().player(change.player());
        PlayerItemHeldEvent event =
                new PlayerItemHeldEvent(player, change.previous(), change.next());
        manager.callEvent(event);
        change.cancelled(event.isCancelled());
    }
}
