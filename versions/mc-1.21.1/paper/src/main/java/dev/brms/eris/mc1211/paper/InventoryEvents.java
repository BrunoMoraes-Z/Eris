// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ArrowPickup;
import dev.brms.eris.bridge.ClickKind;
import dev.brms.eris.bridge.HeldSlotChange;
import dev.brms.eris.bridge.InventoryClick;
import dev.brms.eris.bridge.InventoryClose;
import dev.brms.eris.bridge.InventoryMove;
import dev.brms.eris.bridge.InventoryOpen;
import dev.brms.eris.bridge.InventoryPickup;
import dev.brms.eris.bridge.ItemDrop;
import dev.brms.eris.bridge.ItemPickup;
import dev.brms.eris.bridge.ItemSnapshot;
import io.papermc.paper.event.player.CartographyItemEvent;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.inventory.SmithItemEvent;
import org.bukkit.event.player.PlayerAttemptPickupItemEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerPickupArrowEvent;
import org.bukkit.event.player.PlayerPickupItemEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;

/**
 * The Bukkit events behind the item and inventory hooks (ADR-020). Each handler checks for a
 * listener before it builds anything, so a plugin that does not listen costs nothing.
 *
 * <p>Known differences from Paper: {@code InventoryClickEvent} is fired for single clicks, not for
 * drags (no {@code InventoryDragEvent}); the action is derived from the click kind and the stacks
 * (no {@code PLACE_SOME} or {@code HOTBAR_MOVE_AND_READD} distinction); a cancelled {@code
 * InventoryOpenEvent} closes the screen after the open packet was sent; {@code
 * InventoryMoveItemEvent} is fired only for a transfer the target accepts and the moved item cannot
 * be replaced (ADR-039, one WARN per plugin).
 */
