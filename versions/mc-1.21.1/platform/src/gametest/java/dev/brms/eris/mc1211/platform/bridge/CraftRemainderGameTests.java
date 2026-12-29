// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import static dev.brms.eris.mc1211.platform.bridge.InventoryViewGameTests.bridge;
import static dev.brms.eris.mc1211.platform.bridge.InventoryViewGameTests.mockPlayer;
import static dev.brms.eris.mc1211.platform.bridge.InventoryViewGameTests.removePlayer;
import static dev.brms.eris.mc1211.platform.bridge.InventoryViewGameTests.require;
import static dev.brms.eris.mc1211.platform.bridge.InventoryViewGameTests.snapshot;

import dev.brms.eris.mc1211.platform.CraftRemainderSupport;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Taking a result a plugin put into a crafting grid that matches no recipe (ADR-070 track F0): the
 * game hands the grid's own stacks back as remaining items and would grow them.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CraftRemainderGameTests {

    private static final String BATCH = "eris_craft_remainder";

    private CraftRemainderGameTests() {}

    @GameTest(template = "empty", batch = BATCH)
    public static void aPlacedTableKeepsItsCount(GameTestHelper helper) {
        ServerPlayer player = mockPlayer(helper);
        openPlaced(helper, player);
        put(player, 1, Items.DIAMOND, 16);
        pluginResult(helper, player);
        click(player, 0, 0, ClickType.PICKUP);
        require(helper, player.containerMenu.getCarried().is(Items.EMERALD), "no result taken");
        expect(helper, player, Items.DIAMOND, 15);
        done(helper, player);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPluginTableKeepsEveryPlace(GameTestHelper helper) {
        ServerPlayer player = mockPlayer(helper);
        openVirtual(player);
        // Away from the corner, so the positioned input has an offset.
        put(player, 5, Items.DIAMOND, 16);
        put(player, 6, Items.DIAMOND, 1);
        put(player, 9, Items.DIAMOND, 3);
        pluginResult(helper, player);
        click(player, 0, 0, ClickType.PICKUP);
        expectSlot(helper, player, 5, 15);
        expectSlot(helper, player, 6, 0);
        expectSlot(helper, player, 9, 2);
        expect(helper, player, Items.DIAMOND, 17);
        done(helper, player);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aShiftClickKeepsTheCount(GameTestHelper helper) {
        ServerPlayer player = mockPlayer(helper);
        openVirtual(player);
        put(player, 1, Items.DIAMOND, 16);
        pluginResult(helper, player);
        click(player, 0, 0, ClickType.QUICK_MOVE);
        expect(helper, player, Items.EMERALD, 1);
        expect(helper, player, Items.DIAMOND, 15);
        done(helper, player);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aNumberKeyKeepsTheCount(GameTestHelper helper) {
        ServerPlayer player = mockPlayer(helper);
        openVirtual(player);
        put(player, 1, Items.DIAMOND, 16);
        pluginResult(helper, player);
        click(player, 0, 0, ClickType.SWAP);
        expect(helper, player, Items.EMERALD, 1);
        expect(helper, player, Items.DIAMOND, 15);
        done(helper, player);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aDropKeyKeepsTheCount(GameTestHelper helper) {
        ServerPlayer player = mockPlayer(helper);
        openVirtual(player);
        put(player, 1, Items.DIAMOND, 16);
        pluginResult(helper, player);
        click(player, 0, 1, ClickType.THROW);
        expect(helper, player, Items.DIAMOND, 15);
        AABB around = player.getBoundingBox().inflate(6);
        for (ItemEntity drop : helper.getLevel().getEntitiesOfClass(ItemEntity.class, around)) {
            if (drop.getItem().is(Items.EMERALD)) {
                drop.discard();
            }
        }
        done(helper, player);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void thePlayersOwnGridKeepsTheCount(GameTestHelper helper) {
        ServerPlayer player = mockPlayer(helper);
        put(player, 1, Items.DIAMOND, 16);
        // The plugin API has no view of this grid yet (ADR-070 P2): the slot is written directly.
        player.inventoryMenu.getSlot(0).set(new ItemStack(Items.EMERALD));
        click(player, 0, 0, ClickType.PICKUP);
        require(helper, player.containerMenu.getCarried().is(Items.EMERALD), "no result taken");
        expect(helper, player, Items.DIAMOND, 15);
        done(helper, player);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aMatchingRecipeIsUnchanged(GameTestHelper helper) {
        ServerPlayer player = mockPlayer(helper);
        openVirtual(player);
        put(player, 1, Items.OAK_LOG, 16);
        click(player, 0, 0, ClickType.PICKUP);
        require(
                helper,
                player.containerMenu.getCarried().is(Items.OAK_PLANKS)
                        && player.containerMenu.getCarried().getCount() == 4,
                "carried " + player.containerMenu.getCarried());
        expect(helper, player, Items.OAK_LOG, 15);
        done(helper, player);
    }

    /** A recipe with a remainder, its result replaced by the plugin: the remainder stays. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aReplacedResultKeepsTheRemainder(GameTestHelper helper) {
        ServerPlayer player = mockPlayer(helper);
        openVirtual(player);
        put(player, 1, Items.HONEY_BOTTLE, 16);
        pluginResult(helper, player);
        click(player, 0, 0, ClickType.PICKUP);
        expect(helper, player, Items.HONEY_BOTTLE, 15);
        expect(helper, player, Items.GLASS_BOTTLE, 1);
        done(helper, player);
    }

    /** Without plugins the game is left as it is, duplication included. */
    @GameTest(template = "empty", batch = BATCH)
    public static void withoutPluginsTheGameIsUnchanged(GameTestHelper helper) {
        ServerPlayer player = mockPlayer(helper);
        put(player, 1, Items.DIAMOND, 16);
        player.inventoryMenu.getSlot(0).set(new ItemStack(Items.EMERALD));
        boolean before = PlatformHooks.CRAFT_REMAINDER.active();
        PlatformHooks.CRAFT_REMAINDER.setActive(false);
        try {
            click(player, 0, 0, ClickType.PICKUP);
        } finally {
            PlatformHooks.CRAFT_REMAINDER.setActive(before);
        }
        require(helper, before, "the hook was off with plugins running");
        expect(helper, player, Items.DIAMOND, 30);
        done(helper, player);
    }

    /** A recipe that matches may hand an input stack back; only a craft without one is changed. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aMatchingRecipeMayReturnItsInput(GameTestHelper helper) {
        ItemStack log = new ItemStack(Items.OAK_LOG, 16);
        NonNullList<ItemStack> returned = NonNullList.withSize(1, log);
        CraftingInput matched = CraftingInput.of(1, 1, List.of(log));
        require(
                helper,
                CraftRemainderSupport.withoutGridStacks(returned, matched, helper.getLevel())
                        == returned,
                "a matching recipe's remainder was changed");

        ItemStack diamond = new ItemStack(Items.DIAMOND, 16);
        ItemStack bowl = new ItemStack(Items.BOWL);
        NonNullList<ItemStack> mixed = NonNullList.withSize(2, ItemStack.EMPTY);
        mixed.set(0, diamond);
        mixed.set(1, bowl);
        CraftingInput unmatched = CraftingInput.of(2, 1, List.of(diamond, diamond.copy()));
        NonNullList<ItemStack> kept =
                CraftRemainderSupport.withoutGridStacks(mixed, unmatched, helper.getLevel());
        require(
                helper,
                kept.get(0).isEmpty() && kept.get(1) == bowl && mixed.get(0) == diamond,
                "kept " + kept);
        helper.succeed();
    }

    private static void openPlaced(GameTestHelper helper, ServerPlayer player) {
        BlockPos at = new BlockPos(1, 2, 1);
        helper.setBlock(at, Blocks.CRAFTING_TABLE);
        BlockPos absolute = helper.absolutePos(at);
        player.openMenu(
                helper.getLevel()
                        .getBlockState(absolute)
                        .getMenuProvider(helper.getLevel(), absolute));
    }

    private static void openVirtual(ServerPlayer player) {
        player.openMenu(McMenus.workstation("minecraft:crafting", Component.literal("Crafting")));
    }

    private static void put(ServerPlayer player, int slot, Item item, int count) {
        player.containerMenu.getSlot(slot).set(new ItemStack(item, count));
    }

    /** Writes the result as a plugin does, through the view of the open table. */
    private static void pluginResult(GameTestHelper helper, ServerPlayer player) {
        bridge(helper)
                .wrap(player)
                .openView()
                .top()
                .orElseThrow()
                .set(0, snapshot(helper, new ItemStack(Items.EMERALD)));
        require(
                helper,
                player.containerMenu.getSlot(0).getItem().is(Items.EMERALD),
                "the result was not written");
    }

    private static void click(ServerPlayer player, int slot, int button, ClickType type) {
        player.containerMenu.clicked(slot, button, type, player);
    }

    private static void expectSlot(
            GameTestHelper helper, ServerPlayer player, int slot, int count) {
        ItemStack stack = player.containerMenu.getSlot(slot).getItem();
        require(helper, stack.getCount() == count, "slot " + slot + " holds " + stack);
    }

    /** Counts {@code item} in the grid, the player's inventory and the cursor. */
    private static void expect(GameTestHelper helper, ServerPlayer player, Item item, int count) {
        AbstractContainerMenu menu = player.containerMenu;
        int found = menu.getCarried().is(item) ? menu.getCarried().getCount() : 0;
        for (int index = 0; index < player.getInventory().getContainerSize(); index++) {
            ItemStack stack = player.getInventory().getItem(index);
            found += stack.is(item) ? stack.getCount() : 0;
        }
        // The grid: the slots that are neither the result nor the player's.
        for (Slot slot : menu.slots) {
            if (slot.index != 0 && slot.container != player.getInventory()) {
                found += slot.getItem().is(item) ? slot.getItem().getCount() : 0;
            }
        }
        require(helper, found == count, "expected " + count + " " + item + ", found " + found);
    }

    private static void done(GameTestHelper helper, ServerPlayer player) {
        player.containerMenu.setCarried(ItemStack.EMPTY);
        for (int slot = 1; slot < (player.containerMenu == player.inventoryMenu ? 5 : 10); slot++) {
            player.containerMenu.getSlot(slot).set(ItemStack.EMPTY);
        }
        player.closeContainer();
        player.getInventory().clearContent();
        removePlayer(helper, player);
        helper.succeed();
    }
}
