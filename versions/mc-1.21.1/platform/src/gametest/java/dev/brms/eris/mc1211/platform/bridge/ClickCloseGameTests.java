// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * A click or drag handler that closes the window, or opens another one, without cancelling: the
 * click must not run on the dead menu. Every case counts the player's items wherever they are.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class ClickCloseGameTests {

    private static final String BATCH = "eris_click_close";
    private static final BlockPos STAND = new BlockPos(1, 2, 1);
    private static final String ANVIL = "minecraft:anvil";

    private ClickCloseGameTests() {}

    @GameTest(template = "empty", batch = BATCH)
    public static void aShiftClickOnAResultAfterTheCloseCopiesNothing(GameTestHelper helper) {
        stationResults(helper, ClickType.QUICK_MOVE, 0);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aNumberKeyOnAResultAfterTheCloseCopiesNothing(GameTestHelper helper) {
        stationResults(helper, ClickType.SWAP, 8);
    }

    /**
     * With and without a prepare listener; with one, the handler also writes an input, so that a
     * prepare event is owed for the window it then closes.
     */
    private static void stationResults(GameTestHelper helper, ClickType type, int button) {
        ServerPlayer player = join(helper);
        for (boolean prepare : new boolean[] {false, true}) {
            for (String menu :
                    List.of(
                            ANVIL,
                            "minecraft:grindstone",
                            "minecraft:loom",
                            "minecraft:cartography_table")) {
                require(
                        helper,
                        bridge(helper).wrap(player).openWorkstation(menu, "Station"),
                        menu + " opens");
                player.experienceLevel = 30; // the anvil's price
                List<ItemStack> inputs = inputs(helper, menu);
                for (int i = 0; i < inputs.size(); i++) {
                    player.containerMenu.getSlot(i).set(inputs.get(i));
                }
                int result = menu.equals("minecraft:loom") ? 3 : 2;
                if (menu.equals("minecraft:loom")) {
                    player.containerMenu.clickMenuButton(player, 0);
                }
                require(
                        helper,
                        player.containerMenu.getSlot(result).hasItem(),
                        menu + " has no result");
                int before = inputs.stream().mapToInt(ItemStack::getCount).sum();
                AbstractContainerMenu old = player.containerMenu;
                Subscription listening =
                        prepare
                                ? bridge(helper)
                                        .inventoryHooks()
                                        .menus()
                                        .prepare()
                                        .subscribe(r -> {})
                                : null;
                try (Subscription clicks =
                        onClick(
                                helper,
                                player,
                                c -> {
                                    if (prepare) {
                                        c.top().set(0, c.top().get(0));
                                    }
                                    player.closeContainer();
                                })) {
                    player.containerMenu.clicked(result, button, type, player);
                } finally {
                    if (listening != null) {
                        listening.close();
                    }
                }
                requireItems(helper, player, old, null, before, menu + " prepare=" + prepare);
                clear(helper, player);
            }
        }
        leave(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPlainClickInAChestAfterTheCloseLosesNothing(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        SimpleContainer chest = chest(helper, player);
        // A handler that does nothing lets the click through.
        try (Subscription clicks = onClick(helper, player, c -> {})) {
            player.containerMenu.clicked(0, 0, ClickType.PICKUP, player);
            require(helper, player.containerMenu.getCarried().getCount() == 5, "not picked up");
            player.containerMenu.clicked(0, 0, ClickType.PICKUP, player);
        }
        AbstractContainerMenu old = player.containerMenu;
        try (Subscription clicks = onClick(helper, player, c -> player.closeContainer())) {
            old.clicked(0, 0, ClickType.PICKUP, player);
        }
        requireItems(helper, player, old, chest, 5, "plain click");
        require(helper, chest.getItem(0).getCount() == 5, "the chest changed");
        clear(helper, player);
        leave(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aHandlerOpeningAnotherWindowEndsTheClick(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        SimpleContainer chest = chest(helper, player);
        AbstractContainerMenu old = player.containerMenu;
        try (Subscription clicks =
                onClick(
                        helper,
                        player,
                        c -> bridge(helper).wrap(player).openWorkstation(ANVIL, "Other"))) {
            old.clicked(0, 0, ClickType.PICKUP, player);
        }
        require(
                helper,
                player.containerMenu != old && player.containerMenu != player.inventoryMenu,
                "the new window is not open");
        require(helper, !player.containerMenu.getSlot(0).hasItem(), "the new window changed");
        requireItems(helper, player, old, chest, 5, "other window");
        player.closeContainer();
        clear(helper, player);
        leave(helper, player);
        helper.succeed();
    }

    /**
     * A drag over one slot is reported as a click. The game already stops on the empty cursor, so
     * this is a guard.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aOneSlotDragAfterTheCloseLosesNothing(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        SimpleContainer chest = chest(helper, player);
        player.containerMenu.setCarried(new ItemStack(Items.DIAMOND, 10));
        AbstractContainerMenu old = player.containerMenu;
        try (Subscription clicks = onClick(helper, player, c -> player.closeContainer())) {
            drag(player, old, 0);
        }
        requireItems(helper, player, old, chest, 15, "one-slot drag");
        clear(helper, player);
        leave(helper, player);
        helper.succeed();
    }

    /**
     * The game already stops here on an empty cursor, so no item moves; the client, which predicted
     * the drag, must still be resent the menu it now has.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aDragAfterTheCloseMovesNothingAndResends(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        for (boolean reopen : new boolean[] {false, true}) {
            SimpleContainer chest = chest(helper, player);
            player.containerMenu.setCarried(new ItemStack(Items.DIAMOND, 10));
            AbstractContainerMenu old = player.containerMenu;
            var channel = (EmbeddedChannel) player.connection.getConnection().channel();
            channel.runPendingTasks();
            channel.outboundMessages().clear();
            try (Subscription drags =
                    bridge(helper)
                            .inventoryHooks()
                            .drag()
                            .subscribe(d -> {
                                if (!d.player().uuid().equals(player.getUUID())) {
                                    return;
                                }
                                if (reopen) {
                                    bridge(helper).wrap(player).openWorkstation(ANVIL, "Other");
                                } else {
                                    player.closeContainer();
                                }
                            })) {
                drag(player, old, 1, 2);
            }
            channel.runPendingTasks();
            int current = player.containerMenu.containerId;
            require(
                    helper,
                    channel.outboundMessages().stream()
                            .anyMatch(m ->
                                    m instanceof ClientboundContainerSetContentPacket c
                                            && c.getContainerId() == current),
                    "drag reopen=" + reopen + ": the player's menu was not resent");
            require(helper, chest.getItem(1).isEmpty() && chest.getItem(2).isEmpty(), "dragged");
            requireItems(helper, player, old, chest, 15, "drag reopen=" + reopen);
            player.closeContainer();
            clear(helper, player);
        }
        leave(helper, player);
        helper.succeed();
    }

    /**
     * The real packet: the game applies the client's predicted slots and cursor to the menu the
     * player has after the click, and what the server last sent must match that menu.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void theClientIsResentTheMenuItHasAfterTheClose(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        SimpleContainer chest = chest(helper, player);
        AbstractContainerMenu old = player.containerMenu;
        old.broadcastChanges();
        var channel = (EmbeddedChannel) player.connection.getConnection().channel();
        channel.runPendingTasks();
        channel.outboundMessages().clear();
        var changed = new Int2ObjectOpenHashMap<ItemStack>();
        changed.put(0, ItemStack.EMPTY);
        try (Subscription clicks = onClick(helper, player, c -> player.closeContainer())) {
            player.connection.handleContainerClick(
                    new ServerboundContainerClickPacket(
                            old.containerId,
                            old.getStateId(),
                            0,
                            0,
                            ClickType.PICKUP,
                            new ItemStack(Items.DIAMOND, 5),
                            changed));
        }
        channel.runPendingTasks();
        AbstractContainerMenu now = player.containerMenu;
        boolean resent = false;
        ItemStack cursor = null;
        for (Object message : channel.outboundMessages()) {
            if (message instanceof ClientboundContainerSetContentPacket content
                    && content.getContainerId() == now.containerId) {
                resent = true;
                cursor = content.getCarriedItem();
                for (int i = 0; i < content.getItems().size(); i++) {
                    require(
                            helper,
                            ItemStack.matches(content.getItems().get(i), now.getSlot(i).getItem()),
                            "slot " + i + " resent wrong");
                }
            } else if (message instanceof ClientboundContainerSetSlotPacket slot) {
                if (slot.getContainerId() == -1) {
                    cursor = slot.getItem();
                } else if (slot.getContainerId() == now.containerId) {
                    require(
                            helper,
                            ItemStack.matches(
                                    slot.getItem(), now.getSlot(slot.getSlot()).getItem()),
                            "slot " + slot.getSlot() + " sent wrong");
                }
            }
        }
        require(helper, resent, "the player's menu was not resent");
        require(helper, cursor != null && cursor.isEmpty(), "cursor " + cursor);
        requireItems(helper, player, old, chest, 5, "packet");
        clear(helper, player);
        leave(helper, player);
        helper.succeed();
    }

    // --- helpers -----------------------------------------------------------------------------

    private static Subscription onClick(
            GameTestHelper helper,
            ServerPlayer player,
            Consumer<dev.brms.eris.bridge.InventoryClick> handler) {
        return bridge(helper)
                .inventoryHooks()
                .click()
                .subscribe(c -> {
                    if (c.player().uuid().equals(player.getUUID())) {
                        handler.accept(c);
                    }
                });
    }

    /** A chest with 5 diamonds in its first slot, open. */
    private static SimpleContainer chest(GameTestHelper helper, ServerPlayer player) {
        SimpleContainer chest = new SimpleContainer(27);
        chest.setItem(0, new ItemStack(Items.DIAMOND, 5));
        player.openMenu(
                new SimpleMenuProvider(
                        (id, inventory, viewer) -> ChestMenu.threeRows(id, inventory, chest),
                        Component.literal("Chest")));
        require(helper, player.containerMenu instanceof ChestMenu, "the chest opens");
        return chest;
    }

    /** A left drag of the cursor over {@code slots}: start, one packet per slot, end. */
    private static void drag(ServerPlayer player, AbstractContainerMenu menu, int... slots) {
        menu.clicked(
                -999, AbstractContainerMenu.getQuickcraftMask(0, 0), ClickType.QUICK_CRAFT, player);
        for (int slot : slots) {
            menu.clicked(
                    slot,
                    AbstractContainerMenu.getQuickcraftMask(1, 0),
                    ClickType.QUICK_CRAFT,
                    player);
        }
        menu.clicked(
                -999, AbstractContainerMenu.getQuickcraftMask(2, 0), ClickType.QUICK_CRAFT, player);
    }

    private static List<ItemStack> inputs(GameTestHelper helper, String menu) {
        if (menu.equals(ANVIL)) {
            ItemStack sword = new ItemStack(Items.IRON_SWORD);
            sword.setDamageValue(200);
            return List.of(sword, new ItemStack(Items.IRON_INGOT, 6));
        }
        if (menu.equals("minecraft:grindstone")) {
            ItemStack sword = new ItemStack(Items.IRON_SWORD);
            sword.enchant(
                    helper.getLevel()
                            .registryAccess()
                            .registryOrThrow(Registries.ENCHANTMENT)
                            .getHolderOrThrow(Enchantments.SHARPNESS),
                    2);
            return List.of(sword);
        }
        if (menu.equals("minecraft:cartography_table")) {
            return List.of(
                    MapItem.create(helper.getLevel(), 0, 0, (byte) 0, false, false),
                    new ItemStack(Items.MAP));
        }
        return List.of(
                new ItemStack(Items.WHITE_BANNER, 2),
                new ItemStack(Items.RED_DYE, 2),
                new ItemStack(Items.FLOWER_BANNER_PATTERN));
    }

    /**
     * The inventory, the live cursor, the ground and {@code chest} hold {@code expected} items, and
     * nothing is left on the cursor of the dead menu. A station's inputs are back with the player,
     * so its dead slots are not counted.
     */
    private static void requireItems(
            GameTestHelper helper,
            ServerPlayer player,
            AbstractContainerMenu old,
            SimpleContainer chest,
            int expected,
            String what) {
        int found = player.containerMenu.getCarried().getCount();
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            found += player.getInventory().getItem(i).getCount();
        }
        for (ItemEntity entity : ground(helper)) {
            found += entity.getItem().getCount();
        }
        if (chest != null) {
            for (int i = 0; i < chest.getContainerSize(); i++) {
                found += chest.getItem(i).getCount();
            }
        }
        require(
                helper,
                old.getCarried().isEmpty(),
                what + ": on the dead cursor " + old.getCarried());
        require(helper, found == expected, what + ": " + expected + " items -> " + found);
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
                        new GameProfile(id, "eris-c-" + id.toString().substring(0, 8)), false);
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
