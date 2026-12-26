// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockPlace;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Placements that change several positions reach the place hook whole (ADR-022 Amendment I). */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BlockMultiPlaceGameTests {

    private BlockMultiPlaceGameTests() {}

    /**
     * A 3x3 hoe across a claim border. Its first changed block is outside the claim, so a hook that
     * only sees the first position allows the whole use.
     */
    @GameTest(template = "empty")
    public static void aThreeByThreeToolAcrossAClaimBorderIsRefusedWhole(GameTestHelper helper) {
        BlockPos centre = spot(helper, 1);
        int claimFromX = centre.getX();
        for (BlockPos pos : square(centre)) {
            set(helper, pos, Blocks.DIRT.defaultBlockState());
            set(helper, pos.above(), Blocks.AIR.defaultBlockState());
        }
        ServerPlayer player = mockPlayer(helper);
        Consumer<BlockEvent.BlockToolModificationEvent> area =
                areaHoe(helper, player, centre, square(centre));
        List<BlockPlace> seen = new ArrayList<>();
        Predicate<BlockPlace> inClaim =
                e ->
                        e.x() >= claimFromX
                                || e.replacedBlocks().stream()
                                        .anyMatch(b -> b.pos().x() >= claimFromX);
        NeoForge.EVENT_BUS.addListener(BlockEvent.BlockToolModificationEvent.class, area);
        Subscription subscription = subscribe(seen, inClaim);
        try {
            useOn(player, new ItemStack(Items.IRON_HOE), centre);
        } finally {
            subscription.close();
            NeoForge.EVENT_BUS.unregister(area);
            removePlayer(helper, player);
        }
        for (BlockPos pos : square(centre)) {
            BlockState now = helper.getLevel().getBlockState(pos);
            require(helper, now.is(Blocks.DIRT), "restored " + pos + ": " + now);
        }
        require(helper, seen.size() == 1, "one use is one payload: " + seen.size());
        BlockPlace place = seen.get(0);
        require(helper, place.x() < claimFromX, "entry 0 is outside the claim: " + place.x());
        require(helper, place.replacedBlocks().size() == 9, "all nine: " + place.replacedBlocks());
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aBedReportsItsFootAndItsHead(GameTestHelper helper) {
        BlockPos floor = spot(helper, 6);
        BlockPos foot = floor.above();
        BlockPos head = foot.south();
        set(helper, floor, Blocks.STONE.defaultBlockState());
        set(helper, foot, Blocks.AIR.defaultBlockState());
        set(helper, head, Blocks.AIR.defaultBlockState());
        ServerPlayer player = mockPlayer(helper);
        player.setYRot(0);
        List<BlockPlace> seen = new ArrayList<>();
        Subscription subscription = subscribe(seen, e -> false);
        try {
            useOn(player, new ItemStack(Items.RED_BED), floor);
        } finally {
            subscription.close();
            removePlayer(helper, player);
        }
        require(helper, seen.size() == 1, "one payload: " + seen.size());
        BlockPlace place = seen.get(0);
        require(
                helper,
                positions(place).equals(List.of(coord(foot), coord(head))),
                "foot then head: " + place.replacedBlocks());
        require(helper, against(place).equals(coord(floor)), "against the clicked block");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aDoorReportsBothHalves(GameTestHelper helper) {
        BlockPos floor = spot(helper, 9);
        BlockPos lower = floor.above();
        set(helper, floor, Blocks.STONE.defaultBlockState());
        set(helper, lower, Blocks.AIR.defaultBlockState());
        set(helper, lower.above(), Blocks.AIR.defaultBlockState());
        ServerPlayer player = mockPlayer(helper);
        List<BlockPlace> seen = new ArrayList<>();
        Subscription subscription = subscribe(seen, e -> false);
        try {
            useOn(player, new ItemStack(Items.OAK_DOOR), floor);
        } finally {
            subscription.close();
            removePlayer(helper, player);
        }
        require(helper, seen.size() == 1, "one payload: " + seen.size());
        require(
                helper,
                positions(seen.get(0)).equals(List.of(coord(lower), coord(lower.above()))),
                "lower then upper: " + seen.get(0).replacedBlocks());
        helper.succeed();
    }

    /**
     * The door clears the upper half of the grass first and writes it again last: one entry, with
     * the grass, and a refusal brings both halves of the plant back.
     */
    @GameTest(template = "empty")
    public static void aRefusedDoorOverATallPlantRestoresThePlant(GameTestHelper helper) {
        BlockPos floor = spot(helper, 12);
        BlockPos lower = floor.above();
        set(helper, floor, Blocks.DIRT.defaultBlockState());
        BlockState grass = Blocks.TALL_GRASS.defaultBlockState();
        set(helper, lower, grass.setValue(DoublePlantBlock.HALF, DoubleBlockHalf.LOWER));
        set(helper, lower.above(), grass.setValue(DoublePlantBlock.HALF, DoubleBlockHalf.UPPER));
        ServerPlayer player = mockPlayer(helper);
        List<BlockPlace> seen = new ArrayList<>();
        ItemStack doors = new ItemStack(Items.OAK_DOOR, 3);
        Subscription subscription = subscribe(seen, e -> true);
        try {
            useOn(player, doors, floor);
            require(helper, player.getMainHandItem().getCount() == 3, "the stack is whole");
        } finally {
            subscription.close();
            removePlayer(helper, player);
        }
        require(helper, seen.size() == 1, "one payload: " + seen.size());
        BlockPlace place = seen.get(0);
        require(
                helper,
                positions(place).equals(List.of(coord(lower.above()), coord(lower))),
                "upper then lower, once each: " + place.replacedBlocks());
        require(
                helper,
                place.replaced().startsWith("minecraft:tall_grass[half=upper"),
                "the state from before the use: " + place.replaced());
        for (BlockPos pos : List.of(lower, lower.above())) {
            BlockState now = helper.getLevel().getBlockState(pos);
            require(helper, now.is(Blocks.TALL_GRASS), "restored " + pos + ": " + now);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void onePositionChangedTwiceIsASinglePlacement(GameTestHelper helper) {
        BlockPos centre = spot(helper, 15);
        set(helper, centre, Blocks.DIRT.defaultBlockState());
        set(helper, centre.above(), Blocks.AIR.defaultBlockState());
        ServerPlayer player = mockPlayer(helper);
        Consumer<BlockEvent.BlockToolModificationEvent> twice =
                event -> {
                    if (event.getPlayer() == player && !event.isSimulated()) {
                        // Another state than the hoe's: writing the same one captures nothing.
                        helper.getLevel()
                                .setBlock(centre, Blocks.COARSE_DIRT.defaultBlockState(), 11);
                    }
                };
        List<Integer> captured = new ArrayList<>();
        Consumer<BlockEvent.EntityPlaceEvent> count =
                event -> {
                    if (event.getEntity() == player) {
                        captured.add(
                                event instanceof BlockEvent.EntityMultiPlaceEvent multi
                                        ? multi.getReplacedBlockSnapshots().size()
                                        : 1);
                    }
                };
        List<BlockPlace> seen = new ArrayList<>();
        NeoForge.EVENT_BUS.addListener(BlockEvent.BlockToolModificationEvent.class, twice);
        NeoForge.EVENT_BUS.addListener(BlockEvent.EntityPlaceEvent.class, count);
        Subscription subscription = subscribe(seen, e -> false);
        try {
            useOn(player, new ItemStack(Items.IRON_HOE), centre);
        } finally {
            subscription.close();
            NeoForge.EVENT_BUS.unregister(twice);
            NeoForge.EVENT_BUS.unregister(count);
            removePlayer(helper, player);
        }
        require(helper, captured.equals(List.of(2)), "two snapshots captured: " + captured);
        require(helper, seen.size() == 1, "one payload: " + seen.size());
        require(helper, seen.get(0).replacedBlocks().isEmpty(), "a single placement");
        require(
                helper,
                seen.get(0).replaced().equals("minecraft:dirt"),
                "the state from before the use: " + seen.get(0).replaced());
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aClickThatReplacesGrassIsPlacedAgainstIt(GameTestHelper helper) {
        BlockPos floor = spot(helper, 18);
        BlockPos grass = floor.above();
        set(helper, floor, Blocks.DIRT.defaultBlockState());
        set(helper, grass, Blocks.SHORT_GRASS.defaultBlockState());
        ServerPlayer player = mockPlayer(helper);
        List<BlockPlace> seen = new ArrayList<>();
        Subscription subscription = subscribe(seen, e -> false);
        try {
            useOn(player, new ItemStack(Items.STONE), grass);
        } finally {
            subscription.close();
            removePlayer(helper, player);
        }
        require(helper, seen.size() == 1, "one payload: " + seen.size());
        require(helper, against(seen.get(0)).equals(coord(grass)), "against the clicked grass");
        helper.succeed();
    }

    /** An area tool as mods write them: more blocks changed while the hoe is used. */
    private static Consumer<BlockEvent.BlockToolModificationEvent> areaHoe(
            GameTestHelper helper, ServerPlayer player, BlockPos centre, List<BlockPos> blocks) {
        return event -> {
            if (event.getPlayer() == player && !event.isSimulated()) {
                for (BlockPos pos : blocks) {
                    helper.getLevel().setBlock(pos, Blocks.FARMLAND.defaultBlockState(), 11);
                }
            }
        };
    }

    /** West to east, so that the first position is on the west side. */
    private static List<BlockPos> square(BlockPos centre) {
        List<BlockPos> blocks = new ArrayList<>(9);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                blocks.add(centre.offset(dx, 0, dz));
            }
        }
        return blocks;
    }

    private static Subscription subscribe(List<BlockPlace> seen, Predicate<BlockPlace> refuse) {
        ErisGameBridge bridge = PluginService.bridge();
        return bridge.blocks()
                .hooks()
                .placeBlock()
                .subscribe((BlockPlace e) -> {
                    seen.add(e);
                    e.cancelled(refuse.test(e));
                });
    }

    private static void useOn(ServerPlayer player, ItemStack stack, BlockPos clicked) {
        // The context keeps the stack of the hand, so the stack is set first.
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        player.getMainHandItem()
                .useOn(
                        new UseOnContext(
                                player,
                                InteractionHand.MAIN_HAND,
                                new BlockHitResult(
                                        Vec3.atCenterOf(clicked), Direction.UP, clicked, false)));
    }

    private static List<BlockCoord> positions(BlockPlace place) {
        return place.replacedBlocks().stream().map(BlockPlace.ReplacedBlock::pos).toList();
    }

    private static BlockCoord against(BlockPlace place) {
        return new BlockCoord(place.againstX(), place.againstY(), place.againstZ());
    }

    private static BlockCoord coord(BlockPos pos) {
        return new BlockCoord(pos.getX(), pos.getY(), pos.getZ());
    }

    private static BlockPos spot(GameTestHelper helper, int dx) {
        return helper.absolutePos(new BlockPos(dx, 12, 1));
    }

    private static void set(GameTestHelper helper, BlockPos pos, BlockState state) {
        // No shape updates: a plant half must not pop while the other one is not there yet.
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
                        new GameProfile(id, "eris-m-" + id.toString().substring(0, 8)), false);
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
