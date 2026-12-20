// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.HeldSlotChange;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.InventoryClick;
import dev.brms.eris.bridge.InventoryClose;
import dev.brms.eris.bridge.InventoryHooks;
import dev.brms.eris.bridge.InventoryOpen;
import dev.brms.eris.bridge.ItemDrop;
import dev.brms.eris.bridge.ItemPickup;
import dev.brms.eris.bridge.SimpleHookPoint;
import java.util.Optional;
import java.util.function.Consumer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;

/**
 * Item and inventory hooks (ADR-020). Open, close, drop and pickup come from NeoForge events at
 * {@code LOW} priority (after mods at {@code NORMAL}); each listener exits at once when its hook
 * has no subscriber. The click and held-slot hooks are fired by Mixins through {@link #fireClick}
 * and {@link #fireHeld}, which also check {@code hasSubscribers()} first.
 */
final class ErisInventoryHooks
        implements InventoryHooks, dev.brms.eris.mc1211.platform.InventoryMixinSupport.Handler {

    private final ErisGameBridge bridge;
    private final MinecraftServer server;
    private final SimpleHookPoint<InventoryOpen> open;
    private final SimpleHookPoint<InventoryClose> close;
    private final SimpleHookPoint<InventoryClick> click;
    private final SimpleHookPoint<ItemDrop> drop;
    private final SimpleHookPoint<ItemPickup> pickup;
    private final SimpleHookPoint<HeldSlotChange> held;
    private final Consumer<PlayerContainerEvent.Open> openListener = this::onOpen;
    private final Consumer<PlayerContainerEvent.Close> closeListener = this::onClose;
    private final Consumer<ItemTossEvent> tossListener = this::onToss;
    private final Consumer<ItemEntityPickupEvent.Pre> pickupListener = this::onPickup;

    ErisInventoryHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.server = bridge.server();
        this.open = new SimpleHookPoint<>("inventory.open", logger);
        this.close = new SimpleHookPoint<>("inventory.close", logger);
        this.click = new SimpleHookPoint<>("inventory.click", logger);
        this.drop = new SimpleHookPoint<>("item.drop", logger);
        this.pickup = new SimpleHookPoint<>("item.pickup", logger);
        this.held = new SimpleHookPoint<>("inventory.held", logger);
        dev.brms.eris.mc1211.platform.InventoryMixinSupport.handler(this);
        NeoForge.EVENT_BUS.addListener(
                EventPriority.LOW, false, PlayerContainerEvent.Open.class, openListener);
        NeoForge.EVENT_BUS.addListener(
                EventPriority.LOW, false, PlayerContainerEvent.Close.class, closeListener);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOW, false, ItemTossEvent.class, tossListener);
        NeoForge.EVENT_BUS.addListener(
                EventPriority.LOW, false, ItemEntityPickupEvent.Pre.class, pickupListener);
    }

    void unregister() {
        dev.brms.eris.mc1211.platform.InventoryMixinSupport.handler(null);
        NeoForge.EVENT_BUS.unregister(openListener);
        NeoForge.EVENT_BUS.unregister(closeListener);
        NeoForge.EVENT_BUS.unregister(tossListener);
        NeoForge.EVENT_BUS.unregister(pickupListener);
    }

    @Override
    public HookPoint<InventoryOpen> open() {
        return open;
    }

    @Override
    public HookPoint<InventoryClose> close() {
        return close;
    }

    @Override
    public HookPoint<InventoryClick> click() {
        return click;
    }

    @Override
    public HookPoint<ItemDrop> drop() {
        return drop;
    }

    @Override
    public HookPoint<ItemPickup> pickup() {
        return pickup;
    }

    @Override
    public HookPoint<HeldSlotChange> heldChange() {
        return held;
    }

    /** The container above the player inventory in a menu, or null for the player's own screen. */
    private InventoryBridge top(Player player, AbstractContainerMenu menu) {
        if (menu == player.inventoryMenu) {
            return null;
        }
        for (var slot : menu.slots) {
            Container container = slot.container;
            if (!(container instanceof Inventory)) {
                return McInventory.wrap(bridge, container, menuKey(menu));
            }
        }
        return null;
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

    private void onOpen(PlayerContainerEvent.Open event) {
        if (!open.hasSubscribers()
                || !(event.getEntity() instanceof ServerPlayer player)
                || !onServerThread(event)) {
            return;
        }
        InventoryBridge top = top(player, event.getContainer());
        if (top == null) {
            return;
        }
        String title = bridge.wrap(player).openTitleFor(event.getContainer());
        InventoryOpen payload = new InventoryOpen(bridge.wrap(player), top, title);
        open.fire(payload);
        if (payload.cancelled()) {
            player.closeContainer();
        }
    }

    private void onClose(PlayerContainerEvent.Close event) {
        if (!close.hasSubscribers()
                || !(event.getEntity() instanceof ServerPlayer player)
                || !onServerThread(event)) {
            return;
        }
        InventoryBridge top = top(player, event.getContainer());
        close.fire(new InventoryClose(bridge.wrap(player), Optional.ofNullable(top)));
    }

    private void onToss(ItemTossEvent event) {
        if (!drop.hasSubscribers()
                || !(event.getPlayer() instanceof ServerPlayer player)
                || !onServerThread(event)) {
            return;
        }
        ItemEntity item = event.getEntity();
        ItemDrop payload =
                new ItemDrop(
                        bridge.wrap(player),
                        bridge.entity(item),
                        bridge.itemCodec().snapshot(item.getItem()));
        drop.fire(payload);
        if (payload.cancelled()) {
            event.setCanceled(true);
        }
    }

    private void onPickup(ItemEntityPickupEvent.Pre event) {
        if (!pickup.hasSubscribers()
                || !(event.getPlayer() instanceof ServerPlayer player)
                || !onServerThread(event)) {
            return;
        }
        ItemEntity item = event.getItemEntity();
        ItemPickup payload =
                new ItemPickup(
                        bridge.wrap(player),
                        bridge.entity(item),
                        bridge.itemCodec().snapshot(item.getItem()));
        pickup.fire(payload);
        if (payload.cancelled()) {
            event.setCanPickup(TriState.FALSE);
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
        if (!click.hasSubscribers() || !server.isSameThread()) {
            return false;
        }
        InventoryBridge top = top(player, menu);
        if (top == null) {
            top = bridge.wrap(player).inventory();
        }
        net.minecraft.world.item.ItemStack clicked =
                slot >= 0 && slot < menu.slots.size()
                        ? menu.slots.get(slot).getItem()
                        : net.minecraft.world.item.ItemStack.EMPTY;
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
        if (!held.hasSubscribers()) {
            return false;
        }
        HeldSlotChange payload =
                new HeldSlotChange(bridge.wrap(player), player.getInventory().selected, next);
        held.fire(payload);
        return payload.cancelled();
    }
}
