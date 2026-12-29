// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.EnchantOffers;
import dev.brms.eris.bridge.Enchanting;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.MenuHooks;
import dev.brms.eris.bridge.MenuResult;
import dev.brms.eris.bridge.OpenView;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.TradeSelect;
import dev.brms.eris.mc1211.platform.MenuMixinSupport;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.CartographyTableMenu;
import net.minecraft.world.inventory.GrindstoneMenu;
import net.minecraft.world.inventory.LoomMenu;
import net.minecraft.world.inventory.SmithingMenu;
import net.minecraft.world.inventory.StonecutterMenu;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * The result hooks of the stations (ADR-070, track A); those of the enchanting table are in {@link
 * ErisEnchantHooks} (track E) and that of a trade selection in {@link ErisTradeHooks} (track T).
 * Only the vanilla menu classes: a mod's subclass has its own slots and keeps the chest view (P1).
 * The Mixins call through {@link MenuMixinSupport}, whose handler exists only while a plugin
 * listens.
 */
final class ErisMenuHooks implements MenuHooks, MenuMixinSupport.Handler {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<MenuResult> prepare;
    private final ActivatingHookPoint<MenuResult> prepareHook;
    private final java.util.Set<String> failures = ConcurrentHashMap.newKeySet();
    private final ErisEnchantHooks enchanting;
    private final ErisTradeHooks trading;
    private boolean closed; // guarded by this

    ErisMenuHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.prepare = new SimpleHookPoint<>("inventory.prepare", logger);
        this.prepareHook = new ActivatingHookPoint<>(prepare, this::sync);
        this.enchanting = new ErisEnchantHooks(bridge, logger);
        this.trading = new ErisTradeHooks(bridge, logger);
    }

    private synchronized void sync() {
        if (!closed) {
            MenuMixinSupport.handler(prepare.hasSubscribers() ? this : null);
        }
    }

    synchronized void close() {
        closed = true;
        MenuMixinSupport.handler(null);
        enchanting.close();
        trading.close();
    }

    @Override
    public HookPoint<EnchantOffers> enchantOffers() {
        return enchanting.offersHook();
    }

    @Override
    public HookPoint<Enchanting> enchant() {
        return enchanting.enchantHook();
    }

    @Override
    public HookPoint<TradeSelect> tradeSelect() {
        return trading.hook();
    }

    @Override
    public HookPoint<MenuResult> prepare() {
        return prepareHook;
    }

    @Override
    public void prepare(AbstractContainerMenu menu) {
        try {
            prepareImpl(menu);
        } catch (Throwable t) {
            if (failures.add(menu.getClass().getName())) {
                logger.log(
                        System.Logger.Level.WARNING,
                        "Eris station hook failed and was skipped (the game goes on): " + t);
            }
        }
    }

    private void prepareImpl(AbstractContainerMenu menu) {
        MenuResult.Kind kind = kind(menu);
        if (kind == null || !bridge.server().isSameThread()) {
            return;
        }
        Player viewer = McStations.viewer(menu);
        if (!(viewer instanceof ServerPlayer player)
                || viewer instanceof FakePlayer
                || player.containerMenu != menu) {
            return;
        }
        if (menu instanceof MenuMixinSupport.MenuVeto veto && veto.eris$vetoed()) {
            return;
        }
        // Paper's loom says nothing while the banner or the dye is missing.
        if (kind == MenuResult.Kind.LOOM
                && (menu.getSlot(0).getItem().isEmpty() || menu.getSlot(1).getItem().isEmpty())) {
            return;
        }
        int resultSlot = MenuMixinSupport.resultSlot(menu);
        String menuKey = ErisInventoryHooks.menuKey(menu);
        InventoryBridge station = ErisInventoryHooks.stationView(bridge, menu, menuKey);
        if (station == null) {
            return;
        }
        String title =
                bridge.wrap(player) instanceof McPlayer known
                        ? known.openTitleFor(menu)
                        : "Container";
        prepare.fire(
                new MenuResult(
                        bridge.wrap(player),
                        new OpenView(Optional.of(station), title, menuKey),
                        station,
                        kind,
                        resultSlot,
                        Optional.empty(),
                        false));
        if (player.containerMenu != menu) {
            return; // a handler closed the window: its items are back with the player
        }
        // A result over empty inputs would be free.
        if (emptyInputs(menu, resultSlot) && !menu.getSlot(resultSlot).getItem().isEmpty()) {
            menu.getSlot(resultSlot).set(ItemStack.EMPTY);
        }
        // The client computes a result of its own, which only a full resend is sure to replace.
        menu.sendAllDataToRemote();
    }

    private static boolean emptyInputs(AbstractContainerMenu menu, int resultSlot) {
        for (int slot = 0; slot < resultSlot; slot++) {
            if (!menu.getSlot(slot).getItem().isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private static MenuResult.Kind kind(AbstractContainerMenu menu) {
        Class<?> type = menu.getClass();
        if (type == AnvilMenu.class) {
            return MenuResult.Kind.ANVIL;
        } else if (type == SmithingMenu.class) {
            return MenuResult.Kind.SMITHING;
        } else if (type == GrindstoneMenu.class) {
            return MenuResult.Kind.GRINDSTONE;
        } else if (type == StonecutterMenu.class) {
            return MenuResult.Kind.STONECUTTER;
        } else if (type == LoomMenu.class) {
            return MenuResult.Kind.LOOM;
        } else if (type == CartographyTableMenu.class) {
            return MenuResult.Kind.CARTOGRAPHY;
        }
        return null;
    }
}
