// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.InventoryClose;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.RidingMixinSupport;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * A logout with a menu open: with a plugin listening for the close, it happens before the player is
 * saved, as on Paper, so what its handler moves is neither lost nor duplicated. The assertions read
 * the saved player data.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class LogoutCloseGameTests {

    private static final String BATCH = "logout_close";
    // A test that keeps its close listener over several ticks: the listener is global, and other
    // tests of the batch expect none.
    private static final String DEFERRED_BATCH = "logout_close_deferred";
    private static final BlockPos CHEST = new BlockPos(1, 2, 1);
    private static final ItemSnapshot NONE = ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0);

    private LogoutCloseGameTests() {}

    @GameTest(template = "empty", batch = BATCH)
    public static void whatACloseHandlerTakesFromAChestIsSavedWithThePlayer(GameTestHelper helper) {
        ChestBlockEntity chest = chest(helper, 5);
        ServerPlayer player = join(helper);
        ItemSnapshot five = snapshot(helper, 5);
        int[] closes = new int[1];
        try (Subscription closing =
                onClose(
                        helper,
                        player,
                        e -> {
                            closes[0]++;
                            e.player().inventory().set(0, five);
                            e.top().orElseThrow().set(0, NONE);
                        })) {
            player.openMenu(chest);
            logOut(helper, player);
        }
        require(helper, closes[0] == 1, "closes " + closes[0]);
        int saved = saved(helper, player);
        require(helper, saved == 5, "saved with the player: " + saved);
        require(helper, chest.countItem(Items.DIAMOND) == 0, "still in the chest");
        require(helper, !bridge(helper).hasPlayerWrapper(player.getUUID()), "wrapper left");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void whatACloseHandlerTakesFromAPluginGuiIsSavedWithThePlayer(
            GameTestHelper helper) {
        ServerPlayer player = join(helper);
        ItemSnapshot five = snapshot(helper, 5);
        InventoryBridge gui = bridge(helper).items().createContainer(27);
        gui.set(0, five);
        int[] closes = new int[1];
        try (Subscription closing =
                onClose(
                        helper,
                        player,
                        e -> {
                            closes[0]++;
                            e.player().inventory().set(0, five);
                            e.top().orElseThrow().set(0, NONE);
                        })) {
            require(helper, bridge(helper).wrap(player).open(gui, "Kit"), "the gui opens");
            logOut(helper, player);
        }
        require(helper, closes[0] == 1, "closes " + closes[0]);
        int saved = saved(helper, player);
        require(helper, saved == 5, "saved with the player: " + saved);
        require(helper, gui.get(0).isEmpty(), "still in the gui");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void whatACloseHandlerDepositsIsNotAlsoSavedWithThePlayer(GameTestHelper helper) {
        ChestBlockEntity chest = chest(helper, 0);
        ServerPlayer player = join(helper);
        ItemSnapshot five = snapshot(helper, 5);
        player.getInventory().setItem(0, new ItemStack(Items.DIAMOND, 5));
        try (Subscription closing =
                onClose(
                        helper,
                        player,
                        e -> {
                            e.top().orElseThrow().set(0, five);
                            e.player().inventory().set(0, NONE);
                        })) {
            player.openMenu(chest);
            logOut(helper, player);
        }
        require(helper, chest.countItem(Items.DIAMOND) == 5, "not in the chest");
        int saved = saved(helper, player);
        require(helper, saved == 0, "also saved with the player: " + saved);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aMenuThatThrowsOnCloseDoesNotStopTheQuit(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        int[] removed = new int[1];
        int[] quits = new int[1];
        try (Subscription closing = onClose(helper, player, e -> {});
                Subscription quitting =
                        bridge(helper)
                                .hooks()
                                .quit()
                                .subscribe(e -> {
                                    if (e.player().uuid().equals(player.getUUID())) {
                                        quits[0]++;
                                    }
                                })) {
            player.openMenu(
                    new SimpleMenuProvider(
                            (id, inventory, opener) ->
                                    new ChestMenu(
                                            MenuType.GENERIC_9x1,
                                            id,
                                            inventory,
                                            new SimpleContainer(9),
                                            1) {
                                        @Override
                                        public void removed(Player closer) {
                                            removed[0]++;
                                            throw new IllegalStateException("broken mod menu");
                                        }
                                    },
                            Component.literal("broken")));
            logOut(helper, player);
        }
        require(helper, removed[0] == 1, "removed() ran " + removed[0]);
        require(helper, quits[0] == 1, "quits " + quits[0]);
        require(helper, !bridge(helper).hasPlayerWrapper(player.getUUID()), "wrapper left");
        require(
                helper,
                helper.getLevel().getServer().getPlayerList().getPlayer(player.getUUID()) == null,
                "still listed");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aMenuOpenedByTheQuitHandlerClosesBeforeTheSave(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        InventoryBridge gui = bridge(helper).items().createContainer(9);
        List<Boolean> removedAtClose = new ArrayList<>();
        try (Subscription closing =
                        onClose(helper, player, e -> removedAtClose.add(player.isRemoved()));
                Subscription quitting =
                        bridge(helper)
                                .hooks()
                                .quit()
                                .subscribe(e -> {
                                    if (e.player().uuid().equals(player.getUUID())) {
                                        e.player().open(gui, "Bye");
                                    }
                                })) {
            logOut(helper, player);
        }
        require(helper, removedAtClose.equals(List.of(false)), "closes " + removedAtClose);
        require(helper, !bridge(helper).hasPlayerWrapper(player.getUUID()), "wrapper left");
        helper.succeed();
    }

    /** NeoForge's own order stays when no plugin listens; with one, mods see the earlier close. */
    @GameTest(template = "empty", batch = BATCH)
    public static void theCloseMovesOnlyWhileAPluginListens(GameTestHelper helper) {
        ChestBlockEntity chest = chest(helper, 0);
        for (boolean listening : new boolean[] {false, true}) {
            ServerPlayer player = join(helper);
            List<Boolean> removedAtClose = new ArrayList<>();
            Consumer<PlayerContainerEvent.Close> mod =
                    event -> {
                        if (event.getEntity() == player) {
                            removedAtClose.add(player.isRemoved());
                        }
                    };
            NeoForge.EVENT_BUS.addListener(mod);
            try (Subscription closing = listening ? onClose(helper, player, e -> {}) : () -> {}) {
                player.openMenu(chest);
                logOut(helper, player);
            } finally {
                NeoForge.EVENT_BUS.unregister(mod);
            }
            require(
                    helper,
                    removedAtClose.equals(List.of(!listening)),
                    "listening " + listening + ": removed at close " + removedAtClose);
        }
        helper.succeed();
    }

    // --- a close inside a chunk promotion (ADR-071) -------------------------------------------

    /** Records each close of {@code player}; loads a chunk, which hangs inside a promotion. */
    private static Subscription recordClose(
            GameTestHelper helper,
            ServerPlayer player,
            List<String> seen,
            Consumer<InventoryClose> act) {
        return onClose(
                helper,
                player,
                e -> {
                    seen.add(RidingMixinSupport.chunkLoading() ? "close inside" : "close");
                    var far = ChunkPromotionHookGameTests.farChunk();
                    helper.getLevel().getChunk(far.x, far.z);
                    act.accept(e);
                });
    }

    /** Opens a chest with five diamonds, which a mod then closes inside a promotion. */
    private static void closeInAPromotion(GameTestHelper helper, ServerPlayer player) {
        player.openMenu(chest(helper, 5));
        ChunkPromotionHookGameTests.duringPromotion(helper, player::closeContainer);
    }

    @GameTest(template = "empty", batch = DEFERRED_BATCH)
    public static void aCloseInsideAPromotionIsDeliveredOnceAfterIt(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        List<String> seen = new ArrayList<>();
        List<String> read = new ArrayList<>();
        Subscription closing =
                recordClose(
                        helper,
                        player,
                        seen,
                        e -> {
                            read.add(e.top().orElseThrow().get(0).typeKey());
                            // As a plugin may: the screen is closed already, nothing comes again.
                            e.player().closeInventory();
                        });
        closeInAPromotion(helper, player);
        require(helper, seen.isEmpty(), "heard inside the promotion " + seen);
        Thread watchdog = ChunkPromotionHookGameTests.watchdog();
        long closedAt = helper.getTick();
        helper.succeedWhen(() -> {
            require(helper, helper.getTick() > closedAt + 3, "waiting");
            watchdog.interrupt();
            require(helper, seen.equals(List.of("close")), "closes " + seen);
            require(helper, read.equals(List.of("minecraft:diamond")), "read " + read);
            closing.close();
            logOut(helper, player);
        });
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aDeferredCloseComesBeforeTheNextOpen(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        List<String> seen = new ArrayList<>();
        try (Subscription opening =
                        bridge(helper)
                                .inventoryHooks()
                                .open()
                                .subscribe(e -> {
                                    if (e.player().uuid().equals(player.getUUID())) {
                                        seen.add("open");
                                    }
                                });
                Subscription closing = recordClose(helper, player, seen, e -> {})) {
            closeInAPromotion(helper, player);
            player.openMenu(chest(helper, 0));
            require(helper, seen.equals(List.of("open", "close", "open")), "order " + seen);
            logOut(helper, player);
        }
        helper.succeed();
    }

    /**
     * The handler of a deferred close opens a menu while another one is closing: that other menu is
     * still removed, so nothing in it is lost.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aMenuOpenedByADeferredCloseDoesNotReplaceTheClosingOne(
            GameTestHelper helper) {
        ServerPlayer player = join(helper);
        InventoryBridge gui = bridge(helper).items().createContainer(9);
        List<String> seen = new ArrayList<>();
        int[] removed = new int[1];
        try (Subscription closing =
                recordClose(
                        helper,
                        player,
                        seen,
                        e -> {
                            if (seen.size() == 1) {
                                e.player().open(gui, "Again");
                            }
                        })) {
            closeInAPromotion(helper, player);
            player.openMenu(
                    new SimpleMenuProvider(
                            (id, inventory, opener) ->
                                    new ChestMenu(
                                            MenuType.GENERIC_9x1,
                                            id,
                                            inventory,
                                            new SimpleContainer(9),
                                            1) {
                                        @Override
                                        public void removed(Player closer) {
                                            removed[0]++;
                                            super.removed(closer);
                                        }
                                    },
                            Component.literal("next")));
            player.closeContainer();
            require(helper, removed[0] == 1, "the closing menu was removed " + removed[0]);
            require(helper, player.containerMenu == player.inventoryMenu, "a menu stayed open");
            require(helper, seen.equals(List.of("close", "close")), "closes " + seen);
            logOut(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPlayerLeavingAfterAPromotionIsSavedAfterTheClose(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        ItemSnapshot five = snapshot(helper, 5);
        List<String> seen = new ArrayList<>();
        try (Subscription closing =
                        recordClose(
                                helper, player, seen, e -> e.player().inventory().set(0, five));
                Subscription quitting =
                        bridge(helper)
                                .hooks()
                                .quit()
                                .subscribe(e -> {
                                    if (e.player().uuid().equals(player.getUUID())) {
                                        seen.add("quit");
                                    }
                                })) {
            closeInAPromotion(helper, player);
            logOut(helper, player);
        }
        require(helper, seen.equals(List.of("close", "quit")), "order " + seen);
        int saved = saved(helper, player);
        require(helper, saved == 5, "saved with the player: " + saved);
        helper.succeed();
    }

    /** What the plugin service calls when the server stops, before it disables the plugins. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aStoppingServerDeliversAWaitingClose(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        List<String> seen = new ArrayList<>();
        try (Subscription closing = recordClose(helper, player, seen, e -> {})) {
            closeInAPromotion(helper, player);
            require(helper, seen.isEmpty(), "heard inside the promotion " + seen);
            bridge(helper).deliverDeferredCloses();
            bridge(helper).deliverDeferredCloses();
            require(helper, seen.equals(List.of("close")), "closes " + seen);
            logOut(helper, player);
        }
        helper.succeed();
    }

    private static Subscription onClose(
            GameTestHelper helper, ServerPlayer player, Consumer<InventoryClose> handler) {
        return bridge(helper)
                .inventoryHooks()
                .close()
                .subscribe(e -> {
                    if (e.player().uuid().equals(player.getUUID())) {
                        handler.accept(e);
                    }
                });
    }

    private static ChestBlockEntity chest(GameTestHelper helper, int diamonds) {
        helper.setBlock(CHEST, Blocks.AIR);
        helper.setBlock(CHEST, Blocks.CHEST);
        ChestBlockEntity chest = helper.getBlockEntity(CHEST);
        if (diamonds > 0) {
            chest.setItem(0, new ItemStack(Items.DIAMOND, diamonds));
        }
        return chest;
    }

    private static ItemSnapshot snapshot(GameTestHelper helper, int diamonds) {
        return bridge(helper).itemCodec().snapshot(new ItemStack(Items.DIAMOND, diamonds));
    }

    private static ServerPlayer join(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-l-" + id.toString().substring(0, 8)), false);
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
        player.moveTo(Vec3.atCenterOf(helper.absolutePos(CHEST.above())));
        return player;
    }

    /** What the connection does when the client leaves. */
    private static void logOut(GameTestHelper helper, ServerPlayer player) {
        player.disconnect();
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    /** The diamonds in the saved data. Loads it into {@code player}: assert on the object first. */
    private static int saved(GameTestHelper helper, ServerPlayer player) {
        CompoundTag data = helper.getLevel().getServer().getPlayerList().load(player).orElseThrow();
        int count = 0;
        for (Tag tag : data.getList("Inventory", Tag.TAG_COMPOUND)) {
            CompoundTag item = (CompoundTag) tag;
            if (item.getString("id").equals("minecraft:diamond")) {
                count += item.getInt("count");
            }
        }
        return count;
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
