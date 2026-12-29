// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.OpenView;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.TradeSelect;
import dev.brms.eris.mc1211.platform.MenuMixinSupport;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.inventory.MerchantMenu;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * The hook of a trade selection (ADR-070, track T). Only the vanilla menu class: a mod's subclass
 * has its own slots and keeps the chest view. A handler runs plugin code between the game's checks
 * and the move of the payment, so they are made again after it: moving items into a window that is
 * not the player's current one would lose them.
 */
final class ErisTradeHooks implements MenuMixinSupport.TradeHandler {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<TradeSelect> select;
    private final ActivatingHookPoint<TradeSelect> selectHook;
    private final AtomicBoolean failed = new AtomicBoolean();
    private boolean asking; // server thread
    private boolean closed; // guarded by this

    ErisTradeHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.select = new SimpleHookPoint<>("inventory.tradeSelect", logger);
        this.selectHook = new ActivatingHookPoint<>(select, this::sync);
    }

    private synchronized void sync() {
        if (!closed) {
            MenuMixinSupport.trade(select.hasSubscribers() ? this : null);
        }
    }

    synchronized void close() {
        closed = true;
        MenuMixinSupport.trade(null);
    }

    HookPoint<TradeSelect> hook() {
        return selectHook;
    }

    @Override
    public boolean allows(ServerPlayer player, MerchantMenu menu, int index) {
        // A selection made from inside the event is not asked about again (ADR-070, rule 6).
        if (asking
                || menu.getClass() != MerchantMenu.class
                || !bridge.server().isSameThread()
                || player instanceof FakePlayer
                || player.containerMenu != menu) {
            return true;
        }
        Entity trader = menu.trader instanceof Entity entity ? entity : null;
        boolean wasRemoved = trader != null && trader.isRemoved();
        boolean cancelled = false;
        asking = true;
        try {
            cancelled = fire(player, menu, index);
        } catch (Throwable t) {
            if (failed.compareAndSet(false, true)) {
                logger.log(
                        System.Logger.Level.WARNING,
                        "Eris trade select hook failed and was skipped (the game goes on): " + t);
            }
        } finally {
            asking = false;
        }
        boolean allowed =
                !cancelled
                        && player.containerMenu == menu
                        && menu.stillValid(player)
                        && player.isAlive()
                        && !player.hasDisconnected()
                        && (trader == null || wasRemoved || !trader.isRemoved());
        if (!allowed) {
            // The client has already moved the payment on its side.
            player.containerMenu.sendAllDataToRemote();
        }
        return allowed;
    }

    /** True when a plugin cancelled. */
    private boolean fire(ServerPlayer player, MerchantMenu menu, int index) {
        String menuKey = ErisInventoryHooks.menuKey(menu);
        InventoryBridge top = ErisInventoryHooks.stationView(bridge, menu, menuKey);
        if (top == null) {
            return false;
        }
        String title =
                bridge.wrap(player) instanceof McPlayer known
                        ? known.openTitleFor(menu)
                        : "Container";
        TradeSelect payload =
                new TradeSelect(
                        bridge.wrap(player), new OpenView(Optional.of(top), title, menuKey), index);
        select.fire(payload);
        return payload.cancelled();
    }
}
