// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The container states of a plugin (ADR-063) over real block entities. The {@code blockstatedrive}
 * fixture plugin does one state operation per command; the game's own containers are checked here.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ContainerStateGameTests {

    private ContainerStateGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static void plugin(GameTestHelper helper, String operation, BlockPos relative) {
        BlockPos at = helper.absolutePos(relative);
        var server = helper.getLevel().getServer();
        server.getCommands()
                .performPrefixedCommand(
                        server.createCommandSourceStack(),
                        "bs " + operation + " " + at.getX() + " " + at.getY() + " " + at.getZ());
    }

    private static ItemStack marked() {
        ItemStack stack = new ItemStack(Items.DIAMOND, 5);
        CompoundTag tag = new CompoundTag();
        tag.putString("erismod:mark", "kept");
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return stack;
    }

    @GameTest(template = "empty")
    public static void theSnapshotOfADoubleChestHalfWritesThatHalfOnly(GameTestHelper helper) {
        BlockPos first = new BlockPos(1, 1, 1);
        BlockPos second = new BlockPos(2, 1, 1);
        var chest = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH);
        helper.setBlock(first, chest.setValue(ChestBlock.TYPE, ChestType.RIGHT));
        helper.setBlock(second, chest.setValue(ChestBlock.TYPE, ChestType.LEFT));
        ChestBlockEntity one = helper.getBlockEntity(first);
        ChestBlockEntity two = helper.getBlockEntity(second);
        one.setItem(1, new ItemStack(Items.EMERALD));
        two.setItem(1, new ItemStack(Items.EMERALD));

        plugin(helper, "size", first);

        require(helper, one.getItem(1).is(Items.STICK), "first half: " + one.getItem(1));
        require(helper, one.getItem(1).getCount() == 27, "snapshot size: " + one.getItem(1));
        require(helper, two.getItem(1).is(Items.EMERALD), "second half: " + two.getItem(1));
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aStackKeepsItsComponentsThroughTheSnapshot(GameTestHelper helper) {
        BlockPos at = new BlockPos(1, 1, 1);
        helper.setBlock(at, Blocks.BARREL);
        BarrelBlockEntity barrel = helper.getBlockEntity(at);
        barrel.setItem(0, marked());

        plugin(helper, "move", at);

        require(helper, barrel.getItem(0).isEmpty(), "source: " + barrel.getItem(0));
        require(
                helper,
                ItemStack.matches(barrel.getItem(2), marked()),
                "moved: " + barrel.getItem(2));

        plugin(helper, "restore", at);

        BarrelBlockEntity placed = helper.getBlockEntity(at);
        require(helper, placed != barrel, "the barrel was not placed again");
        require(
                helper,
                ItemStack.matches(placed.getItem(2), marked()),
                "restored: " + placed.getItem(2));
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void lookingAtAContainerDoesNotRollItsLoot(GameTestHelper helper) {
        BlockPos at = new BlockPos(1, 1, 1);
        helper.setBlock(at, Blocks.BARREL);
        BarrelBlockEntity barrel = helper.getBlockEntity(at);
        var table =
                ResourceKey.create(
                        Registries.LOOT_TABLE,
                        ResourceLocation.withDefaultNamespace("chests/simple_dungeon"));
        barrel.setLootTable(table, 7);

        plugin(helper, "touch", at);
        plugin(helper, "size", at);

        require(helper, table.equals(barrel.getLootTable()), "table: " + barrel.getLootTable());
        require(helper, barrel.getLootTableSeed() == 7, "seed changed");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void updatingAModContainerStateChangesNothing(GameTestHelper helper) {
        BlockPos at = new BlockPos(1, 1, 1);
        helper.setBlock(at, TestModBlocks.CRATE);
        TestModBlocks.CrateEntity crate = helper.getBlockEntity(at);
        crate.setItem(0, marked());
        var registries = helper.getLevel().registryAccess();
        CompoundTag before = crate.saveWithFullMetadata(registries);

        plugin(helper, "touch", at);

        require(helper, helper.getBlockEntity(at) == crate, "the block entity was replaced");
        CompoundTag after = crate.saveWithFullMetadata(registries);
        require(helper, before.equals(after), before + " became " + after);
        helper.succeed();
    }

    private static Container box(GameTestHelper helper, BlockPos at) {
        return helper.getBlockEntity(at);
    }

    /** A red box with a marked stack in slot 0, recoloured blue by the plugin. */
    private static void recolour(GameTestHelper helper, String operation, boolean edited) {
        BlockPos at = new BlockPos(1, 1, 1);
        helper.setBlock(at, Blocks.RED_SHULKER_BOX);
        box(helper, at).setItem(0, marked());

        plugin(helper, operation, at);

        helper.assertBlockPresent(Blocks.BLUE_SHULKER_BOX, at);
        Container blue = box(helper, at);
        require(helper, ItemStack.matches(blue.getItem(0), marked()), "slot 0: " + blue.getItem(0));
        require(helper, blue.getItem(5).is(Items.STICK) == edited, "slot 5: " + blue.getItem(5));
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void recolouringWithAnUntouchedStateKeepsTheItems(GameTestHelper helper) {
        recolour(helper, "recolour", false);
    }

    @GameTest(template = "empty")
    public static void recolouringWithAnEditedSnapshotKeepsTheItems(GameTestHelper helper) {
        recolour(helper, "recolouredit", true);
    }

    @GameTest(template = "empty")
    public static void recolouringWithALiveStateKeepsTheItems(GameTestHelper helper) {
        recolour(helper, "recolourlive", false);
    }

    @GameTest(template = "empty")
    public static void recolouringKeepsAPendingLootTable(GameTestHelper helper) {
        BlockPos at = new BlockPos(1, 1, 1);
        helper.setBlock(at, Blocks.RED_SHULKER_BOX);
        var table =
                ResourceKey.create(
                        Registries.LOOT_TABLE,
                        ResourceLocation.withDefaultNamespace("chests/simple_dungeon"));
        ShulkerBoxBlockEntity red = helper.getBlockEntity(at);
        red.setLootTable(table, 7);

        plugin(helper, "recolour", at);

        ShulkerBoxBlockEntity blue = helper.getBlockEntity(at);
        require(helper, table.equals(blue.getLootTable()), "table: " + blue.getLootTable());
        helper.succeed();
    }
}
