// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.ItemDrop;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.BrewingStandMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * A plugin that cancels a drop, or closes the window from the drop event, loses and copies nothing.
 * The gold ingots on the cursor are the items every case counts.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class DropReturnGameTests {

    private static final String BATCH = "eris_drop_return";
    private static final BlockPos STAND = new BlockPos(1, 2, 1);

    private DropReturnGameTests() {}

    @GameTest(template = "empty", batch = BATCH)
    public static void aCancelledClickOutsideWithAFullInventoryKeepsTheCursor(
            GameTestHelper helper) {
        ServerPlayer player = join(helper);
        for (boolean chest : new boolean[] {false, true}) {
            for (int button = 0; button < 2; button++) {
                for (int count : new int[] {1, 7}) {
                    fill(player);
                    if (chest) {
                        chest(player);
                    }
                    player.containerMenu.setCarried(gold(count));
                    String what = "chest=" + chest + " button=" + button + " count=" + count;
                    int events;
                    try (Drops drops = drops(helper, player, d -> d.cancelled(true))) {
                        player.containerMenu.clicked(-999, button, ClickType.PICKUP, player);
                        events = drops.seen.size();
                    }
                    require(helper, events == 1, what + ": " + events + " events");
                    require(
                            helper,
                            player.containerMenu.getCarried().getCount() == count,
                            what + ": cursor " + player.containerMenu.getCarried());
                    requireGold(helper, player, null, count, what);
                    player.closeContainer();
                    clear(helper, player);
                }
            }
        }
        leave(helper, player);
        helper.succeed();
    }

    /** A thrown slot item that no longer fits the inventory stays on the free cursor. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aCancelledThrowFromASlotWithAFullInventoryLosesNothing(
            GameTestHelper helper) {
        ServerPlayer player = join(helper);
        for (int button = 0; button < 2; button++) {
            fill(player);
            SimpleContainer chest = chest(player);
            chest.setItem(0, gold(5));
            int events;
            try (Drops drops = drops(helper, player, d -> d.cancelled(true))) {
                player.containerMenu.clicked(0, button, ClickType.THROW, player);
                events = drops.seen.size();
            }
            require(helper, events == 1, "button " + button + ": " + events + " events");
            require(helper, ground(helper).isEmpty(), "button " + button + ": on the ground");
            requireGold(helper, player, chest, 5, "throw button " + button);
            player.closeContainer();
            clear(helper, player);
        }
        leave(helper, player);
        helper.succeed();
    }

    /** A number key over a slot of one item drops what the inventory cannot take back. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aCancelledSwapOverflowWithAFullInventoryLosesNothing(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        fill(player);
        player.getInventory().setItem(0, new ItemStack(Items.GLASS_BOTTLE, 2));
        SimpleContainer stand = new SimpleContainer(5);
        stand.setItem(0, new ItemStack(Items.POTION));
        player.openMenu(
                new SimpleMenuProvider(
                        (id, inventory, viewer) ->
                                new BrewingStandMenu(
                                        id, inventory, stand, new SimpleContainerData(2)),
                        Component.literal("Stand")));
        int events;
        try (Drops drops = drops(helper, player, d -> d.cancelled(true))) {
            player.containerMenu.clicked(0, 0, ClickType.SWAP, player);
            events = drops.seen.size();
        }
        require(helper, events == 1, events + " events");
        require(
                helper,
                player.containerMenu.getCarried().is(Items.POTION),
                "cursor " + player.containerMenu.getCarried());
        player.containerMenu.setCarried(ItemStack.EMPTY);
        player.closeContainer();
        clear(helper, player);
        leave(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void closingFromTheDropEventCopiesNothing(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        for (boolean full : new boolean[] {false, true}) {
            for (boolean chest : new boolean[] {false, true}) {
                for (int button = 0; button < 2; button++) {
                    for (boolean cancel : new boolean[] {false, true}) {
                        if (full) {
                            fill(player);
                        }
                        if (chest) {
                            chest(player);
                        }
                        player.containerMenu.setCarried(gold(7));
                        String what =
                                "full="
                                        + full
                                        + " chest="
                                        + chest
                                        + " button="
                                        + button
                                        + " cancel="
                                        + cancel;
                        int events;
                        try (Drops drops =
                                drops(
                                        helper,
                                        player,
                                        d -> {
                                            player.closeContainer();
                                            d.cancelled(cancel);
                                        })) {
                            player.containerMenu.clicked(-999, button, ClickType.PICKUP, player);
                            events = drops.seen.size();
                        }
                        require(helper, events <= 2, what + ": " + events + " events");
                        requireGold(helper, player, null, 7, what);
                        player.closeContainer();
                        clear(helper, player);
                    }
                }
            }
        }
        leave(helper, player);
        helper.succeed();
    }

    /**
     * The window's own items go back while the handler's close runs, inside the click: they must
     * not land on the cursor of the window that is closing.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void itemsReturnedByTheCloseInsideADropAreNotStranded(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        fill(player);
        player.openMenu(
                new SimpleMenuProvider(
                        (id, inventory, viewer) ->
                                new CraftingMenu(
                                        id,
                                        inventory,
                                        ContainerLevelAccess.create(
                                                viewer.level(), viewer.blockPosition())),
                        Component.literal("Table")));
        var table = player.containerMenu;
        table.getSlot(1).set(gold(3));
        table.setCarried(gold(7));
        try (Drops drops =
                drops(
                        helper,
                        player,
                        d -> {
                            player.closeContainer();
                            d.cancelled(true);
                        })) {
            table.clicked(-999, 0, ClickType.PICKUP, player);
        }
        require(helper, table.getCarried().isEmpty(), "dead cursor " + table.getCarried());
        requireGold(helper, player, null, 10, "table");
        clear(helper, player);
        leave(helper, player);
        helper.succeed();
    }

    /** The close itself drops the cursor and the crafting grid; the plugin cancels both. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aCancelledDropOfAClosingWindowStaysForItsOwner(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        for (boolean closeAgain : new boolean[] {false, true}) {
            fill(player);
            player.inventoryMenu.getSlot(1).set(gold(3));
            player.containerMenu.setCarried(gold(7));
            int events;
            try (Drops drops =
                    drops(
                            helper,
                            player,
                            d -> {
                                if (closeAgain) {
                                    player.closeContainer();
                                }
                                d.cancelled(true);
                            })) {
                player.closeContainer();
                events = drops.seen.size();
            }
            require(helper, events == 2, "closeAgain=" + closeAgain + ": " + events + " events");
            requireGold(helper, player, null, 10, "close again=" + closeAgain);
            for (ItemEntity entity : ground(helper)) {
                require(
                        helper,
                        player.getUUID().equals(entity.getTarget()),
                        "anyone may pick up " + entity.getItem());
            }
            clear(helper, player);
        }
        leave(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void cancelledThrowKeysWithAFullInventoryKeepTheHeldStack(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        for (boolean all : new boolean[] {false, true}) {
            fill(player);
            player.getInventory().setItem(0, gold(7));
            int events;
            try (Drops drops = drops(helper, player, d -> d.cancelled(true))) {
                player.drop(all);
                events = drops.seen.size();
            }
            require(helper, events == 1, "all=" + all + ": " + events + " events");
            require(
                    helper,
                    player.getInventory().getItem(0).getCount() == 7,
                    "all=" + all + ": held " + player.getInventory().getItem(0));
            requireGold(helper, player, null, 7, "throw key all=" + all);
            clear(helper, player);
        }
        leave(helper, player);
        helper.succeed();
    }

    /** As on Paper, the cursor is already empty when the plugin is asked. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aCursorSetByTheHandlerStays(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        chest(player);
        player.containerMenu.setCarried(gold(7));
        List<ItemStack> cursors = new ArrayList<>();
        try (Drops drops =
                drops(
                        helper,
                        player,
                        d -> {
                            cursors.add(player.containerMenu.getCarried().copy());
                            player.containerMenu.setCarried(new ItemStack(Items.DIRT, 2));
                        })) {
            player.containerMenu.clicked(-999, 0, ClickType.PICKUP, player);
        }
        require(helper, cursors.size() == 1 && cursors.get(0).isEmpty(), "cursor " + cursors);
        require(
                helper,
                player.containerMenu.getCarried().is(Items.DIRT),
                "cursor after " + player.containerMenu.getCarried());
        requireGold(helper, player, null, 7, "handler cursor");
        player.containerMenu.setCarried(ItemStack.EMPTY);
        player.closeContainer();
        clear(helper, player);
        leave(helper, player);
        helper.succeed();
    }

    /** The creative client made the stack up: as on Paper, what does not fit is gone. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aCancelledCreativeDropWithAFullInventoryIsNotThrown(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        player.setGameMode(GameType.CREATIVE);
        fill(player);
        int events;
        try (Drops drops = drops(helper, player, d -> d.cancelled(true))) {
            player.connection.handleSetCreativeModeSlot(
                    new ServerboundSetCreativeModeSlotPacket(-1, gold(7)));
            events = drops.seen.size();
        }
        require(helper, events == 1, events + " events");
        require(helper, ground(helper).isEmpty(), "thrown " + ground(helper));
        require(helper, player.containerMenu.getCarried().isEmpty(), "on the cursor");
        clear(helper, player);
        leave(helper, player);
        helper.succeed();
    }

    /** A plugin that wipes the player while being asked: the thrown stack exists exactly once. */
    @GameTest(template = "empty", batch = BATCH)
    public static void clearingTheInventoryFromTheDropEventCopiesNothing(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        for (boolean cancel : new boolean[] {false, true}) {
            // Outside left click, outside right click, throw key.
            for (int way = 0; way < 3; way++) {
                if (way == 2) {
                    player.getInventory().setItem(player.getInventory().selected, gold(7));
                } else {
                    player.containerMenu.setCarried(gold(7));
                }
                String what = "cancel=" + cancel + " way=" + way;
                try (Drops drops =
                        drops(
                                helper,
                                player,
                                d -> {
                                    player.getInventory().clearContent();
                                    player.containerMenu.setCarried(ItemStack.EMPTY);
                                    d.cancelled(cancel);
                                })) {
                    if (way == 2) {
                        player.drop(false);
                    } else {
                        player.containerMenu.clicked(-999, way, ClickType.PICKUP, player);
                    }
                    require(helper, drops.seen.size() == 1, what + ": " + drops.seen.size());
                }
                requireGold(helper, player, null, way == 0 ? 7 : 1, what);
                clear(helper, player);
            }
        }
        leave(helper, player);
        helper.succeed();
    }

    /** The item {@code /give} animates is not real: cancelling must not hand out another. */
    @GameTest(template = "empty", batch = BATCH)
    public static void cancellingDropsDoesNotDoubleAGive(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        try (Drops drops = drops(helper, player, d -> d.cancelled(true))) {
            var server = helper.getLevel().getServer();
            server.getCommands()
                    .performPrefixedCommand(
                            server.createCommandSourceStack().withSuppressedOutput(),
                            "give " + player.getGameProfile().getName() + " minecraft:gold_ingot");
        }
        // The animated item on the ground is a picture: only the inventory counts.
        ground(helper).forEach(ItemEntity::discard);
        requireGold(helper, player, null, 1, "give");
        clear(helper, player);
        leave(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aCancelledDropOfAKilledPlayerStaysInTheWorld(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        player.containerMenu.setCarried(gold(7));
        try (Drops drops =
                drops(
                        helper,
                        player,
                        d -> {
                            player.setHealth(0);
                            d.cancelled(true);
                        })) {
            player.containerMenu.clicked(-999, 0, ClickType.PICKUP, player);
        }
        requireGold(helper, player, null, 7, "killed");
        require(helper, ground(helper).size() == 1, "not on the ground");
        player.setHealth(20);
        clear(helper, player);
        leave(helper, player);
        helper.succeed();
    }

    /**
     * Changing dimension removes the player for a moment and the game drops the cursor and the
     * grid; a plugin that cancels those drops leaves them with the healthy player.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aCancelledDropOfAChangeOfDimensionStaysWithThePlayer(GameTestHelper helper) {
        for (boolean chest : new boolean[] {false, true}) {
            ServerPlayer player = join(helper);
            ServerLevel nether = helper.getLevel().getServer().getLevel(Level.NETHER);
            if (chest) {
                chest(player);
            } else {
                player.inventoryMenu.getSlot(1).set(gold(3));
            }
            player.containerMenu.setCarried(gold(7));
            try (Drops drops = drops(helper, player, d -> d.cancelled(true))) {
                player.teleportTo(nether, 100000.5, 200, 100000.5, 0f, 0f);
                require(helper, !drops.seen.isEmpty(), "chest=" + chest + ": no drop event");
            }
            require(helper, ground(helper).isEmpty(), "chest=" + chest + ": left behind");
            requireGold(helper, player, null, chest ? 7 : 10, "dimension chest=" + chest);
            clear(helper, player);
            leave(helper, player);
        }
        helper.succeed();
    }

    /** Leaving the End removes the player and then respawns it with everything. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aCancelledDropOfLeavingTheEndStaysWithThePlayer(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        player.inventoryMenu.getSlot(1).set(gold(3));
        player.containerMenu.setCarried(gold(7));
        try (Drops drops = drops(helper, player, d -> d.cancelled(true))) {
            player.showEndCredits();
        }
        require(helper, ground(helper).isEmpty(), "left behind");
        ServerPlayer next =
                helper.getLevel()
                        .getServer()
                        .getPlayerList()
                        .respawn(player, true, Entity.RemovalReason.CHANGED_DIMENSION);
        requireGold(helper, next, null, 10, "end");
        clear(helper, next);
        leave(helper, next);
        helper.succeed();
    }

    /**
     * A handler kills the player and respawns it before cancelling: the object that dropped is no
     * longer the player.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aCancelledDropAfterARespawnReachesTheNewPlayer(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        var rule = server.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY);
        boolean before = rule.get();
        try {
            for (boolean keep : new boolean[] {true, false}) {
                rule.set(keep, server);
                ServerPlayer player = join(helper);
                player.containerMenu.setCarried(gold(7));
                ServerPlayer[] next = new ServerPlayer[1];
                // The death site is no longer near a player, so the area search cannot be trusted:
                // the thrown entity is taken as it joins.
                List<ItemEntity> thrown = new ArrayList<>();
                Consumer<EntityJoinLevelEvent> joins =
                        event -> {
                            if (event.getEntity() instanceof ItemEntity item
                                    && item.getItem().is(Items.GOLD_INGOT)) {
                                thrown.add(item);
                            }
                        };
                NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent.class, joins);
                try (Drops drops =
                        drops(
                                helper,
                                player,
                                d -> {
                                    player.setHealth(0);
                                    next[0] =
                                            server.getPlayerList()
                                                    .respawn(
                                                            player,
                                                            false,
                                                            Entity.RemovalReason.KILLED);
                                    d.cancelled(true);
                                })) {
                    player.containerMenu.clicked(-999, 0, ClickType.PICKUP, player);
                }
                NeoForge.EVENT_BUS.unregister(joins);
                require(helper, next[0] != null && next[0] != player, "no respawn");
                // With the rule the new player holds it, without it the world does.
                if (keep) {
                    require(helper, thrown.isEmpty(), "keep: thrown " + thrown);
                    requireGold(helper, next[0], null, 7, "respawn keep");
                } else {
                    require(helper, thrown.size() == 1, "thrown " + thrown);
                    ItemEntity item = thrown.get(0);
                    require(
                            helper,
                            !item.isRemoved()
                                    && item.getItem().getCount() == 7
                                    && item.level() == helper.getLevel()
                                    && item.position().distanceTo(player.position()) < 8
                                    && player.getUUID().equals(item.getTarget()),
                            "lost or elsewhere " + item);
                    requireGold(helper, next[0], null, 0, "respawn without keep");
                    item.discard();
                }
                clear(helper, next[0]);
                leave(helper, next[0]);
            }
        } finally {
            rule.set(before, server);
        }
        helper.succeed();
    }

    /**
     * A handler moves the player to another dimension and lets the drop happen. The game then adds
     * the entity, built at the old place, to the new level, as Paper does: it is not lost.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 4000)
    public static void aDropAfterADimensionChangeIsInTheNewLevel(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        ServerLevel nether = helper.getLevel().getServer().getLevel(Level.NETHER);
        player.containerMenu.setCarried(gold(7));
        UUID[] thrown = new UUID[1];
        try (Drops drops =
                drops(
                        helper,
                        player,
                        d -> {
                            thrown[0] = d.itemEntity().uuid();
                            player.teleportTo(nether, 100000.5, 200, 100000.5, 0f, 0f);
                        })) {
            player.containerMenu.clicked(-999, 0, ClickType.PICKUP, player);
        }
        require(helper, thrown[0] != null, "no drop event");
        BlockPos at = helper.absolutePos(STAND);
        // The throw flies a few blocks: the chunks around must tick too.
        force(nether, at, true);
        // The chunk and its entity section load over several ticks.
        helper.succeedWhen(() -> {
            var found = nether.getEntity(thrown[0]);
            if (!(found instanceof ItemEntity item) || item.tickCount < 5) {
                throw new net.minecraft.gametest.framework.GameTestAssertException(
                        "not ticking in the nether: " + found);
            }
            require(helper, helper.getLevel().getEntity(thrown[0]) == null, "in both");
            require(helper, item.getItem().getCount() == 7, "count " + item.getItem());
            // Whoever gets there picks it up.
            player.teleportTo(nether, item.getX(), item.getY(), item.getZ(), 0f, 0f);
            item.setNoPickUpDelay();
            item.playerTouch(player);
            require(helper, item.isRemoved(), "not picked up");
            requireGold(helper, player, null, 7, "picked up");
            force(nether, at, false);
            leave(helper, player);
        });
    }

    // --- helpers -----------------------------------------------------------------------------

    private static void force(ServerLevel level, BlockPos at, boolean on) {
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                level.setChunkForced((at.getX() >> 4) + x, (at.getZ() >> 4) + z, on);
            }
        }
    }

    private static final class Drops implements AutoCloseable {

        final List<ItemDrop> seen = new ArrayList<>();
        Subscription subscription;

        @Override
        public void close() {
            subscription.close();
        }
    }

    private static Drops drops(
            GameTestHelper helper, ServerPlayer player, Consumer<ItemDrop> handler) {
        Drops drops = new Drops();
        drops.subscription =
                bridge(helper)
                        .inventoryHooks()
                        .drop()
                        .subscribe((ItemDrop drop) -> {
                            if (drop.player().uuid().equals(player.getUUID())) {
                                drops.seen.add(drop);
                                // A recursion must fail the test, not run out the entity ids.
                                if (drops.seen.size() < 20) {
                                    handler.accept(drop);
                                }
                            }
                        });
        return drops;
    }

    private static ItemStack gold(int count) {
        return new ItemStack(Items.GOLD_INGOT, count);
    }

    /** Every storage slot holds stone, the held one too. */
    private static void fill(ServerPlayer player) {
        for (int i = 0; i < 36; i++) {
            player.getInventory().setItem(i, new ItemStack(Items.STONE, 64));
        }
    }

    private static SimpleContainer chest(ServerPlayer player) {
        SimpleContainer chest = new SimpleContainer(27);
        player.openMenu(
                new SimpleMenuProvider(
                        (id, inventory, viewer) -> ChestMenu.threeRows(id, inventory, chest),
                        Component.literal("Chest")));
        return chest;
    }

    /** The gold the player and the ground hold, and no stack object held twice. */
    private static void requireGold(
            GameTestHelper helper,
            ServerPlayer player,
            SimpleContainer chest,
            int expected,
            String what) {
        List<ItemStack> held = new ArrayList<>();
        held.add(player.containerMenu.getCarried());
        if (player.containerMenu != player.inventoryMenu) {
            held.add(player.inventoryMenu.getCarried());
        }
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            held.add(player.getInventory().getItem(i));
        }
        for (int i = 1; i < 5; i++) {
            held.add(player.inventoryMenu.getSlot(i).getItem());
        }
        if (chest != null) {
            for (int i = 0; i < chest.getContainerSize(); i++) {
                held.add(chest.getItem(i));
            }
        }
        ground(helper).forEach(entity -> held.add(entity.getItem()));
        var seen = new IdentityHashMap<ItemStack, Boolean>();
        int found = 0;
        for (ItemStack stack : held) {
            if (stack.is(Items.GOLD_INGOT)) {
                require(helper, seen.put(stack, true) == null, what + ": a stack held twice");
                found += stack.getCount();
            }
        }
        require(helper, found == expected, what + ": " + expected + " gold -> " + found);
    }

    private static List<ItemEntity> ground(GameTestHelper helper) {
        AABB around = new AABB(helper.absolutePos(STAND)).inflate(16);
        return helper.getLevel().getEntitiesOfClass(ItemEntity.class, around, e -> true);
    }

    private static void clear(GameTestHelper helper, ServerPlayer player) {
        player.containerMenu.setCarried(ItemStack.EMPTY);
        player.getInventory().clearContent();
        ground(helper).forEach(ItemEntity::discard);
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
        clear(helper, player);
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
