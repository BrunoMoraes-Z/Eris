// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.InventoryClose;
import dev.brms.eris.bridge.ItemDrop;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.PlayerDeath;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * A player who dies with a menu open while a plugin listens for the close: the menu closes at the
 * death, after {@code PlayerDeathEvent} and the drops, and what the handler moves out of the window
 * falls, so that nothing taken from it is left in the dead inventory. Every assertion counts the
 * diamonds of one test by their unique name, wherever they are.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class DeathCloseGameTests {

    private static final String BATCH = "death_close";
    // A batch of its own: any open or close delivers what waits, so other tests would disturb it.
    private static final String DEFERRED_BATCH = "death_close_deferred";
    private static final String RESPAWN_BATCH = "death_close_respawn";
    private static final String RESPAWN_KEEP_BATCH = "death_close_respawn_keep";
    private static final BlockPos STAND = new BlockPos(1, 2, 1);
    private static final ItemSnapshot NONE = ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0);

    private DeathCloseGameTests() {}

    @GameTest(template = "empty", batch = BATCH)
    public static void whatTheHandlerTakesFromAChestFallsAtTheDeathThenRespawn(
            GameTestHelper helper) {
        chestDeath(helper, player -> respawn(helper, player));
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void whatTheHandlerTakesFromAChestFallsAtTheDeathThenQuit(GameTestHelper helper) {
        chestDeath(
                helper,
                player -> {
                    leave(helper, player);
                    return player;
                });
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void withKeepInventoryWhatTheHandlerTakesIsKept(GameTestHelper helper) {
        GameRules.BooleanValue rule =
                helper.getLevel().getGameRules().getRule(GameRules.RULE_KEEPINVENTORY);
        boolean before = rule.get();
        rule.set(true, helper.getLevel().getServer());
        try {
            keeps(helper, GameType.SURVIVAL);
        } finally {
            rule.set(before, helper.getLevel().getServer());
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aSpectatorKeepsWhatTheHandlerTakes(GameTestHelper helper) {
        keeps(helper, GameType.SPECTATOR);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aDeathAModCancelsKeepsTheMenuOpen(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        int[] closes = new int[1];
        Consumer<LivingDeathEvent> veto =
                event -> {
                    if (event.getEntity() == player) {
                        event.setCanceled(true);
                        player.setHealth(20);
                    }
                };
        NeoForge.EVENT_BUS.addListener(veto);
        try (Subscription closing = onClose(helper, player, e -> closes[0]++)) {
            ChestBlockEntity chest = chestWithFive(helper, player);
            player.openMenu(chest);
            kill(player);
            require(helper, player.isAlive(), "dead");
            require(helper, closes[0] == 0, "closes " + closes[0]);
            require(helper, player.containerMenu != player.inventoryMenu, "menu closed");
            require(helper, chest.countItem(Items.DIAMOND) == 5, "chest changed");
            player.closeContainer();
        } finally {
            NeoForge.EVENT_BUS.unregister(veto);
        }
        leave(helper, player);
        helper.succeed();
    }

    /** A totem saves the player before there is a death: nothing closes. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aTotemKeepsTheMenuOpen(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        // A player who just joined is invulnerable to anything a totem can stop.
        helper.runAfterDelay(
                70,
                () -> {
                    int[] closes = new int[1];
                    player.setItemInHand(
                            InteractionHand.OFF_HAND, new ItemStack(Items.TOTEM_OF_UNDYING));
                    try (Subscription closing = onClose(helper, player, e -> closes[0]++)) {
                        player.openMenu(chestWithFive(helper, player));
                        player.hurt(player.damageSources().generic(), 10_000);
                        require(helper, player.isAlive(), "dead");
                        require(helper, player.getOffhandItem().isEmpty(), "totem not used");
                        require(helper, closes[0] == 0, "closes " + closes[0]);
                        require(
                                helper,
                                player.containerMenu != player.inventoryMenu,
                                "menu closed");
                        player.closeContainer();
                    }
                    leave(helper, player);
                    helper.succeed();
                });
    }

    /**
     * The cursor is part of the window; what the handler makes itself is discarded, as on Paper.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aMenuWithoutAContainerClosesAtTheDeath(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        List<InventoryClose> seen = new ArrayList<>();
        try (Subscription closing =
                onClose(
                        helper,
                        player,
                        e -> {
                            seen.add(e);
                            e.player().inventory().set(0, e.player().cursorItem());
                            e.player().setCursorItem(NONE);
                            e.player().inventory().set(1, diamondSnapshot(helper, player, 3));
                        })) {
            player.openMenu(
                    new SimpleMenuProvider(
                            (id, inventory, who) ->
                                    new AbstractContainerMenu(MenuType.GENERIC_9x1, id) {
                                        @Override
                                        public ItemStack quickMoveStack(Player by, int slot) {
                                            return ItemStack.EMPTY;
                                        }

                                        @Override
                                        public boolean stillValid(Player by) {
                                            return true;
                                        }
                                    },
                            Component.literal("Mod")));
            player.containerMenu.setCarried(diamonds(player, 5));
            kill(player);
            require(helper, seen.size() == 1, "closes " + seen.size());
            require(helper, player.containerMenu == player.inventoryMenu, "still open");
        }
        check(helper, respawn(helper, player), 5, 0);
    }

    /** A result is not paid for: taking it out of the window lets nothing fall. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aResultTakenFromALoomAtTheDeathDoesNotFall(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        ServerPlayer next;
        try (Subscription closing = onClose(helper, player, DeathCloseGameTests::takeLoomResult)) {
            require(
                    helper,
                    bridge(helper).wrap(player).openWorkstation("minecraft:loom", "Station"),
                    "not opened");
            // Without a dye the loom computes no result, so the one written stays.
            player.containerMenu.getSlot(0).set(diamonds(player, 1));
            player.containerMenu.getSlot(2).set(diamonds(player, 1));
            player.containerMenu.getSlot(3).set(diamonds(player, 4));
            require(helper, player.containerMenu.getSlot(3).getItem().getCount() == 4, "result");
            kill(player);
            next = respawn(helper, player);
        }
        check(helper, next, 2, 0);
    }

    private static void takeLoomResult(InventoryClose closed) {
        InventoryBridge top = closed.top().orElseThrow();
        closed.player().inventory().set(0, top.get(3));
        top.set(3, NONE);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPlacedWorkbenchDropsItsGridAndCursorOnce(GameTestHelper helper) {
        workbench(helper, false, false);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aVirtualWorkbenchDropsItsGridAndCursorOnce(GameTestHelper helper) {
        workbench(helper, true, false);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPluginThatRefusesTheGridsDropLosesNothing(GameTestHelper helper) {
        workbench(helper, false, true);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theCloseComesAfterTheDeathEvent(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        List<String> order = new ArrayList<>();
        try (Subscription closing = onClose(helper, player, e -> order.add("close"));
                Subscription death = onDeath(helper, player, e -> order.add("death"))) {
            player.openMenu(chestWithFive(helper, player));
            kill(player);
        }
        require(helper, order.equals(List.of("death", "close")), "order " + order);
        leave(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aDeathHandlerThatClosesTheWindowIsHeardOnce(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        int[] closes = new int[1];
        ChestBlockEntity chest = chestWithFive(helper, player);
        try (Subscription closing = onClose(helper, player, e -> closes[0]++);
                Subscription death = onDeath(helper, player, e -> e.player().closeInventory())) {
            player.openMenu(chest);
            kill(player);
            require(helper, closes[0] == 1, "closes " + closes[0]);
        }
        require(helper, chest.countItem(Items.DIAMOND) == 5, "chest changed");
        check(helper, respawn(helper, player), 0, 0);
    }

    /**
     * A known loss, as on Paper 1.21.1 build 133 (read from {@code ServerPlayer#die}, not run
     * there): a close a death handler makes is heard before the drops, and what goes into the
     * inventory during the death event is cleared with everything the event's list does not name.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void whatACloseInsideTheDeathEventAddsIsDiscarded(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        int[] closes = new int[1];
        ChestBlockEntity chest = chestWithFive(helper, player);
        try (Subscription closing =
                        onClose(
                                helper,
                                player,
                                e -> {
                                    closes[0]++;
                                    takeFive(e);
                                });
                Subscription death = onDeath(helper, player, e -> e.player().closeInventory())) {
            player.openMenu(chest);
            kill(player);
            require(helper, closes[0] == 1, "closes " + closes[0]);
        }
        require(helper, chest.countItem(Items.DIAMOND) == 0, "left in the chest");
        check(helper, respawn(helper, player), 0, 0);
    }

    @GameTest(template = "empty", batch = RESPAWN_BATCH)
    public static void aCloseHandlerThatRespawnsLosesNothing(GameTestHelper helper) {
        respawnFromTheClose(helper, false);
    }

    // A batch of its own: the game rule must hold until the postponed respawn has run.
    @GameTest(template = "empty", batch = RESPAWN_KEEP_BATCH)
    public static void aCloseHandlerThatRespawnsKeepsEverythingOnce(GameTestHelper helper) {
        respawnFromTheClose(helper, true);
    }

    /** Two diamonds in the inventory, five in the chest; the close handler also respawns. */
    private static void respawnFromTheClose(GameTestHelper helper, boolean keep) {
        GameRules.BooleanValue rule =
                helper.getLevel().getGameRules().getRule(GameRules.RULE_KEEPINVENTORY);
        boolean before = rule.get();
        rule.set(keep, helper.getLevel().getServer());
        ServerPlayer player = join(helper);
        player.getInventory().setItem(5, diamonds(player, 2));
        int[] closes = new int[1];
        ChestBlockEntity chest = chestWithFive(helper, player);
        Subscription closing =
                onClose(
                        helper,
                        player,
                        e -> {
                            closes[0]++;
                            takeFive(e);
                            e.player().respawn();
                        });
        player.openMenu(chest);
        kill(player);
        long diedAt = helper.getTick();
        helper.succeedWhen(() -> {
            require(helper, helper.getTick() > diedAt + 3, "waiting");
            ServerPlayer next =
                    helper.getLevel().getServer().getPlayerList().getPlayer(player.getUUID());
            require(helper, next != player, "not respawned");
            closing.close();
            rule.set(before, helper.getLevel().getServer());
            int down = dropped(helper, player);
            int has = held(next);
            int left = chest.countItem(Items.DIAMOND);
            require(
                    helper,
                    closes[0] == 1 && left == 0 && down == (keep ? 0 : 7) && has == (keep ? 7 : 0),
                    "closes "
                            + closes[0]
                            + ", fallen "
                            + down
                            + ", held "
                            + has
                            + ", in the chest "
                            + left);
            leave(helper, next);
        });
    }

    /** Without a close listener the menu stays open over the death, as on NeoForge. */
    @GameTest(template = "empty", batch = BATCH)
    public static void withoutACloseListenerTheMenuStaysOpen(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        ChestBlockEntity chest = chestWithFive(helper, player);
        try (Subscription death = onDeath(helper, player, e -> {})) {
            player.openMenu(chest);
            kill(player);
        }
        require(helper, player.containerMenu != player.inventoryMenu, "menu closed");
        require(helper, chest.countItem(Items.DIAMOND) == 5, "chest changed");
        leave(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aWriteBackAfterAModTookTheKitDoesNotCopyIt(GameTestHelper helper) {
        kitDeath(helper, true, false, e -> {});
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aWriteBackAfterAPluginClearedTheDropsDoesNotCopyIt(GameTestHelper helper) {
        kitDeath(helper, false, true, e -> {});
    }

    /** A close from inside the close handler removes the menu while the event still runs. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aWriteBackInsideTheCloseHandlerDoesNotCopyIt(GameTestHelper helper) {
        kitDeath(helper, true, false, e -> e.player().closeInventory());
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aWriteBackAtAPlainDeathDoesNotCopyTheKit(GameTestHelper helper) {
        kitDeath(helper, false, false, e -> {});
    }

    /** Nothing left the window, so a saved inventory written back copies nothing. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aCloseHandlerThatRestoresASavedInventoryCopiesNothing(
            GameTestHelper helper) {
        restore(helper, false);
    }

    /**
     * The five moved from the chest fall; the restored diamond, equal to them, does not add one.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aRestoreBesideAMoveFromTheChestLetsOnlyTheMovedCountFall(
            GameTestHelper helper) {
        restore(helper, true);
    }

    private static void restore(GameTestHelper helper, boolean move) {
        ServerPlayer player = join(helper);
        ItemSnapshot saved = diamondSnapshot(helper, player, 1);
        player.getInventory().setItem(0, diamonds(player, 1));
        int[] closes = new int[1];
        ChestBlockEntity chest = chestWithFive(helper, player);
        ServerPlayer next;
        try (Subscription closing =
                onClose(
                        helper,
                        player,
                        e -> {
                            closes[0]++;
                            e.player().inventory().set(0, saved);
                            if (move) {
                                InventoryBridge top = e.top().orElseThrow();
                                e.player().inventory().set(1, top.get(0));
                                top.set(0, NONE);
                            }
                        })) {
            player.openMenu(chest);
            kill(player);
            next = respawn(helper, player);
        }
        require(helper, closes[0] == 1, "closes " + closes[0]);
        require(helper, chest.countItem(Items.DIAMOND) == (move ? 0 : 5), "chest");
        check(helper, next, move ? 6 : 1, 0);
    }

    /**
     * The grid a removal drops did not leave the window by the handler: copies of it do not fall.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aRestoreAfterAGridDroppedByACloseCopiesNothing(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        ItemSnapshot nine = diamondSnapshot(helper, player, 9);
        ServerPlayer next;
        try (Subscription closing =
                onClose(
                        helper,
                        player,
                        e -> {
                            e.player().closeInventory();
                            e.player().inventory().set(0, nine);
                        })) {
            require(
                    helper,
                    bridge(helper).wrap(player).openWorkstation("minecraft:crafting", "Station"),
                    "not opened");
            for (int slot = 1; slot <= 9; slot++) {
                player.containerMenu.getSlot(slot).set(diamonds(player, 1));
            }
            kill(player);
            next = respawn(helper, player);
        }
        check(helper, next, 9, 0);
    }

    /** The handler's five fall; the write-back of the removal it causes does not. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aHandlersAdditionFallsBesideAKitWrittenBack(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        player.getInventory().selected = 0;
        ItemStack kit = diamonds(player, 1);
        player.setItemInHand(InteractionHand.MAIN_HAND, kit);
        ServerPlayer next;
        try (Subscription closing =
                onClose(
                        helper,
                        player,
                        e -> {
                            e.player().inventory().set(1, e.player().cursorItem());
                            e.player().setCursorItem(NONE);
                            e.player().closeInventory();
                        })) {
            player.openMenu(kitMenu(kit));
            player.containerMenu.setCarried(diamonds(player, 5));
            kill(player);
            next = respawn(helper, player);
        }
        check(helper, next, 6, 0);
    }

    /**
     * One kit in the hand and a menu that writes a copy of it back when it is removed, as Immersive
     * Engineering's maintenance kit does. {@code modTakes} is a mod that moves the kit away in
     * {@code LivingDeathEvent}, {@code pluginTakes} a plugin that takes the drop list. The kit must
     * exist once afterwards.
     */
    private static void kitDeath(
            GameTestHelper helper,
            boolean modTakes,
            boolean pluginTakes,
            Consumer<InventoryClose> onClose) {
        ServerPlayer player = join(helper);
        player.getInventory().selected = 0;
        ItemStack kit = diamonds(player, 1);
        player.setItemInHand(InteractionHand.MAIN_HAND, kit);
        int[] taken = new int[1];
        int[] closes = new int[1];
        Consumer<LivingDeathEvent> mod =
                event -> {
                    if (modTakes && event.getEntity() == player) {
                        taken[0] += named(player.getInventory().getItem(0), player);
                        player.getInventory().setItem(0, ItemStack.EMPTY);
                    }
                };
        NeoForge.EVENT_BUS.addListener(mod);
        ServerPlayer next;
        try (Subscription closing =
                        onClose(
                                helper,
                                player,
                                e -> {
                                    closes[0]++;
                                    onClose.accept(e);
                                });
                Subscription death =
                        onDeath(
                                helper,
                                player,
                                e -> {
                                    if (pluginTakes) {
                                        for (int i = 0; i < e.drops().size(); i++) {
                                            taken[0]++;
                                            e.drops().remove(i);
                                        }
                                    }
                                })) {
            player.openMenu(kitMenu(kit));
            kill(player);
            next = respawn(helper, player);
        } finally {
            NeoForge.EVENT_BUS.unregister(mod);
        }
        int down = dropped(helper, next);
        int has = held(next);
        require(
                helper,
                taken[0] + down + has == 1,
                "taken " + taken[0] + ", fallen " + down + ", held " + has);
        require(helper, closes[0] == 1, "closes " + closes[0]);
        leave(helper, next);
        helper.succeed();
    }

    private static SimpleMenuProvider kitMenu(ItemStack kit) {
        return new SimpleMenuProvider(
                (id, inventory, who) ->
                        new AbstractContainerMenu(MenuType.GENERIC_9x1, id) {
                            @Override
                            public ItemStack quickMoveStack(Player by, int slot) {
                                return ItemStack.EMPTY;
                            }

                            @Override
                            public boolean stillValid(Player by) {
                                return true;
                            }

                            @Override
                            public void removed(Player by) {
                                super.removed(by);
                                by.setItemSlot(EquipmentSlot.MAINHAND, kit.copy());
                            }
                        },
                Component.literal("Kit"));
    }

    @GameTest(template = "empty", batch = DEFERRED_BATCH)
    public static void aDeathInsideAChunkPromotionLosesNothing(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        int[] closes = new int[1];
        ChestBlockEntity chest = chestWithFive(helper, player);
        Subscription closing =
                onClose(
                        helper,
                        player,
                        e -> {
                            closes[0]++;
                            takeFive(e);
                        });
        player.openMenu(chest);
        ChunkPromotionHookGameTests.duringPromotion(helper, () -> kill(player));
        Thread watchdog = ChunkPromotionHookGameTests.watchdog();
        long diedAt = helper.getTick();
        helper.succeedWhen(() -> {
            require(helper, helper.getTick() > diedAt + 3, "waiting");
            watchdog.interrupt();
            require(helper, closes[0] == 1, "closes " + closes[0]);
            require(helper, chest.countItem(Items.DIAMOND) == 0, "left in the chest");
            int fallen = dropped(helper, player);
            int kept = held(player);
            require(
                    helper,
                    fallen == 5 && kept == 0,
                    "fallen " + fallen + ", in the dead player " + kept);
            closing.close();
            leave(helper, player);
        });
    }

    /** Dies over a chest whose five diamonds the close handler moves to the player. */
    private static void chestDeath(
            GameTestHelper helper, java.util.function.UnaryOperator<ServerPlayer> after) {
        ServerPlayer player = join(helper);
        int[] closes = new int[1];
        ChestBlockEntity chest = chestWithFive(helper, player);
        int atDeath;
        ServerPlayer next;
        try (Subscription closing =
                onClose(
                        helper,
                        player,
                        e -> {
                            closes[0]++;
                            takeFive(e);
                        })) {
            player.openMenu(chest);
            kill(player);
            atDeath = closes[0];
            next = after.apply(player);
        }
        int left = chest.countItem(Items.DIAMOND);
        int down = dropped(helper, next);
        int has = held(next);
        require(
                helper,
                down == 5 && has == 0 && left == 0,
                "fallen " + down + ", held " + has + ", in the chest " + left);
        require(helper, atDeath == 1 && closes[0] == 1, "closes " + atDeath + "/" + closes[0]);
        leave(helper, next);
        helper.succeed();
    }

    private static void keeps(GameTestHelper helper, GameType mode) {
        ServerPlayer player = join(helper);
        player.setGameMode(mode);
        int[] closes = new int[1];
        ServerPlayer next;
        try (Subscription closing =
                onClose(
                        helper,
                        player,
                        e -> {
                            closes[0]++;
                            takeFive(e);
                        })) {
            // A spectator opens a chest through its own code, not the one of openMenu.
            ChestBlockEntity chest = chestWithFive(helper, player);
            player.setGameMode(GameType.SURVIVAL);
            player.openMenu(chest);
            player.setGameMode(mode);
            kill(player);
            next = respawn(helper, player);
        }
        require(helper, closes[0] == 1, "closes " + closes[0]);
        int kept = held(next);
        int fallen = dropped(helper, next);
        require(helper, kept == 5 && fallen == 0, "kept " + kept + ", fallen " + fallen);
        leave(helper, next);
    }

    /** Nine diamonds in the grid and three on the cursor. */
    private static void workbench(GameTestHelper helper, boolean virtual, boolean refuseDrops) {
        ServerPlayer player = join(helper);
        int[] closes = new int[1];
        ServerPlayer next;
        try (Subscription closing = onClose(helper, player, e -> closes[0]++);
                Subscription drop =
                        bridge(helper)
                                .inventoryHooks()
                                .drop()
                                .subscribe((ItemDrop e) -> {
                                    if (refuseDrops && e.player().uuid().equals(player.getUUID())) {
                                        e.cancelled(true);
                                    }
                                })) {
            if (virtual) {
                require(
                        helper,
                        bridge(helper)
                                .wrap(player)
                                .openWorkstation("minecraft:crafting", "Station"),
                        "not opened");
            } else {
                helper.setBlock(STAND.east(), Blocks.CRAFTING_TABLE);
                player.openMenu(
                        helper.getBlockState(STAND.east())
                                .getMenuProvider(
                                        helper.getLevel(), helper.absolutePos(STAND.east())));
            }
            for (int slot = 1; slot <= 9; slot++) {
                player.containerMenu.getSlot(slot).set(diamonds(player, 1));
            }
            player.containerMenu.setCarried(diamonds(player, 3));
            kill(player);
            require(helper, closes[0] == 1, "closes " + closes[0]);
            require(helper, dropped(helper, player) == 12, "fallen " + dropped(helper, player));
            next = respawn(helper, player);
        }
        require(helper, closes[0] == 1, "closes " + closes[0]);
        check(helper, next, 12, 0);
    }

    private static void check(GameTestHelper helper, ServerPlayer next, int fallen, int kept) {
        int down = dropped(helper, next);
        int has = held(next);
        require(helper, down == fallen && has == kept, "fallen " + down + ", held " + has);
        leave(helper, next);
        helper.succeed();
    }

    private static void takeFive(InventoryClose closed) {
        InventoryBridge top = closed.top().orElseThrow();
        closed.player().inventory().set(0, top.get(0));
        top.set(0, NONE);
    }

    private static ChestBlockEntity chestWithFive(GameTestHelper helper, ServerPlayer player) {
        helper.setBlock(STAND.south(), Blocks.CHEST);
        ChestBlockEntity chest = helper.getBlockEntity(STAND.south());
        chest.clearContent();
        chest.setItem(0, diamonds(player, 5));
        return chest;
    }

    private static void kill(ServerPlayer player) {
        player.hurt(player.damageSources().genericKill(), Float.MAX_VALUE);
    }

    private static ServerPlayer respawn(GameTestHelper helper, ServerPlayer player) {
        return helper.getLevel()
                .getServer()
                .getPlayerList()
                .respawn(player, false, Entity.RemovalReason.KILLED);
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

    private static Subscription onDeath(
            GameTestHelper helper, ServerPlayer player, Consumer<PlayerDeath> handler) {
        return bridge(helper)
                .entityHooks()
                .playerDeath()
                .subscribe(e -> {
                    if (e.player().uuid().equals(player.getUUID())) {
                        handler.accept(e);
                    }
                });
    }

    private static ItemStack diamonds(ServerPlayer player, int count) {
        ItemStack stack = new ItemStack(Items.DIAMOND, count);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(player.getGameProfile().getName()));
        return stack;
    }

    private static ItemSnapshot diamondSnapshot(
            GameTestHelper helper, ServerPlayer player, int count) {
        return bridge(helper).itemCodec().snapshot(diamonds(player, count));
    }

    private static int named(ItemStack stack, ServerPlayer player) {
        Component custom = stack.get(DataComponents.CUSTOM_NAME);
        return custom != null && custom.getString().equals(player.getGameProfile().getName())
                ? stack.getCount()
                : 0;
    }

    private static int held(ServerPlayer player) {
        int found = 0;
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            found += named(player.getInventory().getItem(slot), player);
        }
        return found;
    }

    private static int dropped(GameTestHelper helper, ServerPlayer player) {
        int found = 0;
        AABB around = new AABB(helper.absolutePos(STAND)).inflate(24);
        for (ItemEntity entity :
                helper.getLevel().getEntitiesOfClass(ItemEntity.class, around, e -> true)) {
            found += named(entity.getItem(), player);
        }
        return found;
    }

    private static ServerPlayer join(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-d-" + id.toString().substring(0, 8)), false);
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
        return player;
    }

    private static void leave(GameTestHelper helper, ServerPlayer player) {
        ServerPlayer live =
                helper.getLevel().getServer().getPlayerList().getPlayer(player.getUUID());
        if (live != null) {
            live.disconnect();
            helper.getLevel().getServer().getPlayerList().remove(live);
        }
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
