// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.EnchantOffers;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.InventoryClose;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.inventory.StonecutterMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Workstation windows a plugin opens without a block ({@code Player#openWorkbench} and the like):
 * what is left in them comes back to the player when they close, as on Paper. Every assertion
 * counts the stacks of one test by their unique name, wherever they are.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class WorkstationCloseGameTests {

    private static final String BATCH = "workstation_close";
    private static final BlockPos STAND = new BlockPos(1, 2, 1);
    private static final ItemSnapshot NONE = ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0);

    private WorkstationCloseGameTests() {}

    @GameTest(template = "empty", batch = BATCH)
    public static void aVirtualWorkbenchGivesItsGridBack(GameTestHelper helper) {
        closesWithoutLoss(helper, "minecraft:crafting", 1, 9);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aVirtualAnvilGivesItsInputsBack(GameTestHelper helper) {
        closesWithoutLoss(helper, "minecraft:anvil", 0, 2);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aVirtualGrindstoneGivesItsInputsBack(GameTestHelper helper) {
        closesWithoutLoss(helper, "minecraft:grindstone", 0, 2);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aVirtualSmithingTableGivesItsInputsBack(GameTestHelper helper) {
        closesWithoutLoss(helper, "minecraft:smithing", 0, 3);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aVirtualStonecutterGivesItsInputBack(GameTestHelper helper) {
        closesWithoutLoss(helper, "minecraft:stonecutter", 0, 1);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aVirtualLoomGivesItsInputsBack(GameTestHelper helper) {
        closesWithoutLoss(helper, "minecraft:loom", 0, 3);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aVirtualCartographyTableGivesItsInputsBack(GameTestHelper helper) {
        closesWithoutLoss(helper, "minecraft:cartography_table", 0, 2);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aVirtualWorkbenchCrafts(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        open(helper, player, "minecraft:crafting");
        player.containerMenu.getSlot(1).set(new ItemStack(Items.OAK_LOG));
        ItemStack result = player.containerMenu.getSlot(0).getItem();
        require(helper, result.is(Items.OAK_PLANKS) && result.getCount() == 4, "result " + result);
        leave(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theTopOfAStationIsItsInputsAndResult(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        Map<String, Integer> sizes =
                Map.of(
                        "crafting", 10,
                        "anvil", 3,
                        "grindstone", 3,
                        "smithing", 4,
                        "stonecutter", 2,
                        "loom", 4,
                        "cartography_table", 3);
        for (Map.Entry<String, Integer> station : sizes.entrySet()) {
            open(helper, player, "minecraft:" + station.getKey());
            var view = bridge(helper).wrap(player).openView();
            InventoryBridge top = view.top().orElseThrow();
            require(
                    helper,
                    top.size() == station.getValue(),
                    station.getKey() + " size " + top.size());
            require(
                    helper,
                    top.equals(bridge(helper).wrap(player).openView().top().orElseThrow()),
                    station.getKey() + ": two views differ");
            require(helper, top.viewers().size() == 1, station.getKey() + " viewers");
            player.closeContainer();
        }
        leave(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aCloseHandlerThatClearsTheGridLeavesNothing(GameTestHelper helper) {
        handled(helper, 0, e -> e.top().orElseThrow().clear(), player -> {});
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aCloseHandlerThatMovesTheGridKeepsOneOfEach(GameTestHelper helper) {
        handled(
                helper,
                9,
                e -> {
                    InventoryBridge top = e.top().orElseThrow();
                    for (int slot = 1; slot <= 9; slot++) {
                        e.player().inventory().set(slot + 8, top.get(slot));
                        top.set(slot, NONE);
                    }
                },
                player -> {});
    }

    /** The game gives the cursor back on close; a handler that takes it first keeps it. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aCloseHandlerSeesTheCursor(GameTestHelper helper) {
        int[] seen = new int[1];
        handled(
                helper,
                9,
                e -> {
                    seen[0] = e.player().cursorItem().count();
                    e.player().setCursorItem(NONE);
                },
                player -> player.containerMenu.setCarried(diamonds(name(player), 3)));
        require(helper, seen[0] == 3, "cursor seen " + seen[0]);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theCursorComesBackOnClose(GameTestHelper helper) {
        handled(
                helper,
                12,
                e -> {},
                player -> player.containerMenu.setCarried(diamonds(name(player), 3)));
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aCloseFromInsideTheHandlerFiresOnce(GameTestHelper helper) {
        handled(helper, 9, e -> e.player().closeInventory(), player -> {});
    }

    /** As on Paper, a menu a close handler opens is closed with the one that was closing. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aMenuOpenedByTheCloseHandlerIsClosed(GameTestHelper helper) {
        handled(
                helper,
                9,
                e -> e.player().openWorkstation("minecraft:anvil", "Again"),
                player -> {});
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anOpenOverAHandlerThatOpensLosesNothing(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        boolean[] first = {true};
        open(helper, player, "minecraft:crafting");
        fill(player, 9);
        try (Subscription closing =
                onClose(
                        helper,
                        player,
                        e -> {
                            if (first[0]) {
                                first[0] = false;
                                e.player().openWorkstation("minecraft:anvil", "Again");
                            }
                        })) {
            open(helper, player, "minecraft:stonecutter");
        }
        require(
                helper,
                player.containerMenu instanceof StonecutterMenu,
                "open menu " + player.containerMenu);
        player.closeContainer();
        require(helper, count(helper, player, name(player)) == 9, "count");
        leave(helper, player);
        helper.succeed();
    }

    /** The close handler runs while the grid is still full, once, and NeoForge's event follows. */
    @GameTest(template = "empty", batch = BATCH)
    public static void theCloseHandlerRunsBeforeTheGridReturns(GameTestHelper helper) {
        List<String> order = new ArrayList<>();
        Consumer<PlayerContainerEvent.Close> mod =
                event -> order.add("mod " + event.getContainer().getSlot(1).getItem().getCount());
        NeoForge.EVENT_BUS.addListener(mod);
        try {
            handled(
                    helper,
                    9,
                    e -> order.add("plugin " + e.top().orElseThrow().get(1).count()),
                    player -> {});
        } finally {
            NeoForge.EVENT_BUS.unregister(mod);
        }
        require(
                helper,
                order.contains("plugin 1") && order.indexOf("plugin 1") < order.indexOf("mod 0"),
                "order " + order);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aQuitWithoutACloseListenerKeepsTheGrid(GameTestHelper helper) {
        quit(helper, false);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aQuitWithACloseListenerKeepsTheGrid(GameTestHelper helper) {
        quit(helper, true);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aDeathDropsTheGridAtTheRespawn(GameTestHelper helper) {
        death(helper, null, 9);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aDeathWithACloseListenerDropsTheGrid(GameTestHelper helper) {
        death(helper, e -> {}, 9);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aDeathWithAHandlerThatClearsTheGridLeavesNothing(GameTestHelper helper) {
        death(helper, e -> e.top().orElseThrow().clear(), 0);
    }

    /** ADR-070: the current recipe and the anvil cost of a window, read and written. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aStationNamesItsRecipeAndAnvilCost(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        open(helper, player, "minecraft:crafting");
        InventoryBridge grid = bridge(helper).wrap(player).openView().top().orElseThrow();
        require(helper, grid.recipeKey().isEmpty(), "recipe " + grid.recipeKey());
        player.containerMenu.getSlot(1).set(new ItemStack(Items.OAK_LOG));
        require(
                helper,
                grid.recipeKey().equals(Optional.of("minecraft:oak_planks")),
                "recipe " + grid.recipeKey());
        require(helper, grid.holderBlock().isPresent(), "no location");
        player.containerMenu.getSlot(1).set(ItemStack.EMPTY);
        player.closeContainer();

        open(helper, player, "minecraft:anvil");
        InventoryBridge anvil = bridge(helper).wrap(player).openView().top().orElseThrow();
        var state = anvil.anvil().orElseThrow();
        state.cost(7);
        state.itemCost(2);
        require(helper, state.cost() == 7 && state.itemCost() == 2, "cost " + state.cost());
        player.closeContainer();
        state.cost(1);
        require(helper, state.cost() == 7, "written after the close: " + state.cost());
        leave(helper, player);
        helper.succeed();
    }

    /** ADR-070: the offers of an enchanting table are read and replaced. */
    @GameTest(template = "empty", batch = BATCH)
    public static void anEnchantingTableOffersCanBeReplaced(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        BlockPos table = helper.absolutePos(STAND);
        player.openMenu(
                new SimpleMenuProvider(
                        (id, inventory, who) ->
                                new EnchantmentMenu(
                                        id,
                                        inventory,
                                        ContainerLevelAccess.create(helper.getLevel(), table)),
                        Component.literal("Enchant")));
        InventoryBridge top = bridge(helper).wrap(player).openView().top().orElseThrow();
        require(helper, top.size() == 2, "size " + top.size());
        require(helper, top.holderBlock().isPresent(), "no location");
        var state = top.enchanting().orElseThrow();
        state.seed(42);
        require(helper, state.seed() == 42, "seed " + state.seed());
        List<EnchantOffers.Offer> offers =
                Arrays.asList(new EnchantOffers.Offer("minecraft:sharpness", 2, 8), null, null);
        state.offers(offers);
        require(helper, state.offers().equals(offers), "offers " + state.offers());
        player.closeContainer();
        leave(helper, player);
        helper.succeed();
    }

    /**
     * A mod's subclass of a station menu keeps the vanilla menu type and is no station: its view
     * holds one of its containers and nothing is lost when it closes.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aSubclassOfAStationMenuIsNoStation(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        player.openMenu(
                new SimpleMenuProvider(
                        (id, inventory, who) ->
                                new CraftingMenu(
                                        id,
                                        inventory,
                                        ContainerLevelAccess.create(
                                                helper.getLevel(), helper.absolutePos(STAND))) {},
                        Component.literal("Mod")));
        InventoryBridge top = bridge(helper).wrap(player).openView().top().orElseThrow();
        require(helper, top.size() != 10, "size " + top.size());
        require(helper, top.recipeKey().isEmpty() && top.anvil().isEmpty(), "station state");
        fill(player, 9);
        player.closeContainer();
        require(helper, count(helper, player, name(player)) == 9, "count");
        leave(helper, player);
        helper.succeed();
    }

    /** The one container of a subclassed enchanting menu has the size, not the state. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aSubclassOfAnEnchantingMenuHasNoState(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        player.openMenu(
                new SimpleMenuProvider(
                        (id, inventory, who) ->
                                new EnchantmentMenu(
                                        id,
                                        inventory,
                                        ContainerLevelAccess.create(
                                                helper.getLevel(), helper.absolutePos(STAND))) {},
                        Component.literal("Mod")));
        InventoryBridge top = bridge(helper).wrap(player).openView().top().orElseThrow();
        require(helper, top.enchanting().isEmpty(), "station state");
        player.closeContainer();
        leave(helper, player);
        helper.succeed();
    }

    /** A written result stays: the write must not make the menu compute it again. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aWrittenResultSlotKeepsItsStack(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        ItemSnapshot written = bridge(helper).itemCodec().snapshot(new ItemStack(Items.EMERALD, 2));
        Map<String, Integer> results =
                Map.of(
                        "crafting", 0,
                        "anvil", 2,
                        "grindstone", 2,
                        "smithing", 3,
                        "stonecutter", 1,
                        "loom", 3,
                        "cartography_table", 2);
        for (Map.Entry<String, Integer> station : results.entrySet()) {
            open(helper, player, "minecraft:" + station.getKey());
            InventoryBridge top = bridge(helper).wrap(player).openView().top().orElseThrow();
            top.set(station.getValue(), written);
            require(
                    helper,
                    top.get(station.getValue()).count() == 2,
                    station.getKey() + ": " + top.get(station.getValue()));
            top.clear();
            player.closeContainer();
        }
        leave(helper, player);
        helper.succeed();
    }

    /** Dies with a full grid, respawns, and expects one close of a listener and the diamonds. */
    private static void death(
            GameTestHelper helper, Consumer<InventoryClose> handler, int expected) {
        ServerPlayer player = join(helper);
        String name = name(player);
        open(helper, player, "minecraft:crafting");
        fill(player, 9);
        int[] closes = new int[1];
        ServerPlayer next;
        try (Subscription closing =
                handler == null
                        ? () -> {}
                        : onClose(
                                helper,
                                player,
                                e -> {
                                    closes[0]++;
                                    handler.accept(e);
                                })) {
            player.hurt(player.damageSources().genericKill(), Float.MAX_VALUE);
            require(helper, player.isDeadOrDying(), "alive");
            next =
                    helper.getLevel()
                            .getServer()
                            .getPlayerList()
                            .respawn(player, false, Entity.RemovalReason.KILLED);
        }
        require(helper, closes[0] == (handler == null ? 0 : 1), "closes " + closes[0]);
        int held = 0;
        for (ItemStack stack : next.getInventory().items) {
            held += named(stack, name) ? stack.getCount() : 0;
        }
        require(helper, held == 0, "kept by the new player " + held);
        require(
                helper,
                count(helper, next, name) == expected,
                "count " + count(helper, next, name));
        leave(helper, next);
        helper.succeed();
    }

    /** A placed table returns its grid as in the game, with and without a plugin listening. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aPlacedWorkbenchIsUnchanged(GameTestHelper helper) {
        helper.setBlock(STAND.east(), Blocks.CRAFTING_TABLE);
        for (boolean listening : new boolean[] {false, true}) {
            ServerPlayer player = join(helper);
            int[] mods = new int[1];
            Consumer<PlayerContainerEvent.Close> mod =
                    event -> mods[0] += event.getEntity() == player ? 1 : 0;
            NeoForge.EVENT_BUS.addListener(mod);
            try (Subscription closing = listening ? onClose(helper, player, e -> {}) : () -> {}) {
                player.openMenu(
                        helper.getBlockState(STAND.east())
                                .getMenuProvider(
                                        helper.getLevel(), helper.absolutePos(STAND.east())));
                fill(player, 9);
                require(helper, player.containerMenu.stillValid(player), "reachable");
                player.closeContainer();
            } finally {
                NeoForge.EVENT_BUS.unregister(mod);
            }
            require(helper, mods[0] == 1, "mod closes " + mods[0]);
            require(helper, count(helper, player, name(player)) == 9, "listening " + listening);
            leave(helper, player);
        }
        helper.succeed();
    }

    /**
     * Puts nine diamonds into a virtual workbench's grid, runs {@code before}, closes it with
     * {@code handler} listening, and expects one close and {@code expected} diamonds afterwards; 0
     * means the handler deleted them.
     */
    private static void handled(
            GameTestHelper helper,
            int expected,
            Consumer<InventoryClose> handler,
            Consumer<ServerPlayer> before) {
        ServerPlayer player = join(helper);
        open(helper, player, "minecraft:crafting");
        fill(player, 9);
        before.accept(player);
        int[] closes = new int[1];
        try (Subscription closing =
                onClose(
                        helper,
                        player,
                        e -> {
                            closes[0]++;
                            handler.accept(e);
                        })) {
            player.closeContainer();
        }
        require(helper, closes[0] == 1, "closes " + closes[0]);
        require(helper, player.containerMenu == player.inventoryMenu, "still open");
        int found = count(helper, player, name(player));
        require(helper, found == expected, "expected " + expected + ", found " + found);
        leave(helper, player);
        helper.succeed();
    }

    private static void quit(GameTestHelper helper, boolean listening) {
        ServerPlayer player = join(helper);
        String name = name(player);
        open(helper, player, "minecraft:crafting");
        fill(player, 9);
        player.containerMenu.setCarried(diamonds(name, 3));
        try (Subscription closing = listening ? onClose(helper, player, e -> {}) : () -> {}) {
            leave(helper, player);
        }
        CompoundTag saved =
                helper.getLevel().getServer().getPlayerList().load(player).orElseThrow();
        require(helper, !saved.toString().contains(name), "also saved with the player");
        int dropped = dropped(helper, name);
        require(helper, dropped == 12, "dropped " + dropped);
        helper.succeed();
    }

    private static void fill(ServerPlayer player, int slots) {
        for (int slot = 1; slot <= slots; slot++) {
            player.containerMenu.getSlot(slot).set(diamonds(name(player), 1));
        }
    }

    private static String name(ServerPlayer player) {
        return player.getGameProfile().getName();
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

    private static int dropped(GameTestHelper helper, String name) {
        int found = 0;
        AABB around = new AABB(helper.absolutePos(STAND)).inflate(24);
        for (ItemEntity entity :
                helper.getLevel().getEntitiesOfClass(ItemEntity.class, around, e -> true)) {
            found += named(entity.getItem(), name) ? entity.getItem().getCount() : 0;
        }
        return found;
    }

    /** Fills the input slots {@code from}.. with one named diamond each and closes the window. */
    private static void closesWithoutLoss(GameTestHelper helper, String menu, int from, int slots) {
        ServerPlayer player = join(helper);
        String name = player.getGameProfile().getName();
        open(helper, player, menu);
        for (int slot = from; slot < from + slots; slot++) {
            player.containerMenu.getSlot(slot).set(diamonds(name, 1));
        }
        player.closeContainer();
        int found = count(helper, player, name);
        require(helper, found == slots, "put " + slots + ", found " + found);
        leave(helper, player);
        helper.succeed();
    }

    private static void open(GameTestHelper helper, ServerPlayer player, String menu) {
        require(
                helper,
                bridge(helper).wrap(player).openWorkstation(menu, "Station")
                        && player.containerMenu != player.inventoryMenu,
                menu + " opens");
    }

    private static ItemStack diamonds(String name, int count) {
        ItemStack stack = new ItemStack(Items.DIAMOND, count);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        return stack;
    }

    private static boolean named(ItemStack stack, String name) {
        Component custom = stack.get(DataComponents.CUSTOM_NAME);
        return custom != null && custom.getString().equals(name);
    }

    /** In the inventory, on the cursor, in the open window and on the ground. */
    private static int count(GameTestHelper helper, ServerPlayer player, String name) {
        int found = 0;
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            found += named(stack, name) ? stack.getCount() : 0;
        }
        if (named(player.containerMenu.getCarried(), name)) {
            found += player.containerMenu.getCarried().getCount();
        }
        if (player.containerMenu != player.inventoryMenu) {
            for (var slot : player.containerMenu.slots) {
                if (slot.container != player.getInventory() && named(slot.getItem(), name)) {
                    found += slot.getItem().getCount();
                }
            }
        }
        return found + dropped(helper, name);
    }

    private static ServerPlayer join(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-w-" + id.toString().substring(0, 8)), false);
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
