// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.InventoryClose;
import dev.brms.eris.bridge.InventoryClose.Reason;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.TeleportReason;
import dev.brms.eris.bridge.TeleportRequest;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.horse.Horse;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * ADR-071 piece G4: every close says why, and the note of the reason does not reach any other
 * close. Each case closes once more by a mod's call right after, which must answer UNKNOWN.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings({"try", "removal"}) // held subscriptions
public final class CloseReasonGameTests {

    private static final String BATCH = "eris_close_reasons";
    private static final BlockPos CHEST = new BlockPos(1, 2, 2);

    private CloseReasonGameTests() {}

    @GameTest(template = "empty", batch = BATCH)
    public static void theCloseReasonMixinsAreApplied(GameTestHelper helper) {
        for (String mixin :
                List.of(
                        "ServerPlayerCloseReasonMixin",
                        "PlayerCloseReasonMixin",
                        "ContainerCloseReasonMixin")) {
            ServerPlayer player = InventoryViewGameTests.mockPlayer(helper);
            InventoryViewGameTests.removePlayer(helper, player);
            require(helper, MixinAudit.isApplied(mixin), mixin + " was not applied");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void everySiteTellsItsReason(GameTestHelper helper) {
        ServerPlayer player = InventoryViewGameTests.mockPlayer(helper);
        List<Reason> seen = new ArrayList<>();
        try (Subscription listening = listen(helper, player, e -> seen.add(e.reason()))) {
            open(player);
            player.connection.handleContainerClose(
                    new ServerboundContainerClosePacket(player.containerMenu.containerId));
            expect(helper, player, seen, "the client", Reason.PLAYER);

            open(player);
            wrap(helper, player).closeInventory();
            expect(helper, player, seen, "a plugin", Reason.PLUGIN);
            for (Reason given : Reason.values()) {
                open(player);
                wrap(helper, player).closeInventory(given);
                expect(helper, player, seen, "given " + given, given);
            }
            open(player);
            wrap(helper, player).closeInventory(null);
            expect(helper, player, seen, "no reason given", Reason.PLUGIN);

            for (boolean client : new boolean[] {true, false}) {
                open(player);
                player.openMenu(menu(client));
                require(helper, seen.equals(List.of(Reason.OPEN_NEW)), "open new " + seen);
                seen.clear();
                player.closeContainer();
                require(helper, seen.equals(List.of(Reason.UNKNOWN)), "after open " + seen);
                seen.clear();
            }

            Horse horse = helper.spawnWithNoFreeWill(EntityType.HORSE, new BlockPos(2, 2, 2));
            horse.setTamed(true);
            open(player);
            player.openHorseInventory(horse, horse.getInventory());
            require(helper, seen.equals(List.of(Reason.OPEN_NEW)), "horse " + seen);
            seen.clear();
            player.closeContainer();
            seen.clear();
            horse.discard();

            for (boolean full : new boolean[] {false, true}) {
                helper.setBlock(CHEST, Blocks.CHEST);
                ChestBlockEntity chest = helper.getBlockEntity(CHEST);
                player.openMenu(chest);
                helper.setBlock(CHEST, Blocks.AIR);
                if (full) {
                    // Player#tick's own test: doTick is what a connection runs.
                    player.doTick();
                } else {
                    player.tick();
                }
                expect(helper, player, seen, "gone, doTick " + full, Reason.CANT_USE);
            }

            try (Subscription cancel =
                    InventoryViewGameTests.bridge(helper)
                            .inventoryHooks()
                            .open()
                            .subscribe(e -> e.cancelled(true))) {
                open(player);
            }
            expect(helper, player, seen, "a cancelled open", Reason.PLUGIN);

            open(player);
            player.die(player.damageSources().generic());
            expect(helper, player, seen, "death", Reason.DEATH);
        } finally {
            InventoryViewGameTests.removePlayer(helper, player);
            helper.setBlock(CHEST, Blocks.AIR);
            clear(helper);
        }

        ServerPlayer leaving = InventoryViewGameTests.mockPlayer(helper);
        seen.clear();
        try (Subscription listening = listen(helper, leaving, e -> seen.add(e.reason()))) {
            open(leaving);
            InventoryViewGameTests.removePlayer(helper, leaving);
        }
        require(helper, seen.equals(List.of(Reason.DISCONNECT)), "logout " + seen);
        clear(helper);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aHandlerCannotPassAReasonOn(GameTestHelper helper) {
        ServerPlayer player = InventoryViewGameTests.mockPlayer(helper);
        ServerPlayer other = InventoryViewGameTests.mockPlayer(helper);
        List<String> seen = new ArrayList<>();
        Consumer<InventoryClose>[] next = reactions();
        try (Subscription mine =
                        listen(
                                helper,
                                player,
                                e -> {
                                    seen.add("mine " + e.reason());
                                    Consumer<InventoryClose> react = next[0];
                                    next[0] = null;
                                    if (react != null) {
                                        react.accept(e);
                                    }
                                });
                Subscription theirs =
                        listen(helper, other, e -> seen.add("theirs " + e.reason()))) {
            open(player);
            next[0] = e -> wrap(helper, player).closeInventory(Reason.UNLOADED);
            wrap(helper, player).closeInventory();
            require(helper, seen.equals(List.of("mine PLUGIN")), "close in close " + seen);
            after(helper, player, seen);

            open(player);
            next[0] = e -> open(player);
            wrap(helper, player).closeInventory();
            require(helper, seen.equals(List.of("mine PLUGIN")), "open in close " + seen);
            seen.clear();
            require(helper, player.containerMenu == player.inventoryMenu, "left open");
            after(helper, player, seen);

            open(player);
            open(other);
            next[0] = e -> other.closeContainer();
            wrap(helper, player).closeInventory();
            require(
                    helper,
                    seen.equals(List.of("mine PLUGIN", "theirs UNKNOWN")),
                    "another player " + seen);
            seen.clear();

            open(player);
            next[0] =
                    e -> {
                        throw new IllegalStateException("a handler that fails");
                    };
            wrap(helper, player).closeInventory();
            require(helper, seen.equals(List.of("mine PLUGIN")), "a throwing handler " + seen);
            after(helper, player, seen);

            // A menu that fails while it is removed, after the note was set.
            player.openMenu(failing());
            seen.clear();
            try {
                wrap(helper, player).closeInventory();
            } catch (IllegalStateException expected) {
                // the mod's own failure
            }
            player.containerMenu = player.inventoryMenu;
            after(helper, player, seen);
        } finally {
            InventoryViewGameTests.removePlayer(helper, player);
            InventoryViewGameTests.removePlayer(helper, other);
            clear(helper);
        }
        helper.succeed();
    }

    /** A close held back by a chunk promotion keeps its reason until it is delivered. */
    @GameTest(template = "empty", batch = BATCH + "_promotion", timeoutTicks = 200)
    public static void aDeferredCloseKeepsItsReason(GameTestHelper helper) {
        ServerPlayer player = InventoryViewGameTests.mockPlayer(helper);
        List<Reason> seen = new ArrayList<>();
        Subscription listening = listen(helper, player, e -> seen.add(e.reason()));
        open(player);
        ChunkPromotionHookGameTests.duringPromotion(
                helper,
                () -> {
                    wrap(helper, player).closeInventory(Reason.TELEPORT);
                    open(player);
                    player.closeContainer();
                });
        require(helper, seen.isEmpty(), "heard inside the promotion " + seen);
        helper.runAfterDelay(
                3,
                () -> {
                    listening.close();
                    InventoryViewGameTests.removePlayer(helper, player);
                    require(
                            helper,
                            seen.equals(List.of(Reason.TELEPORT, Reason.UNKNOWN)),
                            "delivered " + seen);
                    helper.succeed();
                });
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void whatTheWindowHeldIsThereOnce(GameTestHelper helper) {
        ServerPlayer player = InventoryViewGameTests.mockPlayer(helper);
        try (Subscription listening = listen(helper, player, e -> {})) {
            for (int way = 0; way < 3; way++) {
                player.getInventory().clearContent();
                clear(helper);
                player.openMenu(table(helper));
                player.containerMenu.getSlot(1).set(new ItemStack(Items.DIAMOND, 5));
                player.containerMenu.setCarried(new ItemStack(Items.EMERALD, 3));
                if (way == 0) {
                    wrap(helper, player).closeInventory();
                } else if (way == 1) {
                    open(player);
                } else {
                    wrap(helper, player).closeInventory(Reason.TELEPORT);
                }
                int diamonds = count(helper, player, Items.DIAMOND);
                int emeralds = count(helper, player, Items.EMERALD);
                require(helper, diamonds == 5 && emeralds == 3, way + " " + diamonds + emeralds);
                player.closeContainer();
            }
        } finally {
            InventoryViewGameTests.removePlayer(helper, player);
            clear(helper);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aTeleportInTheOpenEventClosesNothing(GameTestHelper helper) {
        ServerPlayer player = InventoryViewGameTests.mockPlayer(helper);
        List<Reason> seen = new ArrayList<>();
        var open = InventoryViewGameTests.bridge(helper).inventoryHooks().open();
        try (Subscription listening = listen(helper, player, e -> seen.add(e.reason()))) {
            try (Subscription moving =
                    open.subscribe(e -> teleport(helper, player, helper.getLevel()))) {
                open(player);
                require(helper, player.containerMenu != player.inventoryMenu, "window closed");
                require(helper, seen.isEmpty(), "heard " + seen);
            }
            // Afterwards the same window does close at a teleport.
            teleport(helper, player, helper.getLevel());
            require(helper, seen.equals(List.of(Reason.TELEPORT)), "later " + seen);
            seen.clear();

            try (Subscription refusing =
                    open.subscribe(e -> {
                        teleport(helper, player, helper.getLevel());
                        e.cancelled(true);
                    })) {
                open(player);
            }
            require(helper, player.containerMenu == player.inventoryMenu, "cancelled, left open");
            require(helper, seen.equals(List.of(Reason.PLUGIN)), "cancelled " + seen);
            seen.clear();

            try (Subscription closing =
                    open.subscribe(e -> {
                        wrap(helper, player).closeInventory();
                        e.cancelled(true);
                    })) {
                open(player);
            }
            require(helper, seen.equals(List.of(Reason.PLUGIN)), "closed and cancelled " + seen);
        } finally {
            InventoryViewGameTests.removePlayer(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aFailingMenuDoesNotStopATeleport(GameTestHelper helper) {
        ServerPlayer player = InventoryViewGameTests.mockPlayer(helper);
        try {
            for (boolean listened : new boolean[] {false, true}) {
                try (Subscription listening = listened ? listen(helper, player, e -> {}) : null) {
                    player.openMenu(failing());
                    teleport(helper, player, helper.getLevel());
                    require(
                            helper,
                            player.containerMenu == player.inventoryMenu,
                            "left open, listened " + listened);
                }
            }
        } finally {
            player.containerMenu = player.inventoryMenu;
            InventoryViewGameTests.removePlayer(helper, player);
        }
        helper.succeed();
    }

    /** What {@code Player#teleport} asks of the platform, with items in a grid and an anvil. */
    @GameTest(template = "empty", batch = BATCH + "_teleport")
    public static void aTeleportKeepsWhatTheWindowHeld(GameTestHelper helper) {
        ServerPlayer player = InventoryViewGameTests.mockPlayer(helper);
        ServerLevel home = helper.getLevel();
        ServerLevel nether = home.getServer().getLevel(Level.NETHER);
        try (Subscription listening = listen(helper, player, e -> {})) {
            for (boolean anvil : new boolean[] {false, true}) {
                for (ServerLevel destination : List.of(home, nether)) {
                    String what = (anvil ? "anvil to " : "grid to ") + destination.dimension();
                    player.getInventory().clearContent();
                    clear(helper);
                    player.openMenu(anvil ? anvil(helper) : table(helper));
                    player.containerMenu
                            .getSlot(anvil ? 0 : 1)
                            .set(new ItemStack(Items.DIAMOND, 5));
                    player.containerMenu
                            .getSlot(anvil ? 1 : 2)
                            .set(new ItemStack(Items.IRON_INGOT, 2));
                    player.containerMenu.setCarried(new ItemStack(Items.EMERALD, 3));

                    teleport(helper, player, destination);

                    require(helper, player.serverLevel() == destination, what + ": not moved");
                    require(helper, player.containerMenu == player.inventoryMenu, what);
                    int diamonds = count(helper, player, Items.DIAMOND);
                    int iron = count(helper, player, Items.IRON_INGOT);
                    int emeralds = count(helper, player, Items.EMERALD);
                    require(
                            helper,
                            diamonds == 5 && iron == 2 && emeralds == 3,
                            what + ": " + diamonds + " " + iron + " " + emeralds);
                    teleport(helper, player, home);
                }
            }
        } finally {
            InventoryViewGameTests.removePlayer(helper, player);
            clear(helper);
        }
        helper.succeed();
    }

    /** The binding's two calls for a plugin's {@code Player#teleport}. */
    private static void teleport(GameTestHelper helper, ServerPlayer player, ServerLevel level) {
        BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
        McPlayer wrapper = wrap(helper, player);
        wrapper.closeInventory(Reason.TELEPORT);
        LocationRecord to =
                new LocationRecord(
                        level.dimension().location().toString(),
                        at.getX() + 0.5,
                        at.getY(),
                        at.getZ() + 0.5,
                        0,
                        0);
        require(
                helper,
                wrapper.teleport(new TeleportRequest(to, TeleportReason.PLUGIN, false, false)),
                "teleport refused");
    }

    private static MenuProvider anvil(GameTestHelper helper) {
        helper.setBlock(CHEST, Blocks.ANVIL);
        return new SimpleMenuProvider(
                (id, inventory, p) ->
                        new AnvilMenu(
                                id,
                                inventory,
                                ContainerLevelAccess.create(
                                        helper.getLevel(), helper.absolutePos(CHEST))),
                Component.literal("anvil"));
    }

    @SuppressWarnings("unchecked")
    private static Consumer<InventoryClose>[] reactions() {
        return (Consumer<InventoryClose>[]) new Consumer<?>[1];
    }

    /** A mod's close of another window right after: nothing of the last reason stays. */
    private static void after(GameTestHelper helper, ServerPlayer player, List<String> seen) {
        seen.clear();
        open(player);
        seen.clear();
        player.closeContainer();
        require(helper, seen.equals(List.of("mine UNKNOWN")), "left over " + seen);
        seen.clear();
    }

    private static void expect(
            GameTestHelper helper,
            ServerPlayer player,
            List<Reason> seen,
            String what,
            Reason reason) {
        require(helper, seen.equals(List.of(reason)), what + ": " + seen);
        seen.clear();
        // The dead and the logged out are not asked again.
        if (player.isAlive() && !player.isRemoved()) {
            open(player);
            seen.clear();
            player.closeContainer();
            require(helper, seen.equals(List.of(Reason.UNKNOWN)), what + ", then " + seen);
            seen.clear();
        }
    }

    /** A chest menu; with {@code false} the old window is closed without telling the client. */
    private static MenuProvider menu(boolean clientCloses) {
        MenuProvider plain =
                new SimpleMenuProvider(
                        (id, inventory, p) ->
                                ChestMenu.threeRows(id, inventory, new SimpleContainer(27)),
                        Component.literal("chest"));
        return new MenuProvider() {
            @Override
            public Component getDisplayName() {
                return plain.getDisplayName();
            }

            @Override
            public AbstractContainerMenu createMenu(int id, Inventory inventory, Player player) {
                return plain.createMenu(id, inventory, player);
            }

            @Override
            public boolean shouldTriggerClientSideContainerClosingOnOpen() {
                return clientCloses;
            }
        };
    }

    private static MenuProvider failing() {
        return new SimpleMenuProvider(
                (id, inventory, p) ->
                        new ChestMenu(
                                net.minecraft.world.inventory.MenuType.GENERIC_9x1,
                                id,
                                inventory,
                                new SimpleContainer(9),
                                1) {
                            @Override
                            public void removed(Player player) {
                                throw new IllegalStateException("a menu that fails");
                            }
                        },
                Component.literal("failing"));
    }

    private static MenuProvider table(GameTestHelper helper) {
        helper.setBlock(CHEST, Blocks.CRAFTING_TABLE);
        return new SimpleMenuProvider(
                (id, inventory, p) ->
                        new CraftingMenu(
                                id,
                                inventory,
                                ContainerLevelAccess.create(
                                        helper.getLevel(), helper.absolutePos(CHEST))),
                Component.literal("table"));
    }

    private static void open(ServerPlayer player) {
        player.openMenu(menu(true));
    }

    private static McPlayer wrap(GameTestHelper helper, ServerPlayer player) {
        return (McPlayer) InventoryViewGameTests.bridge(helper).wrap(player);
    }

    private static Subscription listen(
            GameTestHelper helper, ServerPlayer player, Consumer<InventoryClose> handler) {
        return InventoryViewGameTests.bridge(helper)
                .inventoryHooks()
                .close()
                .subscribe(e -> {
                    if (e.player().uuid().equals(player.getUUID())) {
                        handler.accept(e);
                    }
                });
    }

    private static int count(
            GameTestHelper helper, ServerPlayer player, net.minecraft.world.item.Item item) {
        int found = player.getInventory().countItem(item);
        AABB around = new AABB(player.blockPosition()).inflate(8);
        for (ItemEntity drop :
                helper.getLevel().getEntitiesOfClass(ItemEntity.class, around, e -> true)) {
            if (drop.getItem().is(item)) {
                found += drop.getItem().getCount();
            }
        }
        if (player.containerMenu.getCarried().is(item)) {
            found += player.containerMenu.getCarried().getCount();
        }
        return found;
    }

    private static void clear(GameTestHelper helper) {
        AABB around = new AABB(helper.absolutePos(CHEST)).inflate(8);
        helper.getLevel()
                .getEntitiesOfClass(ItemEntity.class, around, e -> true)
                .forEach(ItemEntity::discard);
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }
}
