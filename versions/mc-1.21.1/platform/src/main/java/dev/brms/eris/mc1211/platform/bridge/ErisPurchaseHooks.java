// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.MerchantPurchase;
import dev.brms.eris.bridge.MerchantTrade;
import dev.brms.eris.bridge.OpenView;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.TradeMixinSupport;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentPredicate;
import net.minecraft.core.component.PatchedDataComponentMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.inventory.MerchantResultSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * The hook of a trade being made (ADR-071 track I6). Only the vanilla menu class, as the selection
 * hook. A handler runs between the game's checks and the take, so they are made again after it.
 */
final class ErisPurchaseHooks implements TradeMixinSupport.Handler {

    /** The game goes on with the take as it is. */
    private static final TradeMixinSupport.Take UNASKED = null;

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<MerchantPurchase> trade;
    private final ActivatingHookPoint<MerchantPurchase> tradeHook;
    private final AtomicBoolean failed = new AtomicBoolean();
    private boolean asking; // server thread
    private boolean closed; // guarded by this

    ErisPurchaseHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.trade = new SimpleHookPoint<>("inventory.trade", logger);
        this.tradeHook = new ActivatingHookPoint<>(trade, this::sync);
    }

    private synchronized void sync() {
        if (!closed) {
            TradeMixinSupport.handler(trade.hasSubscribers() ? this : null);
        }
    }

    synchronized void close() {
        closed = true;
        TradeMixinSupport.handler(null);
    }

    HookPoint<MerchantPurchase> hook() {
        return tradeHook;
    }

    @Override
    public TradeMixinSupport.Take ask(
            ServerPlayer player, MerchantMenu menu, MerchantResultSlot slot) {
        // A take made from inside the event is not asked about again (ADR-070, rule 6).
        if (asking
                || menu.getClass() != MerchantMenu.class
                || !bridge.server().isSameThread()
                || player instanceof FakePlayer
                || PromotionGuard.active()
                || !slot.hasItem()
                || !slot.mayPickup(player)) {
            return UNASKED;
        }
        MerchantOffer offer = menu.tradeContainer.getActiveOffer();
        if (offer == null) {
            return UNASKED;
        }
        Entity trader = menu.trader instanceof Entity entity ? entity : null;
        boolean wasRemoved = trader != null && trader.isRemoved();
        // The game goes on with these very stacks: an equal copy in their place is not them.
        ItemStack shownStack = slot.getItem();
        ItemStack shown = shownStack.copy();
        ItemStack carriedStack = menu.getCarried();
        ItemStack carried = carriedStack.copy();
        MerchantPurchase payload = null;
        MerchantTrade was = null;
        asking = true;
        try {
            payload = payload(player, menu, offer);
            if (payload != null) {
                was = payload.trade();
                trade.fire(payload);
            }
        } catch (Throwable t) {
            if (failed.compareAndSet(false, true)) {
                logger.log(
                        System.Logger.Level.WARNING,
                        "Eris trade hook failed and was skipped (the game goes on): " + t);
            }
        } finally {
            asking = false;
        }
        if (payload == null) {
            return UNASKED;
        }
        MerchantOffer taken = null;
        if (!payload.cancelled()
                && player.containerMenu == menu
                && menu.stillValid(player)
                && player.isAlive()
                && !player.hasDisconnected()
                && !player.isRemoved()
                && (trader == null || wasRemoved || !trader.isRemoved())
                && same(slot.getItem(), shownStack, shown)
                && same(menu.getCarried(), carriedStack, carried)
                && menu.tradeContainer.getActiveOffer() == offer
                // A handler may have used up the merchant's stock.
                && !offer.isOutOfStock()) {
            // An untouched trade is the merchant's own offer, never one rebuilt from the copy.
            taken = payload.trade().equals(was) ? offer : offer(payload.trade());
        }
        if (taken == null || !paid(menu, taken)) {
            resend(player);
            return TradeMixinSupport.Take.REFUSED;
        }
        // Only a plugin's change counts: the purchase event starts without reward, as Paper's.
        boolean villager = menu.trader instanceof AbstractVillager;
        boolean reward = !villager || payload.rewardExperience();
        return new TradeMixinSupport.Take(
                taken, payload.countUse(), reward, payload.trade().experienceReward());
    }

    /** Whether {@code now} is the stack that was there, unchanged; two empty stacks are. */
    private static boolean same(ItemStack now, ItemStack stack, ItemStack was) {
        return now.isEmpty() && was.isEmpty() || now == stack && ItemStack.matches(now, was);
    }

    private MerchantPurchase payload(ServerPlayer player, MerchantMenu menu, MerchantOffer offer) {
        String menuKey = ErisInventoryHooks.menuKey(menu);
        InventoryBridge top = ErisInventoryHooks.stationView(bridge, menu, menuKey);
        if (top == null) {
            return null;
        }
        String title =
                bridge.wrap(player) instanceof McPlayer known
                        ? known.openTitleFor(menu)
                        : "Container";
        return new MerchantPurchase(
                bridge.wrap(player),
                new OpenView(Optional.of(top), title, menuKey),
                McStations.trade(bridge, offer),
                menu.trader instanceof Entity entity
                        ? Optional.of(bridge.entity(entity))
                        : Optional.empty(),
                menu.trader instanceof AbstractVillager,
                true);
    }

    /** Whether the payments in the window pay {@code offer}, in either order, as the game takes. */
    private static boolean paid(MerchantMenu menu, MerchantOffer offer) {
        ItemStack first = menu.getSlot(0).getItem();
        ItemStack second = menu.getSlot(1).getItem();
        return offer.satisfiedBy(first, second) || offer.satisfiedBy(second, first);
    }

    /** The offer a plugin replaced the trade with, or null where it is none the game takes. */
    private MerchantOffer offer(MerchantTrade wanted) {
        ItemStack result = stack(wanted.result());
        if (wanted.ingredients().isEmpty() || result.isEmpty()) {
            return null;
        }
        ItemCost first = cost(wanted.ingredients().get(0));
        if (first == null) {
            return null;
        }
        Optional<ItemCost> second =
                wanted.ingredients().size() > 1
                        ? Optional.ofNullable(cost(wanted.ingredients().get(1)))
                        : Optional.empty();
        MerchantOffer offer =
                new MerchantOffer(
                        first,
                        second,
                        result,
                        wanted.uses(),
                        wanted.maxUses(),
                        wanted.villagerExperience(),
                        wanted.priceMultiplier(),
                        wanted.demand());
        offer.setSpecialPriceDiff(wanted.specialPrice());
        return offer;
    }

    private ItemCost cost(ItemSnapshot snapshot) {
        ItemStack stack = stack(snapshot);
        if (stack.isEmpty()) {
            return null;
        }
        return new ItemCost(
                stack.getItemHolder(),
                stack.getCount(),
                DataComponentPredicate.allOf(
                        PatchedDataComponentMap.fromPatch(
                                DataComponentMap.EMPTY, stack.getComponentsPatch())),
                stack);
    }

    private ItemStack stack(ItemSnapshot snapshot) {
        return snapshot.isEmpty() ? ItemStack.EMPTY : bridge.itemCodec().toStack(snapshot);
    }

    /** The client has already moved the item on its side. */
    private void resend(ServerPlayer player) {
        if (player.hasDisconnected()) {
            return;
        }
        try {
            player.containerMenu.sendAllDataToRemote();
        } catch (Throwable t) {
            logger.log(System.Logger.Level.WARNING, "Eris could not resend a window: " + t);
        }
    }
}
