// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.BlockPlace;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PlacementFrames;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.Container;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** A refused placement leaves no item behind or missing (ADR-022 Amendment J). */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // the subscriptions only have to be open
public final class PlaceCancelGameTests {

    private PlaceCancelGameTests() {}

    @GameTest(template = "empty")
    public static void aRefusedHoeOnRootedDirtDropsNoRootsAndCostsNothing(GameTestHelper helper) {
        BlockPos pos = spot(helper, 0, Blocks.ROOTED_DIRT.defaultBlockState());
        ServerPlayer player = mockPlayer(helper);
        try (Subscription ignored = refuse(e -> {})) {
            useOn(player, new ItemStack(Items.IRON_HOE), pos);
            require(helper, state(helper, pos).is(Blocks.ROOTED_DIRT), "the dirt is restored");
            require(helper, drops(helper, pos).isEmpty(), "no roots: " + drops(helper, pos));
            require(helper, held(player).getDamageValue() == 0, "no damage: " + held(player));
            require(helper, MixinAudit.isApplied("PlacementContextMixin"), "mixin applied");
        } finally {
            removePlayer(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void anAcceptedHoeOnRootedDirtDropsAndWears(GameTestHelper helper) {
        BlockPos pos = spot(helper, 1, Blocks.ROOTED_DIRT.defaultBlockState());
        ServerPlayer player = mockPlayer(helper);
        int[] seen = {-1};
        try (Subscription ignored = subscribe(e -> seen[0] = held(player).getDamageValue())) {
            useOn(player, new ItemStack(Items.IRON_HOE), pos);
            require(helper, seen[0] == 0, "plugins see the tool before the use: " + seen[0]);
            require(helper, state(helper, pos).is(Blocks.DIRT), "tilled");
            require(helper, drops(helper, pos).size() == 1, "roots: " + drops(helper, pos));
            require(helper, held(player).getDamageValue() == 1, "worn: " + held(player));
        } finally {
            removePlayer(helper, player);
            drops(helper, pos).forEach(ItemEntity::discard);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aRefusedLastUseOfAToolKeepsItWhole(GameTestHelper helper) {
        BlockPos pos = spot(helper, 2, Blocks.DIRT.defaultBlockState());
        ServerPlayer player = mockPlayer(helper);
        ItemStack hoe = new ItemStack(Items.IRON_HOE);
        int last = hoe.getMaxDamage() - 1;
        hoe.setDamageValue(last);
        try (Subscription ignored = refuse(e -> {})) {
            useOn(player, hoe, pos);
            require(helper, held(player) == hoe && hoe.getCount() == 1, "kept: " + held(player));
            require(helper, hoe.getDamageValue() == last, "damage: " + hoe.getDamageValue());
        } finally {
            removePlayer(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aRefusedFlintAndSteelIsNotWorn(GameTestHelper helper) {
        BlockPos pos = spot(helper, 3, Blocks.STONE.defaultBlockState());
        ServerPlayer player = mockPlayer(helper);
        try {
            try (Subscription ignored = refuse(e -> {})) {
                useOn(player, new ItemStack(Items.FLINT_AND_STEEL), pos);
                require(helper, state(helper, pos.above()).isAir(), "no fire");
                require(helper, held(player).getDamageValue() == 0, "unworn: " + held(player));
            }
            try (Subscription ignored = subscribe(e -> {})) {
                useOn(player, new ItemStack(Items.FLINT_AND_STEEL), pos);
                require(helper, held(player).getDamageValue() == 1, "worn: " + held(player));
            }
        } finally {
            set(helper, pos.above(), Blocks.AIR.defaultBlockState());
            removePlayer(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aRefusedFilledChestSpillsNothing(GameTestHelper helper) {
        BlockPos floor = spot(helper, 4, Blocks.STONE.defaultBlockState());
        ServerPlayer player = mockPlayer(helper);
        ItemStack chest = new ItemStack(Items.CHEST);
        chest.set(
                DataComponents.CONTAINER,
                ItemContainerContents.fromItems(List.of(new ItemStack(Items.DIAMOND, 5))));
        try (Subscription ignored = refuse(e -> {})) {
            useOn(player, chest, floor);
            require(helper, state(helper, floor.above()).isAir(), "no chest");
            require(helper, drops(helper, floor).isEmpty(), "spilled: " + drops(helper, floor));
            require(
                    helper,
                    held(player).getCount() == 1
                            && held(player).has(DataComponents.CONTAINER)
                            && held(player).get(DataComponents.CONTAINER).stream()
                                            .mapToInt(ItemStack::getCount)
                                            .sum()
                                    == 5,
                    "the item keeps its contents: " + held(player));
        } finally {
            removePlayer(helper, player);
            drops(helper, floor).forEach(ItemEntity::discard);
        }
        helper.succeed();
    }

    /**
     * An item as mods write them: while it is used it takes material from another slot, gives a
     * leftover to a third, exchanges the used stack and throws something out.
     */
    @GameTest(template = "empty")
    public static void aRefusedModdedUseLeavesTheInventoryAsItWas(GameTestHelper helper) {
        BlockPos pos = spot(helper, 5, Blocks.DIRT.defaultBlockState());
        ServerPlayer player = mockPlayer(helper);
        ItemStack hoe = new ItemStack(Items.IRON_HOE);
        ItemStack material = new ItemStack(Items.COBBLESTONE, 10);
        player.getInventory().setItem(10, material);
        ItemStack other = new ItemStack(Items.APPLE, 2);
        player.getInventory().setItem(11, other);
        Consumer<BlockEvent.BlockToolModificationEvent> modded =
                moddedUse(
                        player,
                        () -> {
                            material.shrink(4);
                            player.getInventory().setItem(11, ItemStack.EMPTY);
                            player.getInventory().setItem(12, new ItemStack(Items.BOWL));
                            player.setItemInHand(
                                    InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
                            player.drop(new ItemStack(Items.FLINT), false);
                        });
        NeoForge.EVENT_BUS.addListener(BlockEvent.BlockToolModificationEvent.class, modded);
        try (Subscription ignored = refuse(e -> {})) {
            useOn(player, hoe, pos);
            var inventory = player.getInventory();
            require(helper, held(player) == hoe, "the used item is back: " + held(player));
            require(
                    helper,
                    inventory.getItem(10) == material && material.getCount() == 10,
                    "material: " + inventory.getItem(10));
            require(
                    helper,
                    inventory.getItem(11) == other && other.getCount() == 2,
                    "slot 11: " + inventory.getItem(11));
            require(helper, inventory.getItem(12).isEmpty(), "leftover: " + inventory.getItem(12));
            require(helper, drops(helper, pos).isEmpty(), "thrown: " + drops(helper, pos));
        } finally {
            NeoForge.EVENT_BUS.unregister(modded);
            removePlayer(helper, player);
            drops(helper, pos).forEach(ItemEntity::discard);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void whatAPluginDoesToTheStackInTheEventStays(GameTestHelper helper) {
        BlockPos pos = spot(helper, 6, Blocks.DIRT.defaultBlockState());
        ServerPlayer player = mockPlayer(helper);
        Consumer<BlockPlace> rename =
                e -> held(player).set(DataComponents.CUSTOM_NAME, Component.literal("plugin"));
        try {
            try (Subscription ignored = refuse(rename)) {
                useOn(player, new ItemStack(Items.IRON_HOE), pos);
                require(helper, held(player).has(DataComponents.CUSTOM_NAME), "refused: kept");
                require(helper, held(player).getDamageValue() == 0, "refused: unworn");
            }
            try (Subscription ignored = subscribe(rename)) {
                useOn(player, new ItemStack(Items.IRON_HOE), pos);
                require(helper, held(player).has(DataComponents.CUSTOM_NAME), "accepted: kept");
                // Paper writes the result of the use only over a stack its listeners left alone.
                require(helper, held(player).getDamageValue() == 0, "accepted: the plugin's");
            }
        } finally {
            removePlayer(helper, player);
        }
        helper.succeed();
    }

    /** Without a listener the game is left alone: nothing is recorded and roots drop. */
    @GameTest(template = "empty", batch = "eris_place_no_listener")
    public static void withoutAListenerNothingIsRecorded(GameTestHelper helper) {
        BlockPos pos = spot(helper, 7, Blocks.ROOTED_DIRT.defaultBlockState());
        ServerPlayer player = mockPlayer(helper);
        int[] depth = {-1};
        Consumer<BlockEvent.EntityPlaceEvent> mod =
                e -> {
                    if (e.getEntity() == player) {
                        depth[0] = PlacementFrames.depth();
                        e.setCanceled(true);
                    }
                };
        NeoForge.EVENT_BUS.addListener(BlockEvent.EntityPlaceEvent.class, mod);
        try {
            require(helper, PlacementFrames.listener() == null, "no listener");
            useOn(player, new ItemStack(Items.IRON_HOE), pos);
            require(helper, depth[0] == 0, "no frame: " + depth[0]);
            // NeoForge's own behaviour for a mod's refusal, left as it is.
            require(helper, drops(helper, pos).size() == 1, "roots: " + drops(helper, pos));
            require(helper, held(player).getDamageValue() == 1, "worn: " + held(player));
        } finally {
            NeoForge.EVENT_BUS.unregister(mod);
            removePlayer(helper, player);
            drops(helper, pos).forEach(ItemEntity::discard);
        }
        helper.succeed();
    }

    /**
     * A container upgrade as mods write it: the contents are taken out, the block is replaced and
     * they are put into the new one (PneumaticCraft's chest upgrade). The revert brings the old
     * block back empty, so what the new one spills is the only copy.
     */
    @GameTest(template = "empty")
    public static void aRefusedContainerUpgradeKeepsTheContents(GameTestHelper helper) {
        BlockPos pos = spot(helper, 8, Blocks.CHEST.defaultBlockState());
        container(helper, pos).setItem(0, new ItemStack(Items.DIAMOND, 5));
        ServerPlayer player = mockPlayer(helper);
        Consumer<BlockEvent.BlockToolModificationEvent> upgrade =
                upgrade(
                        helper,
                        player,
                        pos,
                        () -> {
                            ItemStack taken = container(helper, pos).removeItem(0, 64);
                            helper.getLevel()
                                    .setBlockAndUpdate(pos, Blocks.BARREL.defaultBlockState());
                            container(helper, pos).setItem(0, taken);
                        });
        refusedUpgrade(helper, player, upgrade, pos, Blocks.CHEST, Items.DIAMOND);
    }

    /** The contents are dropped before the block is replaced (Iron Furnaces' upgrade). */
    @GameTest(template = "empty")
    public static void aRefusedUpgradeThatDropsTheContentsKeepsThem(GameTestHelper helper) {
        BlockPos pos = spot(helper, 9, Blocks.FURNACE.defaultBlockState());
        container(helper, pos).setItem(0, new ItemStack(Items.RAW_IRON, 5));
        ServerPlayer player = mockPlayer(helper);
        Consumer<BlockEvent.BlockToolModificationEvent> upgrade =
                upgrade(
                        helper,
                        player,
                        pos,
                        () -> {
                            Containers.dropItemStack(
                                    helper.getLevel(),
                                    pos.getX(),
                                    pos.getY(),
                                    pos.getZ(),
                                    container(helper, pos).getItem(0));
                            helper.getLevel()
                                    .setBlockAndUpdate(
                                            pos, Blocks.BLAST_FURNACE.defaultBlockState());
                        });
        refusedUpgrade(helper, player, upgrade, pos, Blocks.FURNACE, Items.RAW_IRON);
    }

    /** The contents are handed to the player before the block is replaced. */
    @GameTest(template = "empty")
    public static void aRefusedUpgradeThatHandsOverTheContentsKeepsThem(GameTestHelper helper) {
        BlockPos pos = spot(helper, 10, Blocks.CHEST.defaultBlockState());
        container(helper, pos).setItem(0, new ItemStack(Items.EMERALD, 5));
        ServerPlayer player = mockPlayer(helper);
        Consumer<BlockEvent.BlockToolModificationEvent> upgrade =
                upgrade(
                        helper,
                        player,
                        pos,
                        () -> {
                            player.getInventory()
                                    .setItem(12, container(helper, pos).removeItem(0, 64));
                            helper.getLevel()
                                    .setBlockAndUpdate(pos, Blocks.BARREL.defaultBlockState());
                        });
        refusedUpgrade(helper, player, upgrade, pos, Blocks.CHEST, Items.EMERALD);
    }

    /**
     * A mod's upgrade run while a hoe is used on the block: the state it leaves is what the hoe is
     * told to write, so that the use counts and the game asks about the placement.
     */
    private static Consumer<BlockEvent.BlockToolModificationEvent> upgrade(
            GameTestHelper helper, ServerPlayer player, BlockPos pos, Runnable action) {
        return event -> {
            if (event.getPlayer() == player && !event.isSimulated()) {
                action.run();
                event.setFinalState(helper.getLevel().getBlockState(pos));
            }
        };
    }

    /** Five items before the refused upgrade, five after it, wherever they are. */
    private static void refusedUpgrade(
            GameTestHelper helper,
            ServerPlayer player,
            Consumer<BlockEvent.BlockToolModificationEvent> upgrade,
            BlockPos pos,
            Block block,
            Item item) {
        NeoForge.EVENT_BUS.addListener(BlockEvent.BlockToolModificationEvent.class, upgrade);
        try (Subscription ignored = refuse(e -> {})) {
            useOn(player, new ItemStack(Items.IRON_HOE), pos);
            require(helper, state(helper, pos).is(block), "back: " + state(helper, pos));
            int stored = container(helper, pos).countItem(item);
            int carried = player.getInventory().countItem(item);
            int dropped =
                    drops(helper, pos).stream()
                            .filter(d -> d.getItem().is(item))
                            .mapToInt(d -> d.getItem().getCount())
                            .sum();
            require(
                    helper,
                    stored + carried + dropped == 5,
                    "stored " + stored + " carried " + carried + " dropped " + dropped);
        } finally {
            NeoForge.EVENT_BUS.unregister(upgrade);
            removePlayer(helper, player);
            drops(helper, pos).forEach(ItemEntity::discard);
        }
        helper.succeed();
    }

    /**
     * The same upgrade done with an item that carries as many of the same items: what the new block
     * spills is the old block's contents, not a second copy of the item's.
     */
    @GameTest(template = "empty")
    public static void aRefusedUpgradeWithAFilledItemKeepsBothContents(GameTestHelper helper) {
        BlockPos pos = spot(helper, 14, Blocks.CHEST.defaultBlockState());
        container(helper, pos).setItem(0, new ItemStack(Items.DIAMOND, 5));
        ServerPlayer player = mockPlayer(helper);
        ItemStack hoe = new ItemStack(Items.IRON_HOE);
        hoe.set(
                DataComponents.CONTAINER,
                ItemContainerContents.fromItems(List.of(new ItemStack(Items.DIAMOND, 5))));
        Consumer<BlockEvent.BlockToolModificationEvent> upgrade =
                upgrade(
                        helper,
                        player,
                        pos,
                        () -> {
                            ItemStack taken = container(helper, pos).removeItem(0, 64);
                            helper.getLevel()
                                    .setBlockAndUpdate(pos, Blocks.BARREL.defaultBlockState());
                            container(helper, pos).setItem(0, taken);
                        });
        NeoForge.EVENT_BUS.addListener(BlockEvent.BlockToolModificationEvent.class, upgrade);
        try (Subscription ignored = refuse(e -> {})) {
            useOn(player, hoe, pos);
            require(helper, state(helper, pos).is(Blocks.CHEST), "back: " + state(helper, pos));
            int stored = container(helper, pos).countItem(Items.DIAMOND);
            int carried = player.getInventory().countItem(Items.DIAMOND);
            int inItem =
                    held(player)
                            .getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY)
                            .nonEmptyStream()
                            .mapToInt(ItemStack::getCount)
                            .sum();
            int dropped =
                    drops(helper, pos).stream()
                            .filter(d -> d.getItem().is(Items.DIAMOND))
                            .mapToInt(d -> d.getItem().getCount())
                            .sum();
            require(
                    helper,
                    stored + carried + inItem + dropped == 10,
                    "stored "
                            + stored
                            + " carried "
                            + carried
                            + " in item "
                            + inItem
                            + " dropped "
                            + dropped);
        } finally {
            NeoForge.EVENT_BUS.unregister(upgrade);
            removePlayer(helper, player);
            drops(helper, pos).forEach(ItemEntity::discard);
        }
        helper.succeed();
    }

    /**
     * An item that is no block item and fills a new block from what it carries, as it keeps it: the
     * refusal must not leave both.
     */
    @GameTest(template = "empty")
    public static void aRefusedPlacementFilledFromTheItemSpillsNothing(GameTestHelper helper) {
        BlockPos pos = spot(helper, 14, Blocks.DIRT.defaultBlockState());
        BlockPos placed = pos.east();
        set(helper, placed, Blocks.AIR.defaultBlockState());
        ServerPlayer player = mockPlayer(helper);
        ItemStack hoe = new ItemStack(Items.IRON_HOE);
        hoe.set(
                DataComponents.CONTAINER,
                ItemContainerContents.fromItems(List.of(new ItemStack(Items.DIAMOND, 5))));
        Consumer<BlockEvent.BlockToolModificationEvent> place =
                moddedUse(
                        player,
                        () -> {
                            helper.getLevel()
                                    .setBlockAndUpdate(placed, Blocks.BARREL.defaultBlockState());
                            container(helper, placed).setItem(0, new ItemStack(Items.DIAMOND, 5));
                        });
        NeoForge.EVENT_BUS.addListener(BlockEvent.BlockToolModificationEvent.class, place);
        try (Subscription ignored = refuse(e -> {})) {
            useOn(player, hoe, pos);
            require(helper, state(helper, placed).isAir(), "removed: " + state(helper, placed));
            require(helper, drops(helper, pos).isEmpty(), "spilled: " + drops(helper, pos));
            require(helper, held(player).has(DataComponents.CONTAINER), "kept: " + held(player));
        } finally {
            NeoForge.EVENT_BUS.unregister(place);
            removePlayer(helper, player);
            drops(helper, pos).forEach(ItemEntity::discard);
        }
        helper.succeed();
    }

    /** A click on a container must not reopen the duplication of a filled chest item. */
    @GameTest(template = "empty")
    public static void aRefusedFilledChestAgainstAContainerSpillsNothing(GameTestHelper helper) {
        BlockPos clicked = spot(helper, 11, Blocks.BARREL.defaultBlockState());
        ServerPlayer player = mockPlayer(helper);
        ItemStack chest = new ItemStack(Items.CHEST);
        chest.set(
                DataComponents.CONTAINER,
                ItemContainerContents.fromItems(List.of(new ItemStack(Items.DIAMOND, 64))));
        try (Subscription ignored = refuse(e -> {})) {
            useOn(player, chest, clicked);
            require(helper, state(helper, clicked.above()).isAir(), "no chest");
            require(helper, drops(helper, clicked).isEmpty(), "spilled: " + drops(helper, clicked));
            require(helper, held(player).has(DataComponents.CONTAINER), "kept: " + held(player));
        } finally {
            removePlayer(helper, player);
            drops(helper, clicked).forEach(ItemEntity::discard);
        }
        helper.succeed();
    }

    /**
     * A mod item that places a block from its own storage, with a stack that is in no slot
     * (Occultism's ritual satchel). The item in the hand stays, also when a plugin rewrites it.
     */
    @GameTest(template = "empty")
    public static void aRefusedPlacementFromADetachedStackLeavesTheHandAlone(
            GameTestHelper helper) {
        BlockPos pos = spot(helper, 12, Blocks.STONE.defaultBlockState());
        ServerPlayer player = mockPlayer(helper);
        ItemStack satchel = new ItemStack(Items.SHULKER_BOX);
        satchel.set(
                DataComponents.CONTAINER,
                ItemContainerContents.fromItems(List.of(new ItemStack(Items.DIAMOND, 5))));
        player.setItemInHand(InteractionHand.MAIN_HAND, satchel);
        Consumer<BlockPlace> rewrite =
                e -> player.setItemInHand(InteractionHand.MAIN_HAND, held(player).copy());
        try {
            for (Consumer<BlockPlace> inEvent : List.of(rewrite, (Consumer<BlockPlace>) e -> {})) {
                try (Subscription ignored = refuse(inEvent)) {
                    ItemStack stored = new ItemStack(Items.COBBLESTONE, 7);
                    stored.useOn(
                            new UseOnContext(
                                    helper.getLevel(),
                                    player,
                                    InteractionHand.MAIN_HAND,
                                    stored,
                                    new BlockHitResult(
                                            Vec3.atCenterOf(pos), Direction.UP, pos, false)));
                    ItemStack now = held(player);
                    require(
                            helper,
                            now.is(Items.SHULKER_BOX)
                                    && now.has(DataComponents.CONTAINER)
                                    && now.get(DataComponents.CONTAINER)
                                                    .nonEmptyStream()
                                                    .mapToInt(ItemStack::getCount)
                                                    .sum()
                                            == 5,
                            "the satchel and its contents: " + now);
                }
            }
        } finally {
            removePlayer(helper, player);
        }
        helper.succeed();
    }

    /** What dies during a refused use stays dead, so its loot stays. */
    @GameTest(template = "empty")
    public static void theLootOfADeathDuringARefusedUseStays(GameTestHelper helper) {
        BlockPos pos = spot(helper, 13, Blocks.DIRT.defaultBlockState());
        ServerPlayer player = mockPlayer(helper);
        Pig pig = EntityType.PIG.create(helper.getLevel());
        pig.moveTo(pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5);
        helper.getLevel().addFreshEntity(pig);
        Consumer<BlockEvent.BlockToolModificationEvent> kill = moddedUse(player, pig::kill);
        NeoForge.EVENT_BUS.addListener(BlockEvent.BlockToolModificationEvent.class, kill);
        try (Subscription ignored = refuse(e -> {})) {
            useOn(player, new ItemStack(Items.IRON_HOE), pos);
            require(helper, !drops(helper, pos).isEmpty(), "the loot is gone");
        } finally {
            NeoForge.EVENT_BUS.unregister(kill);
            removePlayer(helper, player);
            drops(helper, pos).forEach(ItemEntity::discard);
            pig.discard();
        }
        helper.succeed();
    }

    private static Container container(GameTestHelper helper, BlockPos pos) {
        return (Container) helper.getLevel().getBlockEntity(pos);
    }

    private static Consumer<BlockEvent.BlockToolModificationEvent> moddedUse(
            ServerPlayer player, Runnable action) {
        return event -> {
            if (event.getPlayer() == player && !event.isSimulated()) {
                action.run();
            }
        };
    }

    private static Subscription refuse(Consumer<BlockPlace> first) {
        return subscribe(e -> {
            first.accept(e);
            e.cancelled(true);
        });
    }

    private static Subscription subscribe(Consumer<BlockPlace> listener) {
        return PluginService.bridge().blocks().hooks().placeBlock().subscribe(listener::accept);
    }

    private static void useOn(ServerPlayer player, ItemStack stack, BlockPos clicked) {
        // The context keeps the stack of the hand, so the stack is set first.
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        stack.useOn(
                new UseOnContext(
                        player,
                        InteractionHand.MAIN_HAND,
                        new BlockHitResult(
                                Vec3.atCenterOf(clicked), Direction.UP, clicked, false)));
    }

    private static ItemStack held(ServerPlayer player) {
        return player.getMainHandItem();
    }

    private static List<ItemEntity> drops(GameTestHelper helper, BlockPos pos) {
        return helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(1.4));
    }

    private static BlockState state(GameTestHelper helper, BlockPos pos) {
        return helper.getLevel().getBlockState(pos);
    }

    /**
     * A block of its own with air above, inside the test's structure. Only the chunks of the
     * structure are certain to be entity-ticking: elsewhere a spawned item can be in a section that
     * no query sees yet, so it looks lost, and "nothing dropped" passes for nothing.
     */
    private static BlockPos spot(GameTestHelper helper, int index, BlockState state) {
        BlockPos pos =
                helper.absolutePos(new BlockPos(1 + 3 * (index % 5), 16, 1 + 3 * (index / 5)));
        require(helper, helper.getLevel().isPositionEntityTicking(pos), "not ticking: " + pos);
        set(helper, pos, state);
        set(helper, pos.above(), Blocks.AIR.defaultBlockState());
        return pos;
    }

    private static void set(GameTestHelper helper, BlockPos pos, BlockState state) {
        helper.getLevel().setBlock(pos, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static ServerPlayer mockPlayer(GameTestHelper helper) {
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
        return player;
    }

    private static void removePlayer(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }
}
