// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.ArrowPickup;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.HeldSlotChange;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.HorseBridge;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.InventoryClick;
import dev.brms.eris.bridge.InventoryClose;
import dev.brms.eris.bridge.InventoryCreative;
import dev.brms.eris.bridge.InventoryDrag;
import dev.brms.eris.bridge.InventoryHooks;
import dev.brms.eris.bridge.InventoryMove;
import dev.brms.eris.bridge.InventoryOpen;
import dev.brms.eris.bridge.InventoryPickup;
import dev.brms.eris.bridge.ItemDrop;
import dev.brms.eris.bridge.ItemPickup;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.DropSupport;
import dev.brms.eris.mc1211.platform.InventoryMixinSupport;
import dev.brms.eris.mc1211.platform.ItemUseMixinSupport;
import dev.brms.eris.mc1211.platform.PickupMixinSupport;
import dev.brms.eris.mc1211.platform.mixin.HorseInventoryMenuAccess;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.HorseInventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Item and inventory hooks (ADR-020). Open, drop and pickup come from NeoForge events at {@code
 * LOW} priority (after mods at {@code NORMAL}); each listener exits at once when its hook has no
 * subscriber. The click and held-slot hooks are fired by Mixins through {@link #fireClick} and
 * {@link #fireHeld}, which also check {@code hasSubscribers()} first. The close hook is fired by
 * {@code ServerPlayerCloseMixin} before the menu is removed, as on Paper (ADR-069). A close inside
 * a chunk promotion is delivered after it instead, see {@link #deliverDeferredCloses}. The hopper
 * hooks of ADR-039 are {@link ErisHopperHooks}, with switches of their own. The pickup hooks of
 * ADR-067 add the Mixins of {@link PickupMixinSupport}.
 */
final class ErisInventoryHooks
        implements InventoryHooks, InventoryMixinSupport.Handler, PickupMixinSupport.ArrowHandler {

    private final ErisGameBridge bridge;
    private final MinecraftServer server;
    private final System.Logger logger;
    private final SimpleHookPoint<InventoryOpen> open;
    private final SimpleHookPoint<InventoryClose> close;
    private final SimpleHookPoint<InventoryClick> click;
    private final SimpleHookPoint<InventoryDrag> drag;
    private final SimpleHookPoint<InventoryCreative> creative;
    private final SimpleHookPoint<ItemDrop> drop;
    private final SimpleHookPoint<ItemPickup> pickup;
    private final SimpleHookPoint<HeldSlotChange> held;
    private final SimpleHookPoint<ArrowPickup> arrowPickup;
    private final ErisHopperHooks hoppers;
    private final ErisFurnaceHooks furnaces;
    private final ErisMenuHooks menus;
    private final ActivatingHookPoint<InventoryOpen> openHook;
    private final ActivatingHookPoint<InventoryClose> closeHook;
    private final ActivatingHookPoint<InventoryClick> clickHook;
    private final ActivatingHookPoint<InventoryDrag> dragHook;
    private final ActivatingHookPoint<InventoryCreative> creativeHook;
    private final ActivatingHookPoint<ItemDrop> dropHook;
    private final ActivatingHookPoint<ItemPickup> pickupHook;
    private final ActivatingHookPoint<HeldSlotChange> heldHook;
    private final ActivatingHookPoint<ArrowPickup> arrowPickupHook;
    private final Consumer<PlayerContainerEvent.Open> openListener = this::onOpen;
    private final InventoryMixinSupport.Closing closing =
            new InventoryMixinSupport.Closing() {
                @Override
                public void closing(
                        ServerPlayer player,
                        AbstractContainerMenu menu,
                        InventoryClose.Reason reason) {
                    onClose(player, menu, reason);
                }

                @Override
                public void dying(ServerPlayer player) {
                    onDying(player);
                }

                @Override
                public void atDeath(ServerPlayer player) {
                    closeAtDeath(player);
                }

                @Override
                public void removing(ServerPlayer player, Runnable close) {
                    removingMenu(player, close);
                }
            };
    private final Consumer<ItemTossEvent> tossListener = this::onToss;
    private final Consumer<ItemEntityPickupEvent.Pre> pickupListener = this::onPickup;
    private final Consumer<ServerTickEvent.Post> closeTickListener =
            event -> deliverDeferredCloses();
    private final java.util.Set<String> failures = ConcurrentHashMap.newKeySet();
    // Server thread only: closes from inside a chunk promotion, waiting for its end.
    private final Deque<DeferredClose> deferred = new ArrayDeque<>();
    // Server thread only: the players whose deferred close is being delivered.
    private final java.util.Set<ServerPlayer> delivering =
            Collections.newSetFromMap(new IdentityHashMap<>());
    // Server thread only: the players who died with a close that could not be delivered first.
    private final java.util.Set<ServerPlayer> diedWaiting =
            Collections.newSetFromMap(new IdentityHashMap<>());
    // Server thread only: the player whose menu is being closed because of the death.
    private ServerPlayer closingDead;
    // Server thread only: the dead inventories a close is being compared over.
    private final List<DeadContents> comparing = new java.util.ArrayList<>(0);
    // Server thread only: deliveries running inside one another.
    private int depth;
    private boolean leftLogged;
    // Guarded by this: which NeoForge listeners are installed.
    private boolean closeTickOn;
    private boolean openOn;
    private boolean tossOn;
    private boolean pickupOn;
    private boolean closed;

    /** Deliveries nested in deliveries; past this the rest waits for the next tick. */
    private static final int MAX_NESTING = 8;

    /** Passes over a chain of closes where nothing may be left: a logout and a server stop. */
    private static final int MAX_PASSES = 256;

    ErisInventoryHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.server = bridge.server();
        this.logger = logger;
        this.open = new SimpleHookPoint<>("inventory.open", logger);
        this.close = new SimpleHookPoint<>("inventory.close", logger);
        this.click = new SimpleHookPoint<>("inventory.click", logger);
        this.drag = new SimpleHookPoint<>("inventory.drag", logger);
        this.creative = new SimpleHookPoint<>("inventory.creative", logger);
        this.drop = new SimpleHookPoint<>("item.drop", logger);
        this.pickup = new SimpleHookPoint<>("item.pickup", logger);
        this.held = new SimpleHookPoint<>("inventory.held", logger);
        this.arrowPickup = new SimpleHookPoint<>("item.arrowPickup", logger);
        this.hoppers = new ErisHopperHooks(bridge, logger);
        this.furnaces = new ErisFurnaceHooks(bridge, logger);
        this.menus = new ErisMenuHooks(bridge, logger);
        this.openHook = new ActivatingHookPoint<>(open, this::sync);
        this.closeHook = new ActivatingHookPoint<>(close, this::sync);
        this.clickHook = new ActivatingHookPoint<>(click, this::sync);
        this.dragHook = new ActivatingHookPoint<>(drag, this::sync);
        this.creativeHook = new ActivatingHookPoint<>(creative, this::sync);
        this.dropHook = new ActivatingHookPoint<>(drop, this::sync);
        this.pickupHook = new ActivatingHookPoint<>(pickup, this::sync);
        this.heldHook = new ActivatingHookPoint<>(held, this::sync);
        this.arrowPickupHook = new ActivatingHookPoint<>(arrowPickup, this::sync);
    }

    /**
     * Installs the NeoForge listener of every hook that has a subscriber and removes the others,
     * and the Mixin handler while one of the Mixin-backed hooks has one. With no plugin listening
     * nothing of Eris is on the event bus or in the Mixins' way.
     */
    private synchronized void sync() {
        if (closed) {
            return;
        }
        openOn =
                toggle(
                        openOn,
                        open.hasSubscribers(),
                        PlayerContainerEvent.Open.class,
                        openListener);
        InventoryMixinSupport.closing(close.hasSubscribers() ? closing : null);
        // Delivers a deferred close whose task ran inside another promotion.
        closeTickOn =
                toggle(
                        closeTickOn,
                        close.hasSubscribers(),
                        ServerTickEvent.Post.class,
                        closeTickListener);
        // ADR-028: ItemTossEvent is cancellable, so a mod's cancel reaches cancel-aware plugins.
        tossOn = toggle(tossOn, drop.hasSubscribers(), ItemTossEvent.class, tossListener, true);
        DropSupport.active(tossOn);
        pickupOn =
                toggle(
                        pickupOn,
                        pickup.hasSubscribers(),
                        ItemEntityPickupEvent.Pre.class,
                        pickupListener);
        PickupMixinSupport.items(pickup.hasSubscribers());
        PickupMixinSupport.arrows(arrowPickup.hasSubscribers() ? this : null);
        boolean mixins =
                click.hasSubscribers()
                        || drag.hasSubscribers()
                        || creative.hasSubscribers()
                        || held.hasSubscribers();
        InventoryMixinSupport.handler(mixins ? this : null);
    }

    private <T extends net.neoforged.bus.api.Event> boolean toggle(
            boolean installed, boolean wanted, Class<T> type, Consumer<T> listener) {
        return toggle(installed, wanted, type, listener, false);
    }

    private <T extends net.neoforged.bus.api.Event> boolean toggle(
            boolean installed,
            boolean wanted,
            Class<T> type,
            Consumer<T> listener,
            boolean receiveCanceled) {
        if (wanted && !installed) {
            NeoForge.EVENT_BUS.addListener(EventPriority.LOW, receiveCanceled, type, listener);
        } else if (!wanted && installed) {
            NeoForge.EVENT_BUS.unregister(listener);
        }
        return wanted;
    }

    synchronized void unregister() {
        closed = true;
        hoppers.close();
        furnaces.close();
        menus.close();
        InventoryMixinSupport.handler(null);
        PickupMixinSupport.items(false);
        PickupMixinSupport.arrows(null);
        if (openOn) {
            NeoForge.EVENT_BUS.unregister(openListener);
        }
        InventoryMixinSupport.closing(null);
        deferred.clear();
        diedWaiting.clear();
        if (closeTickOn) {
            NeoForge.EVENT_BUS.unregister(closeTickListener);
        }
        if (tossOn) {
            NeoForge.EVENT_BUS.unregister(tossListener);
        }
        if (pickupOn) {
            NeoForge.EVENT_BUS.unregister(pickupListener);
        }
        openOn = closeTickOn = tossOn = pickupOn = false;
        DropSupport.active(false);
    }

    @Override
    public dev.brms.eris.bridge.MenuHooks menus() {
        return menus;
    }

    @Override
    public dev.brms.eris.bridge.FurnaceHooks furnaces() {
        return furnaces;
    }

    /** Logs the first failure of each kind and lets the game go on (fail open). */
    private void failed(String what, Throwable t) {
        if (failures.add(what)) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris inventory hook '"
                            + what
                            + "' failed and was skipped (the game goes on): "
                            + t);
        }
    }

    @Override
    public HookPoint<InventoryOpen> open() {
        return openHook;
    }

    @Override
    public HookPoint<InventoryClose> close() {
        return closeHook;
    }

    @Override
    public HookPoint<InventoryClick> click() {
        return clickHook;
    }

    @Override
    public HookPoint<InventoryDrag> drag() {
        return dragHook;
    }

    @Override
    public HookPoint<InventoryCreative> creative() {
        return creativeHook;
    }

    @Override
    public HookPoint<ItemDrop> drop() {
        return dropHook;
    }

    @Override
    public HookPoint<ItemPickup> pickup() {
        return pickupHook;
    }

    @Override
    public HookPoint<ArrowPickup> arrowPickup() {
        return arrowPickupHook;
    }

    @Override
    public HookPoint<HeldSlotChange> heldChange() {
        return heldHook;
    }

    @Override
    public HookPoint<InventoryMove> moveItem() {
        return hoppers.moveItem();
    }

    @Override
    public HookPoint<InventoryPickup> pickupItem() {
        return hoppers.pickupItem();
    }

    /** The container above the player inventory in a menu, or null for the player's own screen. */
    private InventoryBridge top(Player player, AbstractContainerMenu menu) {
        if (menu == player.inventoryMenu) {
            return null;
        }
        InventoryBridge horse = horseView(bridge, menu);
        if (horse != null) {
            return horse;
        }
        InventoryBridge owned = playerView(bridge, menu);
        if (owned != null) {
            return owned;
        }
        InventoryBridge station = stationView(bridge, menu, menuKey(menu));
        if (station != null) {
            return station;
        }
        for (var slot : menu.slots) {
            Container container = slot.container;
            if (!(container instanceof Inventory)) {
                return McInventory.wrap(bridge, container, menuKey(menu));
            }
        }
        return null;
    }

    /**
     * The inventory view of the horse whose screen this menu is, or null for any other menu
     * (ADR-057 section 8). The exact class: a mod's own horse menu has its own slots.
     */
    static InventoryBridge horseView(ErisGameBridge bridge, AbstractContainerMenu menu) {
        if (menu.getClass() != HorseInventoryMenu.class) {
            return null;
        }
        return bridge.entity(((HorseInventoryMenuAccess) menu).eris$horse())
                .horse()
                .map(HorseBridge::inventory)
                .orElse(null);
    }

    /** The input and result slots of a vanilla station as one inventory, or null. */
    static InventoryBridge stationView(
            ErisGameBridge bridge, AbstractContainerMenu menu, String menuKey) {
        MenuTopContainer top = MenuTopContainer.of(menu);
        return top == null ? null : McInventory.ofStation(bridge, top, menuKey);
    }

    /** The other player's inventory on top of a plugin-opened menu, or null for any other menu. */
    static InventoryBridge playerView(ErisGameBridge bridge, AbstractContainerMenu menu) {
        if (!(menu instanceof PlayerInventoryMenu owned)
                || !(owned.target().player
                        instanceof net.minecraft.server.level.ServerPlayer player)) {
            return null;
        }
        return bridge.ownerPlayer(player).inventory();
    }

    static String menuKey(AbstractContainerMenu menu) {
        try {
            var key = net.minecraft.core.registries.BuiltInRegistries.MENU.getKey(menu.getType());
            return key == null ? null : key.toString();
        } catch (UnsupportedOperationException unnamed) {
            return null;
        }
    }

    private boolean onServerThread(Object event) {
        return server.isSameThread();
    }

    // The menu whose open event is running, if any. Server thread only.
    private AbstractContainerMenu opening;

    /**
     * Closes the window of a player a plugin is about to teleport, not the own screen. A window
     * whose open event is running stays: Paper asks before the window is open, so a teleport in
     * that handler closes nothing there. A menu that throws is left closed, and the teleport goes
     * on.
     */
    void closeForTeleport(ServerPlayer player) {
        if (!player.hasContainerOpen() || player.containerMenu == opening) {
            return;
        }
        try {
            InventoryMixinSupport.closeAs(
                    player, InventoryClose.Reason.TELEPORT, player::closeContainer);
        } catch (Throwable t) {
            player.containerMenu = player.inventoryMenu;
            failed("closeForTeleport", t);
        }
    }

    private void onOpen(PlayerContainerEvent.Open event) {
        try {
            onOpenImpl(event);
        } catch (Throwable t) {
            failed("onOpen", t);
        }
    }

    private void onOpenImpl(PlayerContainerEvent.Open event) {
        if (!open.hasSubscribers()
                || !(event.getEntity() instanceof ServerPlayer player)
                || !onServerThread(event)) {
            return;
        }
        // An earlier close is heard first. Its handler may have opened something else.
        if (deliverDeferredCloses() && player.containerMenu != event.getContainer()) {
            return;
        }
        InventoryBridge top = top(player, event.getContainer());
        if (top == null) {
            return;
        }
        String title =
                bridge.wrap(player) instanceof McPlayer known
                        ? known.openTitleFor(event.getContainer())
                        : "Container";
        InventoryOpen payload = new InventoryOpen(bridge.wrap(player), top, title);
        AbstractContainerMenu outer = opening;
        opening = event.getContainer();
        try {
            PromotionGuard.fire(open, payload);
        } finally {
            opening = outer;
        }
        // Not when the handler closed the window itself: that would close the own screen too.
        if (payload.cancelled() && player.hasContainerOpen()) {
            InventoryMixinSupport.closeAs(
                    player, InventoryClose.Reason.PLUGIN, player::closeContainer);
        }
    }

    /**
     * Closes an open menu of a player who is logging out, while a plugin listens for the close.
     * NeoForge closes it from {@code Player#remove}, after the save, so whatever a handler moved
     * then was lost or duplicated; Paper closes it first. Without a subscriber NeoForge's order
     * stands. A menu that throws is left closed, so that the removal does not run it again.
     */
    void closeBeforeLogout(ServerPlayer player) {
        // Before the save: what an earlier close handler moves must be saved too.
        drainDeferredCloses(player);
        if (!close.hasSubscribers() || !player.hasContainerOpen()) {
            return;
        }
        try {
            InventoryMixinSupport.closeAs(
                    player, InventoryClose.Reason.DISCONNECT, player::doCloseContainer);
        } catch (Throwable t) {
            player.containerMenu = player.inventoryMenu;
            failed("closeBeforeLogout", t);
        }
    }

    /**
     * Closes the menu a player dies with, while a plugin listens for the close: at the end of the
     * death, after {@code PlayerDeathEvent} and the drops, as on Paper. Left open, it closes at the
     * respawn or the quit, and what a handler then gives the player is lost with the dead
     * inventory. Paper discards that here too; in Eris what the handler took out of the window
     * falls, see {@link #fireOverTheDead}. Inside a chunk promotion the close is deferred like any
     * other.
     */
    private void closeAtDeath(ServerPlayer player) {
        if (!close.hasSubscribers()
                || !server.isSameThread()
                || player instanceof FakePlayer
                || !player.hasContainerOpen()) {
            return;
        }
        ServerPlayer outer = closingDead;
        closingDead = player;
        try {
            InventoryMixinSupport.closeAs(
                    player, InventoryClose.Reason.DEATH, player::closeContainer);
        } catch (Throwable t) {
            // Not run again by the respawn or the quit.
            player.containerMenu = player.inventoryMenu;
            failed("closeAtDeath", t);
        } finally {
            closingDead = outer;
        }
    }

    /**
     * A menu's removal may write into the inventory, a copy of the held stack for one. After the
     * drops that stack belongs to the dead inventory, so the comparison of {@link #fireOverTheDead}
     * must not take it for the handler's, also when a handler causes the removal.
     */
    private void removingMenu(ServerPlayer player, Runnable removal) {
        if (comparing.isEmpty() || !server.isSameThread()) {
            removal.run();
            return;
        }
        ItemStack[] before = contents(player.getInventory());
        List<DeadContents> heard =
                comparing.stream().filter(each -> each.player() == player).toList();
        List<WindowContents> windows =
                heard.stream().map(each -> windowOf(player, each.menu())).toList();
        try {
            removal.run();
        } finally {
            Inventory inventory = player.getInventory();
            for (int slot = 0; slot < before.length; slot++) {
                ItemStack now = inventory.getItem(slot);
                if (!ItemStack.matches(before[slot], now)) {
                    for (DeadContents each : heard) {
                        each.slots()[slot] = now.copy();
                    }
                }
            }
            // What the removal itself takes from the window (a grid, the cursor) is no handler's.
            for (int i = 0; i < heard.size(); i++) {
                DeadContents each = heard.get(i);
                each.window().shift(windows.get(i), windowOf(player, each.menu()));
            }
        }
    }

    /** Unreadable, so that nothing falls, when a mod's slot throws while it is read. */
    private WindowContents windowOf(ServerPlayer player, AbstractContainerMenu menu) {
        try {
            return WindowContents.of(player, menu);
        } catch (Throwable t) {
            failed("windowContents", t);
            return WindowContents.unreadable();
        }
    }

    private static ItemStack[] contents(Inventory inventory) {
        ItemStack[] slots = new ItemStack[inventory.getContainerSize()];
        for (int slot = 0; slot < slots.length; slot++) {
            slots[slot] = inventory.getItem(slot).copy();
        }
        return slots;
    }

    /** The death leaves the inventory with the game rule and for a spectator. */
    private static boolean keepsInventory(ServerPlayer player) {
        return player.isSpectator()
                || player.level().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY);
    }

    private void onClose(
            ServerPlayer player, AbstractContainerMenu menu, InventoryClose.Reason reason) {
        try {
            if (!close.hasSubscribers()
                    || !server.isSameThread()
                    // A close from inside a deferred delivery, with nothing else open.
                    || menu == player.inventoryMenu && delivering.contains(player)) {
                return;
            }
            if (PromotionGuard.active()) {
                // Close cannot be refused and plugin GUIs save on it: later, never dropped.
                deferred.add(new DeferredClose(player, menu, closeOf(player, menu, reason)));
                // Killed earlier in this promotion: the game has taken the drops already.
                if (player.isDeadOrDying()) {
                    diedWaiting.add(player);
                }
                // Not execute, which runs a task at once on the server thread. A close caused by a
                // delivery waits for the next tick instead, or a chain of them would hold this one.
                if (depth == 0) {
                    server.tell(new TickTask(server.getTickCount(), this::deliverDeferredCloses));
                }
                return;
            }
            // Built while the menu is whole. An earlier close is heard first; should its handler
            // open a menu, that removes this one and the Mixin closes the new one.
            InventoryClose closed = closeOf(player, menu, reason);
            deliverDeferredCloses();
            if (closingDead == player && !keepsInventory(player)) {
                fireOverTheDead(player, menu, closed);
            } else {
                close.fire(closed);
            }
        } catch (Throwable t) {
            failed("onClose", t);
        }
    }

    private InventoryClose closeOf(
            ServerPlayer player, AbstractContainerMenu menu, InventoryClose.Reason reason) {
        return new InventoryClose(
                bridge.wrap(player), Optional.ofNullable(top(player, menu)), reason);
    }

    private void onDying(ServerPlayer player) {
        try {
            if (deferred.isEmpty() || !server.isSameThread()) {
                return;
            }
            deliver(player);
            // Inside a promotion, or a chain longer than one pass: heard after the death.
            if (waits(player)) {
                diedWaiting.add(player);
            }
        } catch (Throwable t) {
            failed("onDying", t);
        }
    }

    /**
     * Delivers, in order, the closes that happened inside a chunk promotion, unless one is running.
     * Also called before a later close or open. The closed menu has been removed by then: a
     * container keeps its contents, what a crafting grid or station held is back with the player.
     *
     * <p>One pass: a close that a handler causes meanwhile waits for the next call, at the latest
     * the next tick, so a handler that causes one each time cannot hold the server.
     *
     * @return whether any was delivered
     */
    boolean deliverDeferredCloses() {
        return deliver(null);
    }

    /**
     * As {@link #deliverDeferredCloses}, but pass after pass until none of {@code player}'s waits,
     * or none at all for null: before a logout's save and before the plugins are disabled, after
     * which nothing could be delivered. A chain without end is cut after {@link #MAX_PASSES}.
     */
    void drainDeferredCloses(ServerPlayer player) {
        for (int pass = 0; pass < MAX_PASSES; pass++) {
            if (!deliver(player)) {
                break;
            }
        }
        // Also at the nesting limit, where no pass runs at all.
        if (waits(player) && !PromotionGuard.active() && !leftLogged) {
            leftLogged = true;
            logger.log(
                    System.Logger.Level.WARNING,
                    "InventoryCloseEvent handlers keep causing further closes; what they give the"
                            + " player after this point may be lost.");
        }
    }

    private boolean waits(ServerPlayer player) {
        for (DeferredClose close : deferred) {
            if (player == null || close.player() == player) {
                return true;
            }
        }
        return false;
    }

    /** The first waiting close of {@code player}, or of anyone for null, removed from the queue. */
    private DeferredClose take(ServerPlayer player) {
        for (var each = deferred.iterator(); each.hasNext(); ) {
            DeferredClose next = each.next();
            if (player == null || next.player() == player) {
                each.remove();
                return next;
            }
        }
        return null;
    }

    /** One pass over what waits now, of {@code only} or of everyone for null. */
    private boolean deliver(ServerPlayer only) {
        if (deferred.isEmpty()
                || depth >= MAX_NESTING
                || !server.isSameThread()
                || PromotionGuard.active()) {
            return false;
        }
        boolean any = false;
        DeferredClose next;
        for (int left = deferred.size(); left > 0 && (next = take(only)) != null; left--) {
            ServerPlayer player = next.player();
            boolean outer = delivering.add(player);
            depth++;
            try {
                fireDeferred(player, next.menu(), next.close());
                any = true;
            } finally {
                depth--;
                if (outer) {
                    delivering.remove(player);
                }
                if (!diedWaiting.isEmpty() && !waits(player)) {
                    diedWaiting.remove(player);
                }
            }
        }
        return any;
    }

    /** Fires a deferred close, over the dead inventory if the player died before hearing it. */
    private void fireDeferred(
            ServerPlayer player, AbstractContainerMenu menu, InventoryClose closed) {
        if (diedWaiting.contains(player) && player.isDeadOrDying() && !keepsInventory(player)) {
            fireOverTheDead(player, menu, closed);
        } else {
            close.fire(closed);
        }
    }

    /**
     * Fires a close heard after the drops were taken. What the handler moves from the window or the
     * cursor to the dead inventory is dropped where the player lies: it would be lost at the
     * respawn. No more falls than left the window, so a handler that writes back an inventory it
     * saved copies nothing. Everything else it adds is discarded, as on Paper.
     */
    private void fireOverTheDead(
            ServerPlayer player, AbstractContainerMenu menu, InventoryClose closed) {
        DeadContents before =
                new DeadContents(
                        player, menu, contents(player.getInventory()), windowOf(player, menu));
        comparing.add(before);
        try {
            close.fire(closed);
        } finally {
            comparing.remove(comparing.size() - 1);
        }
        WindowContents left = before.window().minus(windowOf(player, menu));
        Inventory inventory = player.getInventory();
        for (int slot = 0; slot < before.slots().length; slot++) {
            ItemStack had = before.slots()[slot];
            ItemStack now = inventory.getItem(slot);
            boolean same = ItemStack.isSameItemSameComponents(now, had);
            int added = same ? now.getCount() - had.getCount() : now.getCount();
            if (now.isEmpty() || added <= 0) {
                continue;
            }
            int falling = left.take(now, added);
            if (falling > 0) {
                // Not Player#drop: its ItemTossEvent may be cancelled, which hands the stack back.
                ItemUseMixinSupport.dropUnasked(player, now.split(falling));
            }
        }
    }

    /** What a dead inventory and the window held before a close. */
    private record DeadContents(
            ServerPlayer player,
            AbstractContainerMenu menu,
            ItemStack[] slots,
            WindowContents window) {}

    /** Holds the player strongly: the bridge object does not, and it may leave before this. */
    private record DeferredClose(
            ServerPlayer player, AbstractContainerMenu menu, InventoryClose close) {}

    private void onToss(ItemTossEvent event) {
        try {
            onTossImpl(event);
        } catch (Throwable t) {
            failed("onToss", t);
        }
    }

    private void onTossImpl(ItemTossEvent event) {
        boolean mod = event.isCanceled();
        if (mod ? !drop.wantsCancelled() : !drop.hasSubscribers()) {
            return;
        }
        if (!(event.getPlayer() instanceof ServerPlayer player) || !onServerThread(event)) {
            return;
        }
        ItemEntity item = event.getEntity();
        ItemDrop payload =
                new ItemDrop(
                        bridge.wrap(player),
                        bridge.entity(item),
                        bridge.itemCodec().snapshot(item.getItem()),
                        mod);
        PromotionGuard.fire(drop, payload);
        if (!mod && payload.cancelled()) {
            event.setCanceled(true);
            // The stack goes back to the player whoever cancels last, so the bit does not depend
            // on the veto switch (ADR-031 question 3); the cancel itself does.
            FinalVerdicts.record(
                    event,
                    VetoSettings.inventory
                            ? FinalVerdicts.CANCEL | FinalVerdicts.RETURN_STACK
                            : FinalVerdicts.RETURN_STACK);
        }
    }

    private void onPickup(ItemEntityPickupEvent.Pre event) {
        try {
            onPickupImpl(event);
        } catch (Throwable t) {
            failed("onPickup", t);
        }
    }

    private void onPickupImpl(ItemEntityPickupEvent.Pre event) {
        ItemEntity item = event.getItemEntity();
        PickupMixinSupport.Touch touch = (PickupMixinSupport.Touch) item;
        boolean ownTouch = (touch.eris$touch() & PickupMixinSupport.TOUCHING) != 0;
        if (ownTouch) {
            touch.eris$touch(0);
        }
        // ADR-028 row 18: Pre is a Result-style event (not cancellable). A pickup the game or a mod
        // already refused (setCanPickup(FALSE)) is NOT relayed, not even to cancel-aware plugins:
        // it is retried every tick for every item in range, and Paper does not fire its pickup
        // events for a refused pickup either. TRUE (force) and DEFAULT still reach plugins, and a
        // plugin cancel on them stays a setCanPickup(FALSE) that a LOWEST mod may undo.
        if (event.canPickup() == TriState.FALSE || !pickup.hasSubscribers()) {
            return;
        }
        if (!(event.getPlayer() instanceof ServerPlayer player) || !onServerThread(event)) {
            return;
        }
        ItemStack stack = item.getItem();
        // ADR-067: NeoForge posts Pre before the game tests the pickup delay, Paper fires nothing
        // during it. Only the game's own touch is held to the delay: a forced pickup ignores it,
        // and a mod that posts Pre itself (a magnet) may take the item whatever the delay says.
        if (stack.isEmpty()
                || ownTouch && event.canPickup() != TriState.TRUE && item.hasPickUpDelay()) {
            return;
        }
        int count = stack.getCount();
        ItemPickup payload =
                new ItemPickup(
                        bridge.wrap(player),
                        bridge.entity(item),
                        bridge.itemCodec().snapshot(stack),
                        PickupMixinSupport.room(player, stack),
                        false);
        pickup.fire(payload);
        // An equal stack set on the entity changes nothing: the game's own object goes back, so
        // that nobody who read it before the event is left holding a copy.
        if (item.getItem() != stack && ItemStack.matches(item.getItem(), stack)) {
            item.setItem(stack);
        }
        int flags = item.getItem() == stack ? 0 : PickupMixinSupport.REPLACED;
        if (payload.cancelled()) {
            deny(event);
            if (payload.flyAtPlayer() && !item.isRemoved()) {
                player.take(item, count);
            }
        } else if (!ownTouch && flags == PickupMixinSupport.REPLACED) {
            // A mod that posts Pre itself may have read the stack before (Advanced Peripherals'
            // glasses do) and would take the old one while the new one stays: a duplicate. Its
            // pickup is denied; the game's own touch then gives the new stack.
            deny(event);
        } else if (!payload.flyAtPlayer()) {
            flags |= PickupMixinSupport.NO_FLY;
        }
        if (ownTouch) {
            touch.eris$touch(flags);
        }
    }

    private static void deny(ItemEntityPickupEvent.Pre event) {
        event.setCanPickup(TriState.FALSE);
        if (VetoSettings.inventory) {
            FinalVerdicts.record(event, FinalVerdicts.DENY_PICKUP);
        }
    }

    /** Called by the arrow Mixin once the projectile may be touched; false refuses the pickup. */
    @Override
    public boolean pickingUp(Player player, AbstractArrow arrow, ItemStack stack) {
        try {
            return pickingUpImpl(player, arrow, stack);
        } catch (Throwable t) {
            failed("arrowPickup", t);
            return true;
        }
    }

    private boolean pickingUpImpl(Player player, AbstractArrow arrow, ItemStack stack) {
        if (!arrowPickup.hasSubscribers()
                || !(player instanceof ServerPlayer serverPlayer)
                || player instanceof FakePlayer
                || !server.isSameThread()
                || stack.isEmpty()
                || PickupMixinSupport.room(player, stack) == 0) {
            return true;
        }
        // Paper's event shows an item entity with the stack, which is never added to the world.
        ItemEntity shown =
                new ItemEntity(
                        arrow.level(), arrow.getX(), arrow.getY(), arrow.getZ(), stack, 0, 0, 0);
        EntityBridge made = bridge.entity(shown);
        McEntity wrapper = (McEntity) made;
        wrapper.hold(shown);
        try {
            ArrowPickup payload =
                    new ArrowPickup(bridge.wrap(serverPlayer), bridge.entity(arrow), made);
            arrowPickup.fire(payload);
            if (payload.cancelled()) {
                return false;
            }
            if (shown.getItem() != stack) {
                ((PickupMixinSupport.ArrowTouch) arrow).eris$replacement(shown.getItem());
            }
            return true;
        } finally {
            wrapper.release();
        }
    }

    /** Called by the click Mixin; returns true when a plugin cancelled the click. */
    @Override
    public boolean click(
            ServerPlayer player,
            AbstractContainerMenu menu,
            int slot,
            int button,
            net.minecraft.world.inventory.ClickType type) {
        try {
            return clickImpl(player, menu, slot, button, type);
        } catch (Throwable t) {
            failed("click", t);
            return false;
        }
    }

    private boolean clickImpl(
            ServerPlayer player,
            AbstractContainerMenu menu,
            int slot,
            int button,
            net.minecraft.world.inventory.ClickType type) {
        if (!click.hasSubscribers() || !server.isSameThread()) {
            return false;
        }
        InventoryBridge top = top(player, menu);
        if (top == null) {
            top = bridge.wrap(player).inventory();
        }
        ItemStack clicked =
                slot >= 0 && slot < menu.slots.size()
                        ? menu.slots.get(slot).getItem()
                        : ItemStack.EMPTY;
        InventoryClick payload =
                new InventoryClick(
                        bridge.wrap(player),
                        top,
                        slot,
                        kind(type, button, slot),
                        type == net.minecraft.world.inventory.ClickType.SWAP ? button : -1,
                        bridge.itemCodec().snapshot(menu.getCarried()),
                        bridge.itemCodec().snapshot(clicked));
        click.fire(payload);
        return payload.cancelled();
    }

    private static dev.brms.eris.bridge.ClickKind kind(
            net.minecraft.world.inventory.ClickType type, int button, int slot) {
        return switch (type) {
            case PICKUP ->
                    slot == -999
                            ? (button == 0
                                    ? dev.brms.eris.bridge.ClickKind.WINDOW_BORDER_LEFT
                                    : dev.brms.eris.bridge.ClickKind.WINDOW_BORDER_RIGHT)
                            : (button == 0
                                    ? dev.brms.eris.bridge.ClickKind.LEFT
                                    : dev.brms.eris.bridge.ClickKind.RIGHT);
            case QUICK_MOVE ->
                    button == 0
                            ? dev.brms.eris.bridge.ClickKind.SHIFT_LEFT
                            : dev.brms.eris.bridge.ClickKind.SHIFT_RIGHT;
            case SWAP ->
                    button == 40
                            ? dev.brms.eris.bridge.ClickKind.SWAP_OFFHAND
                            : dev.brms.eris.bridge.ClickKind.NUMBER_KEY;
            case CLONE -> dev.brms.eris.bridge.ClickKind.MIDDLE;
            case THROW ->
                    button == 0
                            ? dev.brms.eris.bridge.ClickKind.DROP
                            : dev.brms.eris.bridge.ClickKind.CONTROL_DROP;
            case QUICK_CRAFT -> dev.brms.eris.bridge.ClickKind.DRAG;
            case PICKUP_ALL -> dev.brms.eris.bridge.ClickKind.DOUBLE_CLICK;
        };
    }

    /** Called by the held-slot Mixin; returns true when a plugin cancelled the change. */
    @Override
    public boolean held(ServerPlayer player, int next) {
        try {
            if (!held.hasSubscribers()) {
                return false;
            }
            HeldSlotChange payload =
                    new HeldSlotChange(bridge.wrap(player), player.getInventory().selected, next);
            held.fire(payload);
            return payload.cancelled();
        } catch (Throwable t) {
            failed("held", t);
            return false;
        }
    }

    @Override
    public boolean drag(
            ServerPlayer player,
            AbstractContainerMenu menu,
            List<net.minecraft.world.inventory.Slot> slots,
            int dragType) {
        try {
            if (!server.isSameThread()) {
                return false;
            }
            if (slots.size() == 1) {
                // The game turns a one-slot drag into a plain pick-up or place click on that slot
                // without going through `clicked` again, so report it as the click it is.
                if (!click.hasSubscribers()) {
                    return false;
                }
                return clickImpl(
                        player,
                        menu,
                        slots.get(0).index,
                        dragType,
                        net.minecraft.world.inventory.ClickType.PICKUP);
            }
            if (!drag.hasSubscribers()) {
                return false;
            }
            InventoryBridge top = top(player, menu);
            if (top == null) {
                top = bridge.wrap(player).inventory();
            }
            List<Integer> raw = new java.util.ArrayList<>();
            List<dev.brms.eris.bridge.ItemSnapshot> current = new java.util.ArrayList<>();
            for (net.minecraft.world.inventory.Slot slot : slots) {
                raw.add(slot.index);
                current.add(bridge.itemCodec().snapshot(slot.getItem()));
            }
            InventoryDrag payload =
                    new InventoryDrag(
                            bridge.wrap(player),
                            top,
                            raw,
                            current,
                            bridge.itemCodec().snapshot(menu.getCarried()),
                            dragType);
            drag.fire(payload);
            return payload.cancelled();
        } catch (Throwable t) {
            failed("drag", t);
            return false;
        }
    }

    @Override
    public boolean creative(ServerPlayer player, int slot, ItemStack stack) {
        try {
            if (!creative.hasSubscribers() || !server.isSameThread()) {
                return false;
            }
            InventoryCreative payload =
                    new InventoryCreative(
                            bridge.wrap(player), slot, bridge.itemCodec().snapshot(stack));
            creative.fire(payload);
            return payload.cancelled();
        } catch (Throwable t) {
            failed("creative", t);
            return false;
        }
    }
}
