// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.TradeSelect;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MenuMixinSupport;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundSelectTradePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerSynchronizer;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.Merchant;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The hook of a trade selection (ADR-070, track T), driven by the packet a client sends. Every case
 * counts the emeralds and sticks of its own player, wherever they are.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class TradeGameTests {

    private static final String BATCH = "eris_trade";
    private static final BlockPos STAND = new BlockPos(1, 2, 1);
    private static final int EMERALDS = 20;
    private static final int STICKS = 40;

    private TradeGameTests() {}

    @GameTest(template = "empty", batch = BATCH)
    public static void aTradeWithoutListenersInstallsNothing(GameTestHelper helper) {
        require(helper, MenuMixinSupport.trade() == null, "trade handler");
        ServerPlayer player = join(helper);
        MerchantMenu menu = open(player, villager(helper));
        select(player, 0);
        moved(helper, menu, Items.EMERALD, EMERALDS);
        try (Subscription listening = listen(helper, player, t -> {})) {
            require(helper, MenuMixinSupport.trade() != null, "no trade handler");
            require(helper, MenuMixinSupport.handler() == null, "station handler");
        }
        require(helper, MenuMixinSupport.trade() == null, "a handler stayed");
        finish(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPluginIsAskedOnceBeforeAnythingMoves(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        MerchantMenu menu = open(helper, player);
        List<String> seen = new ArrayList<>();
        try (Subscription listening =
                listen(
                        helper,
                        player,
                        t ->
                                seen.add(
                                        t.index()
                                                + " "
                                                + menu.getSlot(0).getItem().isEmpty()
                                                + " "
                                                + t.view().menuTypeKey()))) {
            select(player, 0);
            require(helper, seen.equals(List.of("0 true minecraft:merchant")), "seen " + seen);
            moved(helper, menu, Items.EMERALD, EMERALDS);
            select(player, 1);
            require(helper, seen.size() == 2, "seen " + seen);
            moved(helper, menu, Items.STICK, STICKS);
        }
        counts(helper, player, "after");
        finish(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aCancelledSelectionLeavesTheWindowAsItWas(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        MerchantMenu menu = open(helper, player);
        select(player, 0);
        int[] resent = resends(menu);
        try (Subscription listening = listen(helper, player, t -> t.cancelled(true))) {
            select(player, 1);
        }
        // The client moved the payment on its side: it needs the window again.
        require(helper, resent[0] == 1, "resent " + resent[0]);
        moved(helper, menu, Items.EMERALD, EMERALDS);
        require(helper, menu.tradeContainer.selectionHint == 0, "the selection changed");
        counts(helper, player, "after");
        finish(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aClosedWindowGetsNoPayment(GameTestHelper helper) {
        for (boolean fails : new boolean[] {false, true}) {
            ServerPlayer player = join(helper);
            MerchantMenu menu = open(helper, player);
            try (Subscription listening =
                    listen(
                            helper,
                            player,
                            t -> {
                                player.closeContainer();
                                if (fails) {
                                    throw new IllegalStateException("plugin failure");
                                }
                            })) {
                select(player, 0);
            }
            require(helper, player.containerMenu == player.inventoryMenu, "still open");
            empty(helper, menu);
            counts(helper, player, "fails " + fails);
            finish(helper, player);
        }
        helper.succeed();
    }

    /** The old menu is valid again for the same villager, and nothing may move into it. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aReopenedWindowGetsNoPaymentOfTheOldOne(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        Villager villager = villager(helper);
        MerchantMenu menu = open(player, villager);
        try (Subscription listening = listen(helper, player, t -> open(player, villager))) {
            select(player, 0);
        }
        require(helper, player.containerMenu != menu, "the same window");
        empty(helper, menu);
        empty(helper, (MerchantMenu) player.containerMenu);
        counts(helper, player, "after");
        finish(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void itemsAHandlerMovedAreNotMovedTwice(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        MerchantMenu menu = open(helper, player);
        select(player, 0);
        // The payment leaves the window and the inventory goes elsewhere.
        try (Subscription listening =
                listen(
                        helper,
                        player,
                        t -> {
                            menu.getSlot(0).set(ItemStack.EMPTY);
                            player.getInventory().clearContent();
                            player.getInventory().setItem(9, new ItemStack(Items.STICK, 7));
                        })) {
            select(player, 0);
        }
        empty(helper, menu);
        require(helper, count(helper, player, Items.EMERALD) == 0, "emeralds came back");
        require(helper, count(helper, player, Items.STICK) == 7, "sticks changed");
        finish(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aVillagerTakenAwayGetsNoPayment(GameTestHelper helper) {
        List<Consumer<Villager>> ways =
                List.of(Entity::discard, v -> v.die(v.damageSources().generic()));
        for (int way = 0; way < ways.size(); way++) {
            ServerPlayer player = join(helper);
            Villager villager = villager(helper);
            MerchantMenu menu = open(player, villager);
            Consumer<Villager> take = ways.get(way);
            try (Subscription listening = listen(helper, player, t -> take.accept(villager))) {
                select(player, 0);
            }
            empty(helper, menu);
            player.closeContainer();
            counts(helper, player, "way " + way);
            finish(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aTeleportedPlayerKeepsHisItems(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        MerchantMenu menu = open(helper, player);
        try (Subscription listening =
                listen(
                        helper,
                        player,
                        t -> player.teleportTo(player.getX() + 3, player.getY(), player.getZ()))) {
            select(player, 0);
        }
        moved(helper, menu, Items.EMERALD, EMERALDS);
        player.closeContainer();
        counts(helper, player, "after");
        finish(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPlayerKilledByTheHandlerMovesNothing(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        MerchantMenu menu = open(helper, player);
        try (Subscription listening = listen(helper, player, t -> player.setHealth(0))) {
            select(player, 0);
        }
        empty(helper, menu);
        counts(helper, player, "after");
        finish(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aSelectionFromInsideTheEventIsNotAskedAgain(GameTestHelper helper) {
        for (boolean cancel : new boolean[] {false, true}) {
            ServerPlayer player = join(helper);
            MerchantMenu menu = open(helper, player);
            int[] asked = {0};
            try (Subscription listening =
                    listen(
                            helper,
                            player,
                            t -> {
                                asked[0]++;
                                select(player, 1);
                                t.cancelled(cancel);
                            })) {
                select(player, 0);
            }
            require(helper, asked[0] == 1, "asked " + asked[0]);
            // Cancelled, the trade picked from inside stays; else the outer one replaces it.
            if (cancel) {
                moved(helper, menu, Items.STICK, STICKS);
            } else {
                moved(helper, menu, Items.EMERALD, EMERALDS);
            }
            counts(helper, player, "cancel " + cancel);
            finish(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anIndexOutsideTheOffersMovesNothing(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        MerchantMenu menu = open(helper, player);
        List<Integer> seen = new ArrayList<>();
        try (Subscription listening = listen(helper, player, t -> seen.add(t.index()))) {
            select(player, -1);
            select(player, Integer.MAX_VALUE);
        }
        require(helper, seen.equals(List.of(-1, Integer.MAX_VALUE)), "seen " + seen);
        empty(helper, menu);
        counts(helper, player, "after");
        finish(helper, player);
        helper.succeed();
    }

    /** A mod's merchants: not an entity, and a villager that is in no level (Easy Villagers). */
    @GameTest(template = "empty", batch = BATCH)
    public static void merchantsOfModsStillTrade(GameTestHelper helper) {
        Villager unadded = new Villager(EntityType.VILLAGER, helper.getLevel());
        offer(unadded.getOffers());
        for (Merchant merchant : new Merchant[] {new Stall(), unadded}) {
            ServerPlayer player = join(helper);
            MerchantMenu menu = open(player, merchant);
            List<Boolean> entities = new ArrayList<>();
            try (Subscription listening =
                    listen(
                            helper,
                            player,
                            t ->
                                    entities.add(
                                            t.view()
                                                    .top()
                                                    .orElseThrow()
                                                    .merchant()
                                                    .orElseThrow()
                                                    .entity()
                                                    .isPresent()))) {
                select(player, 0);
            }
            require(helper, entities.equals(List.of(merchant == unadded)), "seen " + entities);
            moved(helper, menu, Items.EMERALD, EMERALDS);
            menu.clicked(2, 0, ClickType.PICKUP, player);
            require(helper, menu.getCarried().is(Items.BREAD), "no trade");
            finish(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aModsOwnMerchantMenuIsNotAsked(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        Villager villager = villager(helper);
        villager.setTradingPlayer(player);
        player.openMenu(
                new SimpleMenuProvider(
                        (id, inventory, p) -> new MerchantMenu(id, inventory, villager) {},
                        Component.literal("mod")));
        MerchantMenu menu = (MerchantMenu) player.containerMenu;
        int[] asked = {0};
        try (Subscription listening = listen(helper, player, t -> asked[0]++)) {
            select(player, 0);
        }
        require(helper, asked[0] == 0, "asked");
        moved(helper, menu, Items.EMERALD, EMERALDS);
        finish(helper, player);
        helper.succeed();
    }

    private static final class Stall implements Merchant {
        private final MerchantOffers offers = new MerchantOffers();
        private Player trading;

        private Stall() {
            offer(offers);
        }

        @Override
        public void setTradingPlayer(Player player) {
            trading = player;
        }

        @Override
        public Player getTradingPlayer() {
            return trading;
        }

        @Override
        public MerchantOffers getOffers() {
            return offers;
        }

        @Override
        public void overrideOffers(MerchantOffers replaced) {}

        @Override
        public void notifyTrade(MerchantOffer offer) {
            offer.increaseUses();
        }

        @Override
        public void notifyTradeUpdated(ItemStack stack) {}

        @Override
        public int getVillagerXp() {
            return 0;
        }

        @Override
        public void overrideXp(int xp) {}

        @Override
        public boolean showProgressBar() {
            return false;
        }

        @Override
        public SoundEvent getNotifyTradeSound() {
            return SoundEvents.VILLAGER_YES;
        }

        @Override
        public boolean isClientSide() {
            return false;
        }
    }

    private static void offer(MerchantOffers offers) {
        offers.add(
                new MerchantOffer(
                        new ItemCost(Items.EMERALD, 3),
                        new ItemStack(Items.BREAD, 6),
                        16,
                        1,
                        0.05F));
        offers.add(
                new MerchantOffer(
                        new ItemCost(Items.STICK, 32), new ItemStack(Items.EMERALD), 16, 1, 0.05F));
    }

    private static Villager villager(GameTestHelper helper) {
        Villager villager = helper.spawnWithNoFreeWill(EntityType.VILLAGER, STAND.east(2));
        offer(villager.getOffers());
        return villager;
    }

    private static MerchantMenu open(GameTestHelper helper, ServerPlayer player) {
        return open(player, villager(helper));
    }

    private static MerchantMenu open(ServerPlayer player, Merchant merchant) {
        if (player.containerMenu != player.inventoryMenu) {
            player.closeContainer();
        }
        merchant.setTradingPlayer(player);
        player.openMenu(
                new SimpleMenuProvider(
                        (id, inventory, p) -> new MerchantMenu(id, inventory, merchant),
                        Component.literal("trade")));
        return (MerchantMenu) player.containerMenu;
    }

    private static void select(ServerPlayer player, int index) {
        player.connection.handleSelectTrade(new ServerboundSelectTradePacket(index));
    }

    /** How often the whole window is sent to the client from here on. */
    private static int[] resends(MerchantMenu menu) {
        int[] sent = {0};
        menu.setSynchronizer(
                new ContainerSynchronizer() {
                    @Override
                    public void sendInitialData(
                            AbstractContainerMenu menu,
                            NonNullList<ItemStack> items,
                            ItemStack carried,
                            int[] data) {
                        sent[0]++;
                    }

                    @Override
                    public void sendSlotChange(
                            AbstractContainerMenu menu, int slot, ItemStack stack) {}

                    @Override
                    public void sendCarriedChange(AbstractContainerMenu menu, ItemStack stack) {}

                    @Override
                    public void sendDataChange(AbstractContainerMenu menu, int slot, int value) {}
                });
        sent[0] = 0; // setting it sends the window once
        return sent;
    }

    private static void moved(GameTestHelper helper, MerchantMenu menu, Item item, int amount) {
        ItemStack paid = menu.getSlot(0).getItem();
        require(helper, paid.is(item) && paid.getCount() == amount, "payment " + paid);
    }

    private static void empty(GameTestHelper helper, MerchantMenu menu) {
        require(
                helper,
                menu.getSlot(0).getItem().isEmpty() && menu.getSlot(1).getItem().isEmpty(),
                "payment " + menu.getSlot(0).getItem() + " " + menu.getSlot(1).getItem());
    }

    private static void counts(GameTestHelper helper, ServerPlayer player, String what) {
        int emeralds = count(helper, player, Items.EMERALD);
        int sticks = count(helper, player, Items.STICK);
        require(
                helper,
                emeralds == EMERALDS && sticks == STICKS,
                what + ": emeralds " + emeralds + " sticks " + sticks);
    }

    /** In the inventory, the cursor, the payment slots and on the ground. */
    private static int count(GameTestHelper helper, ServerPlayer player, Item item) {
        int found = 0;
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            found += stack.is(item) ? stack.getCount() : 0;
        }
        if (player.containerMenu.getCarried().is(item)) {
            found += player.containerMenu.getCarried().getCount();
        }
        if (player.containerMenu instanceof MerchantMenu menu) {
            for (int slot = 0; slot < 2; slot++) {
                ItemStack stack = menu.getSlot(slot).getItem();
                found += stack.is(item) ? stack.getCount() : 0;
            }
        }
        AABB around = new AABB(helper.absolutePos(STAND)).inflate(8);
        for (ItemEntity entity :
                helper.getLevel().getEntitiesOfClass(ItemEntity.class, around, e -> true)) {
            found += entity.getItem().is(item) ? entity.getItem().getCount() : 0;
        }
        return found;
    }

    private static Subscription listen(
            GameTestHelper helper, ServerPlayer player, Consumer<TradeSelect> handler) {
        return bridge(helper)
                .inventoryHooks()
                .menus()
                .tradeSelect()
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
                        new GameProfile(id, "eris-t-" + id.toString().substring(0, 8)), false);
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
        player.getInventory().setItem(10, new ItemStack(Items.STICK, STICKS));
        return player;
    }

    /** Takes the player out, with what was dropped around. */
    private static void finish(GameTestHelper helper, ServerPlayer player) {
        ServerPlayer live =
                helper.getLevel().getServer().getPlayerList().getPlayer(player.getUUID());
        if (live != null) {
            live.disconnect();
            helper.getLevel().getServer().getPlayerList().remove(live);
        }
        AABB around = new AABB(helper.absolutePos(STAND)).inflate(8);
        helper.getLevel()
                .getEntitiesOfClass(ItemEntity.class, around, e -> true)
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
