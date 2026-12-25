// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import static dev.brms.eris.mc1211.platform.bridge.InventoryViewGameTests.bridge;
import static dev.brms.eris.mc1211.platform.bridge.InventoryViewGameTests.describe;
import static dev.brms.eris.mc1211.platform.bridge.InventoryViewGameTests.mockPlayer;
import static dev.brms.eris.mc1211.platform.bridge.InventoryViewGameTests.removePlayer;
import static dev.brms.eris.mc1211.platform.bridge.InventoryViewGameTests.require;
import static dev.brms.eris.mc1211.platform.bridge.InventoryViewGameTests.wrap;

import dev.brms.eris.bridge.BlockPlace;
import dev.brms.eris.bridge.EquipmentSlotKind;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The stack in a hand while plugins are asked about a placement, and stacks the game cannot save.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class HeldStackGameTests {

    private static final String BATCH = "eris_held_stacks";

    private HeldStackGameTests() {}

    /**
     * Places one of {@code count} planks while a listener does {@code edit} to the held object, and
     * returns what the hand holds afterwards.
     */
    @SuppressWarnings("try") // the subscription is only held open
    private static ItemStack placeWith(
            GameTestHelper helper, int count, boolean cancel, Consumer<ItemStack> edit) {
        BlockPos floor = new BlockPos(3, 1, 3);
        helper.setBlock(floor, Blocks.STONE);
        helper.setBlock(floor.above(), Blocks.AIR);
        ServerPlayer player = mockPlayer(helper);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.OAK_PLANKS, count));
        BlockPos support = helper.absolutePos(floor);
        try (Subscription place =
                bridge(helper)
                        .blocks()
                        .hooks()
                        .placeBlock()
                        .subscribe((BlockPlace e) -> {
                            edit.accept(player.getMainHandItem());
                            e.cancelled(cancel);
                        })) {
            player.gameMode.useItemOn(
                    player,
                    player.serverLevel(),
                    player.getMainHandItem(),
                    InteractionHand.MAIN_HAND,
                    new BlockHitResult(
                            Vec3.atCenterOf(support).relative(Direction.UP, 0.5),
                            Direction.UP,
                            support,
                            false));
            return player.getMainHandItem().copy();
        } finally {
            removePlayer(helper, player);
        }
    }

    private static void expectStack(
            GameTestHelper helper, String what, ItemStack stack, int count) {
        require(helper, stack.getCount() == count, what + ": " + describe(stack));
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPlacementKeepsWhatAListenerDidToTheHeldStack(GameTestHelper helper) {
        expectStack(helper, "untouched", placeWith(helper, 5, false, s -> {}), 4);
        expectStack(helper, "one taken", placeWith(helper, 5, false, s -> s.shrink(1)), 4);
        expectStack(helper, "three taken", placeWith(helper, 5, false, s -> s.shrink(3)), 2);
        expectStack(helper, "all taken", placeWith(helper, 5, false, s -> s.setCount(0)), 0);
        expectStack(helper, "refilled", placeWith(helper, 1, false, s -> s.setCount(4)), 4);
        expectStack(helper, "cancelled", placeWith(helper, 5, true, s -> s.shrink(3)), 2);
        // Paper consumes nothing from a stack its listeners changed in any way.
        ItemStack named =
                placeWith(
                        helper,
                        5,
                        false,
                        s -> s.set(DataComponents.CUSTOM_NAME, Component.literal("Used")));
        expectStack(helper, "renamed", named, 5);
        require(helper, named.has(DataComponents.CUSTOM_NAME), "the name is gone");
        helper.setBlock(new BlockPos(3, 1, 3), Blocks.AIR);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPlayerNeverHoldsAStackTheGameCannotSave(GameTestHelper helper) {
        ServerPlayer player = mockPlayer(helper);
        try {
            var wrapped = bridge(helper).wrap(player);
            wrapped.inventory().set(0, ItemSnapshot.of("minecraft:diamond", 127));
            wrapped.inventory().set(1, ItemSnapshot.of("minecraft:iron_ingot", 16));
            wrapped.inventory().set(40, ItemSnapshot.of("minecraft:gold_ingot", 200));
            wrapped.setEquipment(
                    EquipmentSlotKind.HEAD, ItemSnapshot.of("minecraft:iron_helmet", 120));
            expectStack(helper, "slot", player.getInventory().getItem(0), 99);
            expectStack(helper, "off hand", player.getOffhandItem(), 99);
            expectStack(helper, "helmet", player.getInventory().armor.get(3), 99);

            CompoundTag saved = player.saveWithoutId(new CompoundTag());
            player.getInventory().clearContent();
            player.load(saved);
            expectStack(helper, "loaded diamonds", player.getInventory().getItem(0), 99);
            expectStack(helper, "loaded iron", player.getInventory().getItem(1), 16);
        } finally {
            removePlayer(helper, player);
        }
        helper.succeed();
    }

    /** A mod's larger stack in a player's slot survives being written back, as through a view. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aLargerStackAlreadyHeldIsNotCut(GameTestHelper helper) {
        ServerPlayer player = mockPlayer(helper);
        try {
            var wrapped = bridge(helper).wrap(player);
            player.getInventory().setItem(0, new ItemStack(Items.DIAMOND, 500));
            player.getInventory().armor.set(3, new ItemStack(Items.IRON_HELMET, 300));

            wrapped.inventory().set(0, wrapped.inventory().get(0));
            wrapped.setEquipment(EquipmentSlotKind.HEAD, wrapped.equipment(EquipmentSlotKind.HEAD));

            expectStack(helper, "slot", player.getInventory().getItem(0), 500);
            expectStack(helper, "helmet", player.getInventory().armor.get(3), 300);
        } finally {
            removePlayer(helper, player);
        }
        helper.succeed();
    }

    /** Only a player is clamped: a mod's bulk storage keeps its counts. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aBulkContainerKeepsItsCounts(GameTestHelper helper) {
        SimpleContainer bulk =
                new SimpleContainer(3) {
                    @Override
                    public int getMaxStackSize() {
                        return 4096;
                    }

                    @Override
                    public void setItem(int slot, ItemStack stack) {
                        getItems().set(slot, stack);
                    }
                };
        wrap(helper, bulk).set(0, ItemSnapshot.of("minecraft:diamond", 2048));
        expectStack(helper, "bulk", bulk.getItem(0), 2048);
        helper.succeed();
    }
}
