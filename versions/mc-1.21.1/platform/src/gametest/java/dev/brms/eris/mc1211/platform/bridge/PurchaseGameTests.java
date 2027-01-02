// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.MerchantPurchase;
import dev.brms.eris.bridge.MerchantTrade;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.TradeMixinSupport;
import io.netty.channel.embedded.EmbeddedChannel;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundSelectTradePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.Merchant;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.TradeWithVillagerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The hook of a trade being made (ADR-071 track I6). The trade is 3 emeralds for 6 bread; every
 * case counts the emeralds and the bread of its own player, wherever they are.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class PurchaseGameTests {

    private static final String BATCH = "eris_purchase";
    private static final BlockPos STAND = new BlockPos(1, 2, 1);
    private static final int EMERALDS = 20;
    private static final int OFFHAND = 40;

    private PurchaseGameTests() {}

    /** The ways a player takes a trade result. */
    private enum Way {
        CLICK,
        ONTO_CURSOR,
        SHIFT,
        NUMBER_KEY,
        OFFHAND_KEY,
        DROP,
        BUNDLE
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPurchaseWithoutListenersInstallsNothing(GameTestHelper helper) {
        require(helper, TradeMixinSupport.handler() == null, "trade handler");
        Deal deal = deal(helper);
        take(deal, Way.CLICK);
        check(helper, deal, 1, "no listener");
        try (Subscription listening = listen(helper, deal.player, t -> {})) {
            require(helper, TradeMixinSupport.handler() != null, "no trade handler");
        }
        require(helper, TradeMixinSupport.handler() == null, "a handler stayed");
        finish(helper, deal.player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void everyWayOfTakingAsksOnceBeforeAnythingMoves(GameTestHelper helper) {
        for (Way way : Way.values()) {
            Deal deal = deal(helper);
            List<String> seen = new ArrayList<>();
            try (Subscription listening =
                    listen(
                            helper,
                            deal.player,
                            t ->
                                    seen.add(
                                            paid(deal)
                                                    + " "
                                                    + bread(helper, deal.player)
                                                    + " "
                                                    + t.trade().uses()
                                                    + " "
                                                    + t.rewardExperience()
                                                    + " "
                                                    + t.countUse()))) {
                take(deal, way);
            }
            int trades = way == Way.SHIFT ? 6 : 1;
            require(helper, seen.size() == trades, way + " asked " + seen);
            require(
                    helper,
                    seen.get(0).equals("20 " + held(way) + " 0 true true"),
                    way + " seen " + seen);
            check(helper, deal, trades, way.toString());
            finish(helper, deal.player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aCancelledTradeCostsAndGivesNothing(GameTestHelper helper) {
        for (Way way : Way.values()) {
            Deal deal = deal(helper);
            int[] asked = {0};
            try (Subscription listening =
                    listen(
                            helper,
                            deal.player,
                            t -> {
                                asked[0]++;
                                t.cancelled(true);
                            })) {
                take(deal, way);
            }
            require(helper, asked[0] == 1, way + " asked " + asked[0]);
            check(helper, deal, 0, way.toString());
            finish(helper, deal.player);
        }
        helper.succeed();
    }

    /** Each trade of a shift-click is its own question: a no stops the rest. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aShiftClickStopsAtTheRefusedTrade(GameTestHelper helper) {
        Deal deal = deal(helper);
        int[] asked = {0};
        try (Subscription listening =
                listen(helper, deal.player, t -> t.cancelled(++asked[0] == 3))) {
            take(deal, Way.SHIFT);
        }
        require(helper, asked[0] == 3, "asked " + asked[0]);
        check(helper, deal, 2, "third refused");
        finish(helper, deal.player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aShiftClickWithAFullInventoryIsNotAsked(GameTestHelper helper) {
        Deal deal = deal(helper);
        for (int slot = 0; slot < 36; slot++) {
            if (deal.player.getInventory().getItem(slot).isEmpty()) {
                deal.player.getInventory().setItem(slot, new ItemStack(Items.DIRT, 64));
            }
        }
        int[] asked = {0};
        try (Subscription listening = listen(helper, deal.player, t -> asked[0]++)) {
            take(deal, Way.SHIFT);
        }
        require(helper, asked[0] == 0, "asked " + asked[0]);
        check(helper, deal, 0, "full");
        finish(helper, deal.player);
        helper.succeed();
    }

    /** {@code mayPickup} is a question of the game and of mods, never a take. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aPickupQueryAsksNothing(GameTestHelper helper) {
        Deal deal = deal(helper);
        int[] asked = {0};
        try (Subscription listening = listen(helper, deal.player, t -> asked[0]++)) {
            require(helper, deal.menu.getSlot(2).mayPickup(deal.player), "may not pick up");
            deal.menu.clicked(2, 0, ClickType.PICKUP_ALL, deal.player);
        }
        require(helper, asked[0] == 0, "asked " + asked[0]);
        check(helper, deal, 0, "query");
        finish(helper, deal.player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPluginDecidesRewardAndUses(GameTestHelper helper) {
        for (Way way : new Way[] {Way.CLICK, Way.SHIFT}) {
            Deal deal = deal(helper);
            try (Subscription listening =
                    listen(
                            helper,
                            deal.player,
                            t -> {
                                t.countUse(false);
                                t.rewardExperience(false);
                            })) {
                take(deal, way);
            }
            MerchantOffer offer = deal.villager.getOffers().get(0);
            require(helper, offer.getUses() == 0, way + " uses " + offer.getUses());
            require(helper, deal.villager.getVillagerXp() == 0, way + " xp");
            require(helper, orbs(helper) == 0, way + " orbs " + orbs(helper));
            int trades = way == Way.SHIFT ? 6 : 1;
            require(helper, bread(helper, deal.player) == 6 * trades, way + " bread");
            require(
                    helper,
                    emeralds(helper, deal.player) == EMERALDS - 3 * trades,
                    way + " emeralds " + emeralds(helper, deal.player));
            finish(helper, deal.player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aReplacedTradeIsPaidAsReplaced(GameTestHelper helper) {
        for (Way way : new Way[] {Way.CLICK, Way.SHIFT, Way.NUMBER_KEY, Way.DROP}) {
            Deal deal = deal(helper);
            try (Subscription listening =
                    listen(helper, deal.player, t -> t.trade(priced(t.trade(), 1)))) {
                take(deal, way);
            }
            // One emerald each. A shift-click goes on while the merchant's own offer is paid: 18
            // trades, from 20 emeralds down to 2.
            int trades = way == Way.SHIFT ? 18 : 1;
            require(helper, bread(helper, deal.player) == 6 * trades, way + " bread");
            require(
                    helper,
                    emeralds(helper, deal.player) == EMERALDS - trades,
                    way + " emeralds " + emeralds(helper, deal.player));
            // The uses go to the replaced offer, as on Paper, not to the merchant's own.
            if (way != Way.SHIFT) {
                require(helper, deal.villager.getOffers().get(0).getUses() == 0, way + " uses");
            }
            finish(helper, deal.player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aReplacedTradeTheInputsDoNotPayIsRefused(GameTestHelper helper) {
        for (Way way : Way.values()) {
            Deal deal = deal(helper);
            try (Subscription listening =
                    listen(helper, deal.player, t -> t.trade(priced(t.trade(), 40)))) {
                take(deal, way);
            }
            check(helper, deal, 0, way.toString());
            finish(helper, deal.player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aClosedWindowOrALostMerchantMakesNoTrade(GameTestHelper helper) {
        List<Consumer<Deal>> handlers =
                List.of(
                        deal -> deal.player.closeContainer(),
                        deal -> deal.villager.discard(),
                        deal -> deal.villager.die(deal.villager.damageSources().generic()),
                        deal -> deal.player.setHealth(0));
        for (int i = 0; i < handlers.size(); i++) {
            for (Way way : Way.values()) {
                Deal deal = deal(helper);
                Consumer<Deal> handler = handlers.get(i);
                try (Subscription listening =
                        listen(helper, deal.player, t -> handler.accept(deal))) {
                    take(deal, way);
                }
                String what = "handler " + i + " " + way;
                require(
                        helper,
                        bread(helper, deal.player) == held(way),
                        what + " bread " + bread(helper, deal.player));
                require(
                        helper,
                        emeralds(helper, deal.player) == EMERALDS,
                        what + " emeralds " + emeralds(helper, deal.player));
                require(helper, deal.villager.getOffers().get(0).getUses() == 0, what + " uses");
                finish(helper, deal.player);
            }
        }
        helper.succeed();
    }

    /** What a handler put on the cursor or in the target slot stays, and no trade is made. */
    @GameTest(template = "empty", batch = BATCH)
    public static void itemsAHandlerPlacedAreNotOverwritten(GameTestHelper helper) {
        for (Way way : new Way[] {Way.CLICK, Way.NUMBER_KEY, Way.OFFHAND_KEY}) {
            Deal deal = deal(helper);
            ItemStack gift = new ItemStack(Items.DIAMOND);
            try (Subscription listening =
                    listen(
                            helper,
                            deal.player,
                            t -> {
                                if (way == Way.CLICK) {
                                    deal.menu.setCarried(gift);
                                } else {
                                    deal.player
                                            .getInventory()
                                            .setItem(way == Way.NUMBER_KEY ? 0 : OFFHAND, gift);
                                }
                            })) {
                take(deal, way);
            }
            require(helper, count(helper, deal.player, Items.DIAMOND) == 1, way + " diamond");
            check(helper, deal, 0, way.toString());
            finish(helper, deal.player);
        }
        helper.succeed();
    }

    /**
     * A take made from inside the trade without a question of its own pays the merchant's price.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aTakeFromInsideTheTradeIsNotPaidWithItsAnswer(GameTestHelper helper) {
        Deal deal = deal(helper);
        int[] taken = {0};
        Consumer<TradeWithVillagerEvent> mod =
                event -> {
                    if (event.getEntity() == deal.player && taken[0]++ == 0) {
                        deal.menu.getSlot(2).onTake(deal.player, new ItemStack(Items.BREAD, 6));
                    }
                };
        NeoForge.EVENT_BUS.addListener(mod);
        try (Subscription listening =
                listen(helper, deal.player, t -> t.trade(priced(t.trade(), 1)))) {
            take(deal, Way.CLICK);
        } finally {
            NeoForge.EVENT_BUS.unregister(mod);
        }
        int emeralds = emeralds(helper, deal.player);
        require(helper, taken[0] == 2, "taken " + taken[0]);
        require(helper, emeralds == EMERALDS - 1 - 3, "emeralds " + emeralds);
        finish(helper, deal.player);
        helper.succeed();
    }

    /** An answer whose take never came is dropped with the listener. */
    @GameTest(template = "empty", batch = BATCH)
    public static void anAnswerDoesNotOutliveItsListener(GameTestHelper helper) {
        for (Way way : new Way[] {Way.CLICK, Way.SHIFT, Way.NUMBER_KEY}) {
            Deal deal = deal(helper);
            try (Subscription listening =
                    listen(helper, deal.player, t -> t.trade(priced(t.trade(), 1)))) {
                // A mod takes the stack and never calls onTake.
                deal.menu.getSlot(2).remove(64);
            }
            deal.menu.getSlot(2).setChanged();
            take(deal, way);
            int trades = way == Way.SHIFT ? 6 : 1;
            int emeralds = emeralds(helper, deal.player);
            require(helper, emeralds == EMERALDS - 3 * trades, way + " emeralds " + emeralds);
            finish(helper, deal.player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aHandlerThatUsesUpTheStockRefuses(GameTestHelper helper) {
        for (Way way : Way.values()) {
            Deal deal = deal(helper);
            MerchantOffer offer = deal.villager.getOffers().get(0);
            while (offer.getUses() < offer.getMaxUses() - 1) {
                offer.increaseUses();
            }
            try (Subscription listening = listen(helper, deal.player, t -> offer.increaseUses())) {
                take(deal, way);
            }
            require(helper, offer.getUses() == offer.getMaxUses(), way + " " + offer.getUses());
            require(helper, emeralds(helper, deal.player) == EMERALDS, way + " emeralds");
            require(helper, bread(helper, deal.player) == held(way), way + " bread");
            finish(helper, deal.player);
        }
        helper.succeed();
    }

    /** The game grows the cursor stack it holds: an equal one in its place would lose the bread. */
    @GameTest(template = "empty", batch = BATCH)
    public static void anEqualCursorInPlaceOfTheHeldOneRefuses(GameTestHelper helper) {
        Deal deal = deal(helper);
        try (Subscription listening =
                listen(
                        helper,
                        deal.player,
                        t -> deal.menu.setCarried(deal.menu.getCarried().copy()))) {
            take(deal, Way.ONTO_CURSOR);
        }
        check(helper, deal, 0, Way.ONTO_CURSOR.toString());
        finish(helper, deal.player);
        helper.succeed();
    }

    /**
     * A kick is not a cancel: the trade may be made or, where the player is removed inside the
     * handler, refused. Either way the saved file and the world together hold what there was, once.
     */
    @GameTest(template = "empty", batch = BATCH + "_kick")
    public static void aPlayerKickedByTheHandlerLosesAndGainsNothing(GameTestHelper helper) {
        kick(helper, 0);
    }

    /** One way after the other: the removal may come ticks after the click. */
    private static void kick(GameTestHelper helper, int index) {
        if (index == Way.values().length) {
            helper.succeed();
            return;
        }
        Way way = Way.values()[index];
        Deal deal = deal(helper);
        Subscription listening =
                listen(
                        helper,
                        deal.player,
                        t -> deal.player.connection.disconnect(Component.literal("kicked")));
        try (listening) {
            packet(deal, way);
        }
        helper.runAfterDelay(
                5,
                () -> {
                    require(helper, deal.player.hasDisconnected(), way + " still connected");
                    CompoundTag saved =
                            helper.getLevel()
                                    .getServer()
                                    .getPlayerList()
                                    .load(deal.player)
                                    .orElseThrow();
                    int bread =
                            saved(saved, "minecraft:bread")
                                    + onGround(helper, Items.BREAD)
                                    - held(way);
                    int emeralds =
                            saved(saved, "minecraft:emerald") + onGround(helper, Items.EMERALD);
                    int trades = bread / 6;
                    int most = way == Way.SHIFT ? 6 : 1;
                    require(
                            helper,
                            bread == 6 * trades
                                    && trades >= 0
                                    && trades <= most
                                    && emeralds == EMERALDS - 3 * trades
                                    && deal.villager.getOffers().get(0).getUses() == trades,
                            way
                                    + " bread "
                                    + bread
                                    + " emeralds "
                                    + emeralds
                                    + " uses "
                                    + deal.villager.getOffers().get(0).getUses());
                    finish(helper, deal.player);
                    kick(helper, index + 1);
                });
    }

    /** A take made from inside the event is not asked about, and the outer one is refused. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aTradeFromInsideTheEventIsMadeOnce(GameTestHelper helper) {
        for (Way way : new Way[] {Way.CLICK, Way.SHIFT}) {
            Deal deal = deal(helper);
            int[] asked = {0};
            try (Subscription listening =
                    listen(
                            helper,
                            deal.player,
                            t -> {
                                if (++asked[0] == 1) {
                                    deal.menu.clicked(2, 0, ClickType.PICKUP, deal.player);
                                    t.cancelled(true);
                                }
                            })) {
                take(deal, way);
            }
            require(helper, asked[0] == 1, way + " asked " + asked[0]);
            check(helper, deal, 1, way.toString());
            finish(helper, deal.player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aCheaperOfferEditedInPlaceIsPaidAndCounted(GameTestHelper helper) {
        for (Way way : Way.values()) {
            Deal deal = deal(helper);
            MerchantOffer offer = deal.villager.getOffers().get(0);
            try (Subscription listening =
                    listen(helper, deal.player, t -> t.editOffer(priced(t.trade(), 1)))) {
                take(deal, way);
            }
            // One emerald each: a shift-click goes on until the stock of 16 is gone.
            int trades = way == Way.SHIFT ? 16 : 1;
            require(helper, deal.villager.getOffers().get(0) == offer, way + " another offer");
            require(helper, offer.getUses() == trades, way + " uses " + offer.getUses());
            require(helper, offer.getBaseCostA().getCount() == 1, way + " cost");
            require(helper, bread(helper, deal.player) - held(way) == 6 * trades, way + " bread");
            require(
                    helper,
                    emeralds(helper, deal.player) == EMERALDS - trades,
                    way + " emeralds " + emeralds(helper, deal.player));
            finish(helper, deal.player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aDearerOfferTheInputsDoNotPayIsRefusedAndPutBack(GameTestHelper helper) {
        for (Way way : Way.values()) {
            Deal deal = deal(helper);
            MerchantOffer offer = deal.villager.getOffers().get(0);
            ItemCost cost = offer.getItemCostA();
            try (Subscription listening =
                    listen(
                            helper,
                            deal.player,
                            t -> t.editOffer(edited(priced(t.trade(), 40), 2, 16, 1)))) {
                take(deal, way);
            }
            require(helper, offer.getItemCostA() == cost, way + " the cost was kept");
            require(helper, offer.getUses() == 2, way + " uses " + offer.getUses());
            require(helper, emeralds(helper, deal.player) == EMERALDS, way + " emeralds");
            require(helper, bread(helper, deal.player) == held(way), way + " bread");
            finish(helper, deal.player);
        }
        helper.succeed();
    }

    /** The numbers reach the offer whether the purchase is made or not. */
    @GameTest(template = "empty", batch = BATCH)
    public static void editedUsesLimitsAndExperienceReachTheOffer(GameTestHelper helper) {
        for (boolean cancel : new boolean[] {false, true}) {
            for (Way way : Way.values()) {
                Deal deal = deal(helper);
                MerchantOffer offer = deal.villager.getOffers().get(0);
                int[] asked = {0};
                try (Subscription listening =
                        listen(
                                helper,
                                deal.player,
                                t -> {
                                    if (asked[0]++ == 0) {
                                        t.editOffer(edited(t.trade(), 4, 20, 5));
                                    }
                                    t.cancelled(cancel);
                                })) {
                    take(deal, way);
                }
                int trades = cancel ? 0 : way == Way.SHIFT ? 6 : 1;
                String what = (cancel ? "cancelled " : "") + way;
                require(helper, offer.getUses() == 4 + trades, what + " uses " + offer.getUses());
                require(helper, offer.getMaxUses() == 20, what + " limit " + offer.getMaxUses());
                require(helper, offer.getXp() == 5, what + " xp of the offer");
                require(
                        helper,
                        deal.villager.getVillagerXp() == 5 * trades,
                        what + " villager " + deal.villager.getVillagerXp());
                require(
                        helper,
                        emeralds(helper, deal.player) == EMERALDS - 3 * trades,
                        what + " emeralds");
                finish(helper, deal.player);
            }
        }
        helper.succeed();
    }

    /** The replacement is what this purchase makes; the edit stays on the merchant's offer. */
    @GameTest(template = "empty", batch = BATCH)
    public static void anEditBesideAReplacementChangesTheOfferOnly(GameTestHelper helper) {
        for (Way way : new Way[] {Way.CLICK, Way.NUMBER_KEY, Way.DROP}) {
            Deal deal = deal(helper);
            MerchantOffer offer = deal.villager.getOffers().get(0);
            try (Subscription listening =
                    listen(
                            helper,
                            deal.player,
                            t -> {
                                MerchantTrade was = t.trade();
                                t.trade(priced(was, 1));
                                t.editOffer(edited(priced(was, 5), 3, 16, 1));
                            })) {
                take(deal, way);
            }
            require(helper, emeralds(helper, deal.player) == EMERALDS - 1, way + " emeralds");
            require(helper, offer.getUses() == 3, way + " uses " + offer.getUses());
            require(helper, offer.getBaseCostA().getCount() == 3, way + " cost");
            finish(helper, deal.player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void editedUsesStayWhereTheUseIsNotCounted(GameTestHelper helper) {
        Deal deal = deal(helper);
        MerchantOffer offer = deal.villager.getOffers().get(0);
        try (Subscription listening =
                listen(
                        helper,
                        deal.player,
                        t -> {
                            t.countUse(false);
                            t.editOffer(edited(t.trade(), 7, 16, 1));
                        })) {
            take(deal, Way.CLICK);
        }
        require(helper, offer.getUses() == 7, "uses " + offer.getUses());
        require(helper, emeralds(helper, deal.player) == EMERALDS - 3, "emeralds");
        finish(helper, deal.player);
        helper.succeed();
    }

    /** Only what the handler changed is written: a use counted meanwhile is not undone. */
    @GameTest(template = "empty", batch = BATCH)
    public static void anEditDoesNotUndoAUseCountedMeanwhile(GameTestHelper helper) {
        Deal deal = deal(helper);
        MerchantOffer offer = deal.villager.getOffers().get(0);
        try (Subscription listening =
                listen(
                        helper,
                        deal.player,
                        t -> {
                            MerchantTrade was = t.trade();
                            offer.increaseUses();
                            t.editOffer(edited(was, was.uses(), 20, 1));
                        })) {
            take(deal, Way.CLICK);
        }
        require(helper, offer.getUses() == 2, "uses " + offer.getUses());
        require(helper, offer.getMaxUses() == 20, "limit " + offer.getMaxUses());
        finish(helper, deal.player);
        helper.succeed();
    }

    /** A dearer price on a cancelled trade leaves no result the payments do not cover. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aPriceRaisedOnACancelledTradeGivesNothingFree(GameTestHelper helper) {
        for (Way way : Way.values()) {
            Deal deal = deal(helper);
            try (Subscription listening =
                    listen(
                            helper,
                            deal.player,
                            t -> {
                                MerchantTrade was = t.trade();
                                // A special price counts without new ingredients.
                                t.editOffer(
                                        new MerchantTrade(
                                                was.result(),
                                                was.ingredients(),
                                                was.uses(),
                                                was.maxUses(),
                                                was.experienceReward(),
                                                was.villagerExperience(),
                                                was.priceMultiplier(),
                                                was.demand(),
                                                40));
                                t.cancelled(true);
                            })) {
                take(deal, way);
            }
            take(deal, Way.SHIFT);
            require(helper, emeralds(helper, deal.player) == EMERALDS, way + " emeralds");
            require(helper, bread(helper, deal.player) == held(way), way + " bread");
            finish(helper, deal.player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anEditedOfferSurvivesASaveOfTheVillager(GameTestHelper helper) {
        Deal deal = deal(helper);
        try (Subscription listening =
                listen(
                        helper,
                        deal.player,
                        t -> t.editOffer(edited(priced(t.trade(), 2), 4, 20, 5)))) {
            take(deal, Way.CLICK);
        }
        Villager loaded = helper.spawnWithNoFreeWill(EntityType.VILLAGER, STAND.east(2));
        loaded.load(deal.villager.saveWithoutId(new CompoundTag()));
        MerchantOffer offer = loaded.getOffers().get(0);
        require(
                helper,
                offer.getBaseCostA().getCount() == 2
                        && offer.getUses() == 5
                        && offer.getMaxUses() == 20
                        && offer.getXp() == 5,
                "saved " + offer.getBaseCostA() + " " + offer.getUses() + " " + offer.getMaxUses());
        loaded.discard();
        finish(helper, deal.player);
        helper.succeed();
    }

    private static MerchantTrade edited(MerchantTrade trade, int uses, int maxUses, int xp) {
        return new MerchantTrade(
                trade.result(),
                trade.ingredients(),
                uses,
                maxUses,
                trade.experienceReward(),
                xp,
                trade.priceMultiplier(),
                trade.demand(),
                trade.specialPrice());
    }

    private record Deal(ServerPlayer player, Villager villager, MerchantMenu menu) {}

    /** A window with the payment of the bread trade selected. */
    private static Deal deal(GameTestHelper helper) {
        AABB around = new AABB(helper.absolutePos(STAND)).inflate(8);
        helper.getLevel()
                .getEntitiesOfClass(Entity.class, around, e -> !(e instanceof ServerPlayer))
                .forEach(Entity::discard);
        ServerPlayer player = join(helper);
        Villager villager = helper.spawnWithNoFreeWill(EntityType.VILLAGER, STAND.east(2));
        villager.getOffers()
                .add(
                        new MerchantOffer(
                                new ItemCost(Items.EMERALD, 3),
                                new ItemStack(Items.BREAD, 6),
                                16,
                                1,
                                0.05F));
        villager.setTradingPlayer(player);
        Merchant merchant = villager;
        player.openMenu(
                new SimpleMenuProvider(
                        (id, inventory, p) -> new MerchantMenu(id, inventory, merchant),
                        Component.literal("trade")));
        player.connection.handleSelectTrade(new ServerboundSelectTradePacket(0));
        return new Deal(player, villager, (MerchantMenu) player.containerMenu);
    }

    /** The bread the player already holds before the take. */
    private static int held(Way way) {
        return way == Way.ONTO_CURSOR ? 6 : 0;
    }

    private static void prepare(Deal deal, Way way) {
        if (way == Way.ONTO_CURSOR) {
            deal.menu.setCarried(new ItemStack(Items.BREAD, 6));
        } else if (way == Way.BUNDLE) {
            ItemStack bundle = new ItemStack(Items.BUNDLE);
            bundle.set(DataComponents.BUNDLE_CONTENTS, BundleContents.EMPTY);
            deal.menu.setCarried(bundle);
        }
    }

    private static int button(Way way) {
        return switch (way) {
            case OFFHAND_KEY -> OFFHAND;
            case BUNDLE -> 1;
            default -> 0;
        };
    }

    private static ClickType type(Way way) {
        return switch (way) {
            case CLICK, ONTO_CURSOR, BUNDLE -> ClickType.PICKUP;
            case SHIFT -> ClickType.QUICK_MOVE;
            case NUMBER_KEY, OFFHAND_KEY -> ClickType.SWAP;
            case DROP -> ClickType.THROW;
        };
    }

    private static void take(Deal deal, Way way) {
        prepare(deal, way);
        deal.menu.clicked(2, button(way), type(way), deal.player);
    }

    /** As {@link #take}, by the packet a client sends. */
    private static void packet(Deal deal, Way way) {
        prepare(deal, way);
        deal.player.connection.handleContainerClick(
                new ServerboundContainerClickPacket(
                        deal.menu.containerId,
                        deal.menu.getStateId(),
                        2,
                        button(way),
                        type(way),
                        ItemStack.EMPTY,
                        new Int2ObjectOpenHashMap<>()));
    }

    private static MerchantTrade priced(MerchantTrade trade, int emeralds) {
        return new MerchantTrade(
                trade.result(),
                List.of(trade.ingredients().get(0).withCount(emeralds)),
                trade.uses(),
                trade.maxUses(),
                trade.experienceReward(),
                trade.villagerExperience(),
                trade.priceMultiplier(),
                trade.demand(),
                trade.specialPrice());
    }

    private static String paid(Deal deal) {
        return Integer.toString(deal.menu.getSlot(0).getItem().getCount());
    }

    /** After {@code trades} bread trades. */
    private static void check(GameTestHelper helper, Deal deal, int trades, String what) {
        // The bread the cursor held before is the test's own.
        int extra = deal.menu.getCarried().is(Items.BREAD) && what.contains("CURSOR") ? 6 : 0;
        int bread = bread(helper, deal.player) - extra;
        int emeralds = emeralds(helper, deal.player);
        MerchantOffer offer = deal.villager.getOffers().get(0);
        require(
                helper,
                bread == 6 * trades
                        && emeralds == EMERALDS - 3 * trades
                        && offer.getUses() == trades
                        && deal.villager.getVillagerXp() == trades,
                what
                        + ": bread "
                        + bread
                        + " emeralds "
                        + emeralds
                        + " uses "
                        + offer.getUses()
                        + " xp "
                        + deal.villager.getVillagerXp());
    }

    private static int bread(GameTestHelper helper, ServerPlayer player) {
        return count(helper, player, Items.BREAD);
    }

    private static int emeralds(GameTestHelper helper, ServerPlayer player) {
        return count(helper, player, Items.EMERALD);
    }

    /** In the inventory, the cursor (a bundle too), the payment slots and on the ground. */
    private static int count(GameTestHelper helper, ServerPlayer player, Item item) {
        int found = 0;
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            found += of(player.getInventory().getItem(slot), item);
        }
        found += of(player.containerMenu.getCarried(), item);
        if (player.containerMenu instanceof MerchantMenu menu) {
            found += of(menu.getSlot(0).getItem(), item) + of(menu.getSlot(1).getItem(), item);
        }
        return found + onGround(helper, item);
    }

    private static int of(ItemStack stack, Item item) {
        int found = stack.is(item) ? stack.getCount() : 0;
        BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle != null) {
            for (ItemStack inside : bundle.items()) {
                found += of(inside, item);
            }
        }
        return found;
    }

    private static int onGround(GameTestHelper helper, Item item) {
        int found = 0;
        AABB around = new AABB(helper.absolutePos(STAND)).inflate(8);
        for (ItemEntity entity :
                helper.getLevel().getEntitiesOfClass(ItemEntity.class, around, e -> true)) {
            found += of(entity.getItem(), item);
        }
        return found;
    }

    /** In the inventory of a saved player, bundles included. */
    private static int saved(CompoundTag player, String id) {
        return saved(player.getList("Inventory", Tag.TAG_COMPOUND), id);
    }

    private static int saved(ListTag items, String id) {
        int found = 0;
        for (int i = 0; i < items.size(); i++) {
            CompoundTag item = items.getCompound(i);
            // An entry of a bundle's list is the stack itself; of the inventory too.
            if (item.getString("id").equals(id)) {
                found += item.getInt("count");
            }
            found +=
                    saved(
                            item.getCompound("components")
                                    .getList("minecraft:bundle_contents", Tag.TAG_COMPOUND),
                            id);
        }
        return found;
    }

    private static int orbs(GameTestHelper helper) {
        AABB around = new AABB(helper.absolutePos(STAND)).inflate(8);
        return helper.getLevel().getEntitiesOfClass(ExperienceOrb.class, around, e -> true).size();
    }

    private static Subscription listen(
            GameTestHelper helper, ServerPlayer player, Consumer<MerchantPurchase> handler) {
        return bridge(helper)
                .inventoryHooks()
                .menus()
                .trade()
                .subscribe(t -> {
                    if (t.player().uuid().equals(player.getUUID())) {
                        handler.accept(t);
                    }
                });
    }

    private static ServerPlayer join(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-p-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        player.getInventory().clearContent();
        player.moveTo(Vec3.atCenterOf(helper.absolutePos(STAND)));
        player.getInventory().setItem(9, new ItemStack(Items.EMERALD, EMERALDS));
        return player;
    }

    /** Takes the player out, with what was dropped around. */
    private static void finish(GameTestHelper helper, ServerPlayer player) {
        ServerPlayer live =
                helper.getLevel().getServer().getPlayerList().getPlayer(player.getUUID());
        if (live != null) {
            live.connection.disconnect(Component.literal("done"));
        }
        AABB around = new AABB(helper.absolutePos(STAND)).inflate(8);
        helper.getLevel()
                .getEntitiesOfClass(Entity.class, around, e -> !(e instanceof ServerPlayer))
                .forEach(Entity::discard);
    }

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("no bridge");
        }
        return bridge;
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }
}