final class InventoryEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;
    private final Set<String> replacedMovedItems = ConcurrentHashMap.newKeySet();
    private ItemStack placeholder;
    private int replacements; // main thread only

    InventoryEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    void onOpen(InventoryOpen open) {
        if (!manager.wants(InventoryOpenEvent.class, open.vetoed())) {
            return;
        }
        Player player = server.objects().player(open.player());
        ErisInventory top = server.objects().inventory(open.top());
        ErisInventoryView view =
                ErisInventoryView.of(
                        server,
                        player,
                        top,
                        (ErisInventory) player.getInventory(),
                        false,
                        open.legacyTitle());
        InventoryOpenEvent event = new InventoryOpenEvent(view);
        manager.dispatch(event, open.vetoed());
        if (open.vetoed()) {
            return; // ADR-028: nothing a plugin writes is applied to a mod-vetoed event
        }
        open.cancelled(event.isCancelled());
    }

    void onClose(InventoryClose close) {
        if (!manager.hasListeners(InventoryCloseEvent.class)) {
            return;
        }
        Player player = server.objects().player(close.player());
        // The close is heard while the menu is still the open one: without a container above, its
        // key tells the player's own screen from a menu of a mod.
        // A machine has no own screen: an acting one is answered by its owner's player object,
        // whose grid is not the machine's (ADR-040), so it keeps the view without one.
        String menuTypeKey =
                !close.top().isEmpty()
                        ? null
                        : close.player().machine().isPresent()
                                ? "eris:machine"
                                : close.player().openView().menuTypeKey();
        dev.brms.eris.bridge.OpenView open =
                new dev.brms.eris.bridge.OpenView(close.top(), "Container", menuTypeKey);
        manager.callEvent(
                new InventoryCloseEvent(
                        server.objects().view(player, open),
                        InventoryCloseEvent.Reason.valueOf(close.reason().name())));
    }

    void onClick(InventoryClick click) {
        if (!manager.wants(InventoryClickEvent.class, click.vetoed())) {
            return;
        }
        Player player = server.objects().player(click.player());
        ErisInventoryView view = clickView(player, click.player(), click.top());
        int raw = click.rawSlot();
        InventoryType.SlotType slotType =
                view instanceof ErisOwnView
                        ? view.getSlotType(raw)
                        : slotType(raw, view, click.top().equals(click.player().inventory()));
        ClickType type = clickType(click.click());
        if (view instanceof ErisOwnView) {
            type = outsideAsPaper(type);
        }
        InventoryAction action = action(click);
        InventoryClickEvent event = clickEvent(view, slotType, raw, type, action, click);
        manager.dispatch(event, click.vetoed());
        if (click.vetoed()) {
            return; // ADR-028: nothing a plugin writes is applied to a mod-vetoed event
        }
        click.cancelled(event.isCancelled());
    }

    /**
     * The view a click or drag happened in. The platform sends the player's inventory as the top
     * when the menu has no container: that is the player's own screen only if the open view has no
     * menu type key either; a menu of a mod without a container keeps its own slot numbers.
     */
    private ErisInventoryView clickView(
            Player player,
            dev.brms.eris.bridge.PlayerBridge of,
            dev.brms.eris.bridge.InventoryBridge above) {
        ErisInventory bottom = (ErisInventory) player.getInventory();
        boolean own = above.equals(of.inventory());
        if (own) {
            dev.brms.eris.bridge.OpenView open = of.openView();
            if (open.top().isEmpty() && open.menuTypeKey() == null) {
                return server.objects().ownView(player, of);
            }
        }
        ErisInventory top = own ? bottom : server.objects().inventory(above);
        return ErisInventoryView.of(server, player, top, bottom, own, "Container");
    }

    /**
     * A click on the result of a smithing table is a {@code SmithItemEvent} (ADR-070), and one on
     * the result of a cartography table a {@code CartographyItemEvent} (ADR-071), as on Paper; both
     * have the handler list of the plain click.
     */
    private static InventoryClickEvent clickEvent(
            ErisInventoryView view,
            InventoryType.SlotType slotType,
            int raw,
            ClickType type,
            InventoryAction action,
            InventoryClick click) {
        boolean key = click.click() == ClickKind.NUMBER_KEY;
        // As Paper: a click on the result of a grid that matches a recipe is a CraftItemEvent.
        if (raw == 0
                && view.getTopInventory() instanceof org.bukkit.inventory.CraftingInventory grid) {
            org.bukkit.inventory.Recipe recipe = grid.getRecipe();
            if (recipe != null) {
                return key
                        ? new CraftItemEvent(
                                recipe, view, slotType, raw, type, action, click.hotbarButton())
                        : new CraftItemEvent(recipe, view, slotType, raw, type, action);
            }
        }
        if (raw == 3
                && view.getTopInventory() instanceof org.bukkit.inventory.SmithingInventory table
                && table.getResult() != null) {
            return key
                    ? new SmithItemEvent(view, slotType, raw, type, action, click.hotbarButton())
                    : new SmithItemEvent(view, slotType, raw, type, action);
        }
        if (raw == 2
                && view.getTopInventory() instanceof org.bukkit.inventory.CartographyInventory map
                && hasItem(map.getResult())) {
            return key
                    ? new CartographyItemEvent(
                            view, slotType, raw, type, action, click.hotbarButton())
                    : new CartographyItemEvent(view, slotType, raw, type, action);
        }
        return key
                ? new InventoryClickEvent(view, slotType, raw, type, action, click.hotbarButton())
                : new InventoryClickEvent(view, slotType, raw, type, action);
    }

    private static boolean hasItem(ItemStack stack) {
        return stack != null && !stack.isEmpty();
    }

    private static InventoryType.SlotType slotType(int raw, ErisInventoryView view, boolean own) {
        if (raw == -999 || raw < 0) {
            return InventoryType.SlotType.OUTSIDE;
        }
        if (!own && raw < view.getTopInventory().getSize()) {
            if (view.getTopInventory() instanceof org.bukkit.inventory.CraftingInventory) {
                return raw == 0 ? InventoryType.SlotType.RESULT : InventoryType.SlotType.CRAFTING;
            }
            // As Paper: a station with a result of its own has result and crafting slots.
            if (view.getTopInventory() instanceof ResultStation station) {
                return raw == station.getSize() - 1
                        ? InventoryType.SlotType.RESULT
                        : InventoryType.SlotType.CRAFTING;
            }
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

    /** Paper names a click outside the own screen after its button, not after the window border. */
    private static ClickType outsideAsPaper(ClickType type) {
        return switch (type) {
            case WINDOW_BORDER_LEFT -> ClickType.LEFT;
            case WINDOW_BORDER_RIGHT -> ClickType.RIGHT;
            default -> type;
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

    void onDrag(dev.brms.eris.bridge.InventoryDrag drag) {
        if (!manager.wants(org.bukkit.event.inventory.InventoryDragEvent.class, drag.vetoed())) {
            return;
        }
        Player player = server.objects().player(drag.player());
        ErisInventoryView view = clickView(player, drag.player(), drag.top());
        ItemSnapshot cursor = drag.cursor();
        int size = drag.rawSlots().size();
        int itemMax =
                server.items().info(cursor.typeKey()).map(info -> info.maxStackSize()).orElse(64);
        int place =
                switch (drag.mode()) {
                    case 0 -> Math.max(1, cursor.count() / size);
                    case 1 -> 1;
                    default -> itemMax;
                };
        // Paper's HashMap: the game hands the slots over in no stable order, and plugins
        // see getRawSlots() in HashMap order.
        java.util.Map<Integer, ItemStack> placed = new java.util.HashMap<>();
        int left = cursor.count();
        for (int i = 0; i < size; i++) {
            ItemSnapshot now = drag.current().get(i);
            if (!now.isEmpty() && !server.items().similar(now, cursor)) {
                continue;
            }
            int total = Math.min(itemMax, (now.isEmpty() ? 0 : now.count()) + place);
            int added = total - (now.isEmpty() ? 0 : now.count());
            if (added <= 0 || (drag.mode() != 2 && added > left)) {
                continue;
            }
            if (drag.mode() != 2) {
                left -= added;
            }
            placed.put(drag.rawSlots().get(i), server.items().stack(cursor.withCount(total)));
        }
        ItemStack newCursor =
                left > 0 || drag.mode() == 2
                        ? server.items()
                                .stack(cursor.withCount(drag.mode() == 2 ? cursor.count() : left))
                        : null;
        var event =
                new org.bukkit.event.inventory.InventoryDragEvent(
                        view, newCursor, server.items().stack(cursor), drag.mode() == 1, placed);
        manager.dispatch(event, drag.vetoed());
        if (drag.vetoed()) {
            return; // ADR-028: nothing a plugin writes is applied to a mod-vetoed event
        }
        drag.cancelled(event.isCancelled());
    }

    void onCreative(dev.brms.eris.bridge.InventoryCreative creative) {
        if (!manager.wants(
                org.bukkit.event.inventory.InventoryCreativeEvent.class, creative.vetoed())) {
            return;
        }
        Player player = server.objects().player(creative.player());
        // As Paper: the creative packet always edits the player's own menu, whatever is open.
        ErisInventoryView view = server.objects().ownView(player, creative.player());
        int raw = creative.slot() < 0 ? InventoryView.OUTSIDE : creative.slot();
        InventoryType.SlotType type = creativeSlotType(raw);
        var event =
                new org.bukkit.event.inventory.InventoryCreativeEvent(
                        view, type, raw, server.items().stack(creative.item()));
        manager.dispatch(event, creative.vetoed());
        if (creative.vetoed()) {
            return; // ADR-028: nothing a plugin writes is applied to a mod-vetoed event
        }
        creative.cancelled(event.isCancelled());
    }

    /** The slot type Paper gives a creative packet, which differs from the view's. */
    private static InventoryType.SlotType creativeSlotType(int raw) {
        if (raw < 0) {
            return InventoryType.SlotType.OUTSIDE;
        }
        if (raw >= 36) {
            return InventoryType.SlotType.QUICKBAR;
        }
        return raw >= 5 && raw < 9
                ? InventoryType.SlotType.ARMOR
                : InventoryType.SlotType.CONTAINER;
    }

    void onDrop(ItemDrop drop) {
        if (!manager.wants(PlayerDropItemEvent.class, drop.vetoed())) {
            return;
        }
        Player player = server.objects().player(drop.player());
        Item item = server.objects().itemEntity(drop.itemEntity());
        PlayerDropItemEvent event = new PlayerDropItemEvent(player, item);
        manager.dispatch(event, drop.vetoed());
        if (drop.vetoed()) {
            return; // ADR-028: nothing a plugin writes is applied to a mod-vetoed event
        }
        drop.cancelled(event.isCancelled());
    }

    /** Hot path: nothing but the event is built until a plugin asks (ADR-039 section 9). */
    void onMoveItem(InventoryMove move) {
        if (!manager.hasListeners(InventoryMoveItemEvent.class)) {
            return;
        }
        LazyMoveEvent event = new LazyMoveEvent(placeholder(), move);
        manager.callEvent(event);
        if (event.isCancelled()) {
            move.cancelled(true);
        } else if (event.item != null
                && !server.items().snapshotOf(event.item).equals(move.item())) {
            warnReplacedMovedItem(null);
        }
    }

    void onPickupItem(InventoryPickup pickup) {
        if (!manager.hasListeners(InventoryPickupItemEvent.class)) {
            return;
        }
        InventoryPickupItemEvent event =
                new InventoryPickupItemEvent(
                        Containers.endpoint(server, pickup.inventory()),
                        server.objects().itemEntity(pickup.item()));
        manager.callEvent(event);
        if (event.isCancelled()) {
            pickup.cancelled(true);
        }
    }

    /** Stands in for the event's item field, which must not be null; never handed out. */
    private ItemStack placeholder() {
        if (placeholder == null) {
            placeholder = server.items().stack(ItemSnapshot.of("minecraft:stone", 1));
        }
        return placeholder;
    }

    /**
     * Naming the plugin walks the stack, and {@code setItem} may run for every move: after the
     * first warning only one call in 1021 walks again. The period is odd so that two plugins taking
     * turns are both named in time.
     */
    private boolean namesPlugin() {
        return replacedMovedItems.isEmpty() || ++replacements % 1021 == 0;
    }

    private void warnReplacedMovedItem(String plugin) {
        if (plugin == null && !replacedMovedItems.isEmpty()) {
            return;
        }
        String name = plugin == null ? "A plugin" : plugin;
        if (replacedMovedItems.add(name)) {
            server.getLogger()
                    .warning(
                            name
                                    + " changed the item of an InventoryMoveItemEvent, which Eris"
                                    + " does not support: the game moves its own item (ADR-039).");
        }
    }

    /**
     * The inventories are built on first use too: the API's getters read its fields, so all three
     * are overridden and the fields stay null.
     *
     * <p>The event keeps the payload, past the dispatch too if a plugin keeps the event, although
     * the payload asks handlers not to: that is what lets the three getters build late. Its values
     * stay valid; only the item is read from the game's live stack, so a {@code getItem} first
     * called after the handlers returned answers the stack as it is by then, air once used up.
     */
    private final class LazyMoveEvent extends InventoryMoveItemEvent {

        private final InventoryMove move;
        private Inventory source;
        private Inventory destination;
        private ItemStack item;

        LazyMoveEvent(ItemStack stand, InventoryMove move) {
            super(null, stand, null, move.sourceInitiated());
            this.move = move;
        }

        @Override
        public Inventory getSource() {
            if (source == null) {
                source = Containers.endpoint(server, move.source());
            }
            return source;
        }

        @Override
        public Inventory getDestination() {
            if (destination == null) {
                destination = Containers.endpoint(server, move.destination());
            }
            return destination;
        }

        @Override
        public Inventory getInitiator() {
            return move.sourceInitiated() ? getSource() : getDestination();
        }

        @Override
        public ItemStack getItem() {
            if (item == null) {
                item = server.items().stack(move.item());
            }
            return item;
        }

        @Override
        public void setItem(ItemStack replacement) {
            super.setItem(replacement); // the API's own argument check
            if (namesPlugin() && !server.items().snapshotOf(replacement).equals(move.item())) {
                warnReplacedMovedItem(CallerPlugin.name());
            }
            item = replacement.clone();
        }

        @Override
        public String getEventName() {
            return "InventoryMoveItemEvent";
        }
    }

    /**
     * The three events of a pickup, in Paper's order and with its rules (ADR-067): the attempt
     * always, the other two only when something fits, each after the previous one let it pass.
     */
    @SuppressWarnings("deprecation") // PlayerPickupItemEvent, which plugins still listen to
    void onPickup(ItemPickup pickup) {
        boolean vetoed = pickup.vetoed();
        boolean attempt = manager.wants(PlayerAttemptPickupItemEvent.class, vetoed);
        boolean playerPickup =
                pickup.fits() > 0 && manager.wants(PlayerPickupItemEvent.class, vetoed);
        boolean entityPickup =
                pickup.fits() > 0
                        && manager.wants(
                                org.bukkit.event.entity.EntityPickupItemEvent.class, vetoed);
        if (!attempt && !playerPickup && !entityPickup) {
            return;
        }
        Player player = server.objects().player(pickup.player());
        Item item = server.objects().itemEntity(pickup.itemEntity());
        ErisItems.HeldStack held = server.items().hold(pickup.itemEntity());
        boolean secondPhase = false;
        try {
            secondPhase =
                    dispatchPickup(pickup, player, item, held, attempt, playerPickup, entityPickup);
        } finally {
            if (vetoed) {
                held.drop();
            } else {
                // Paper restores the count of the ground stack once something fits.
                held.release(secondPhase ? pickup.stack().count() : -1, pickup.cancelled());
            }
        }
    }

    /** Returns whether the pickup got past the attempt with something that fits. */
    @SuppressWarnings("deprecation") // PlayerPickupItemEvent
    private boolean dispatchPickup(
            ItemPickup pickup,
            Player player,
            Item item,
            ErisItems.HeldStack held,
            boolean attempt,
            boolean playerPickup,
            boolean entityPickup) {
        boolean vetoed = pickup.vetoed();
        int remaining = pickup.remaining();
        boolean fly = true;
        // ADR-028: nothing a plugin writes is applied to a mod-vetoed event.
        if (attempt) {
            var event = new PlayerAttemptPickupItemEvent(player, item, remaining);
            manager.dispatch(event, vetoed);
            fly = event.getFlyAtPlayer();
            if (event.isCancelled()) {
                refuse(pickup, fly);
                return false;
            }
        }
        if (pickup.fits() > 0) {
            held.show(pickup.fits());
            fly = true; // Paper's second event always runs here, and its answer replaces the first
        }
        if (playerPickup) {
            var event = new PlayerPickupItemEvent(player, item, remaining);
            manager.dispatch(event, vetoed);
            fly = event.getFlyAtPlayer();
            if (event.isCancelled()) {
                refuse(pickup, fly);
                return true;
            }
        }
        if (entityPickup) {
            var event = new org.bukkit.event.entity.EntityPickupItemEvent(player, item, remaining);
            manager.dispatch(event, vetoed);
            if (event.isCancelled()) {
                refuse(pickup, false);
                return true;
            }
        }
        if (!vetoed) {
            pickup.flyAtPlayer(fly);
        }
        return pickup.fits() > 0;
    }

    private static void refuse(ItemPickup pickup, boolean fly) {
        if (!pickup.vetoed()) {
            pickup.cancelled(true);
            pickup.flyAtPlayer(fly); // after cancelled(), which resets it
        }
    }

    /**
     * {@code PlayerPickupArrowEvent}; its handler list is {@code PlayerPickupItemEvent}'s, so a
     * listener of the latter receives it too, as on Paper.
     */
    void onArrowPickup(ArrowPickup pickup) {
        if (!manager.hasListeners(PlayerPickupArrowEvent.class)) {
            return;
        }
        Player player = server.objects().player(pickup.player());
        Item item = server.objects().itemEntity(pickup.itemEntity());
        AbstractArrow arrow = server.objects().arrow(pickup.arrow());
        PendingSpawns pending = server.objects().pendingSpawns();
        pending.begin(pickup.itemEntity());
        ErisItems.HeldStack held = server.items().hold(pickup.itemEntity());
        try {
            var event = new PlayerPickupArrowEvent(player, item, arrow);
            manager.callEvent(event);
            pickup.cancelled(event.isCancelled());
        } finally {
            // Paper gives the player this very stack, so an edit of its count counts too.
            held.releaseArrow(pickup.cancelled());
            // The item entity never enters a world: whatever a plugin linked to it is undone.
            pending.finish(pickup.itemEntity(), false);
            if (item instanceof ErisEntity own) {
                own.notAdded();
            }
        }
    }

    void onHeld(HeldSlotChange change) {
        if (!manager.wants(PlayerItemHeldEvent.class, change.vetoed())) {
            return;
        }
        Player player = server.objects().player(change.player());
        PlayerItemHeldEvent event =
                new PlayerItemHeldEvent(player, change.previous(), change.next());
        manager.dispatch(event, change.vetoed());
        if (change.vetoed()) {
            return; // ADR-028: nothing a plugin writes is applied to a mod-vetoed event
        }
        change.cancelled(event.isCancelled());
    }
}
