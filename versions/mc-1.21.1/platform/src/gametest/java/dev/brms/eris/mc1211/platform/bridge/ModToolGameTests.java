// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.BlockBreak;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.CompatAudit;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.ModBreakSupport;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The per-mod hooks of ADR-067, with the real mods: a sneak click with a wrench (or, for a
 * backpack, with empty hands) on a block of each mod, through {@code
 * ServerPlayerGameMode#useItemOn} so that every {@code RightClickBlock} listener of the mods runs.
 * A test whose mod is not loaded passes at once: run with {@code -Peris.gametest.mods=<directory>}.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class ModToolGameTests {

    private static final String BATCH = "eris_modtools";

    private ModToolGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    /** What one click did: the block after it, and the items the player or the ground gained. */
    private record Outcome(boolean unchanged, int gained) {}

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
        net.neoforged.neoforge.network.registration.NetworkRegistry.configureMockConnection(
                connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        return player;
    }

    /** A fresh {@code block} on stone at {@code pos}, and a player beside it, holding the tool. */
    private static void place(
            GameTestHelper helper, ServerPlayer player, BlockPos pos, String block, String tool) {
        ServerLevel level = helper.getLevel();
        for (BlockPos at : BlockPos.betweenClosed(pos.offset(-1, 0, -1), pos.offset(1, 2, 1))) {
            level.setBlock(at, Blocks.AIR.defaultBlockState(), 2 | 16);
        }
        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 2 | 16);
        BlockState state =
                BuiltInRegistries.BLOCK
                        .get(ResourceLocation.parse(block.replace(WATERLOGGED, "")))
                        .defaultBlockState();
        if (block.endsWith(WATERLOGGED)) {
            state = state.setValue(BlockStateProperties.WATERLOGGED, true);
        }
        level.setBlock(pos, state, 2 | 16);
        require(helper, !level.getBlockState(pos).isAir(), "no such block: " + block);
        level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(4))
                .forEach(ItemEntity::discard);
        player.closeContainer();
        player.teleportTo(pos.getX() - 1.5, pos.getY(), pos.getZ() + 0.5);
        player.getInventory().clearContent();
        player.setItemInHand(
                InteractionHand.MAIN_HAND,
                tool == null
                        ? ItemStack.EMPTY
                        : new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(tool))));
    }

    private static final String WATERLOGGED = "[waterlogged=true]";

    /** One sneak click on the placed block. */
    private static Outcome click(GameTestHelper helper, ServerPlayer player, BlockPos pos) {
        ServerLevel level = helper.getLevel();
        ItemStack held = player.getMainHandItem();
        ItemStack tool = held.copy();
        BlockState before = level.getBlockState(pos);
        player.setShiftKeyDown(true);
        // Some wrenches read the pose, which only a tick of the player would update.
        player.setPose(net.minecraft.world.entity.Pose.CROUCHING);
        player.gameMode.useItemOn(
                player,
                level,
                held,
                InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(pos).add(0, 0.5, 0), Direction.UP, pos, false));
        int gained = 0;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (!stack.isEmpty() && (tool.isEmpty() || !stack.is(tool.getItem()))) {
                gained += stack.getCount();
            }
        }
        gained +=
                level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(4)).stream()
                        .mapToInt(item -> item.getItem().getCount())
                        .sum();
        boolean unchanged = level.getBlockState(pos) == before;
        player.closeContainer();
        return new Outcome(unchanged, gained);
    }

    private static Subscription listen(
            GameTestHelper helper, List<BlockBreak> seen, boolean refuse) {
        ErisGameBridge bridge = PluginService.bridge();
        require(helper, bridge != null, "The plugin service has no live bridge");
        return bridge.blocks()
                .hooks()
                .breakBlock()
                .subscribe(event -> {
                    seen.add(event);
                    event.cancelled(refuse);
                });
    }

    /** Ticks between placing and clicking: some blocks join their network on a tick. */
    private static final int SETTLE = 10;

    /**
     * Stock without a listener; nothing moves when refused; a member gets the stock result; a fake
     * player is not asked; stock again after the last listener left.
     */
    private static void protects(
            GameTestHelper helper, String modId, String block, String tool, int x) {
        if (!CompatAudit.loaded(modId)) {
            helper.succeed();
            return;
        }
        ServerPlayer player = join(helper);
        BlockPos pos = helper.absolutePos(new BlockPos(x, 3, 2));
        Outcome[] stock = new Outcome[1];
        List<BlockBreak> seen = new ArrayList<>();
        Runnable setUp = () -> place(helper, player, pos, block, tool);
        helper.startSequence()
                .thenExecute(setUp)
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    stock[0] = click(helper, player, pos);
                    require(
                            helper,
                            !stock[0].unchanged() && stock[0].gained() > 0,
                            block + ": the tool does not take it down: " + stock[0]);
                    setUp.run();
                })
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    try (Subscription subscription = listen(helper, seen, true)) {
                        Outcome refused = click(helper, player, pos);
                        require(
                                helper,
                                seen.size() == 1,
                                block + ": asked " + seen.size() + " times");
                        require(
                                helper,
                                refused.unchanged() && refused.gained() == 0,
                                block + ": refused, but " + refused);
                        for (String site : sites(modId)) {
                            require(helper, CompatAudit.isHooked(site), "not hooked: " + site);
                        }
                        seen.clear();
                        require(
                                helper,
                                !ModBreakSupport.refused(
                                                helper.getLevel(),
                                                pos,
                                                net.neoforged.neoforge.common.util.FakePlayerFactory
                                                        .getMinecraft(helper.getLevel()))
                                        && seen.isEmpty(),
                                "a fake player is not asked about");
                    }
                    setUp.run();
                })
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    seen.clear();
                    try (Subscription subscription = listen(helper, seen, false)) {
                        Outcome allowed = click(helper, player, pos);
                        require(helper, seen.size() == 1, block + ": member asked " + seen.size());
                        require(
                                helper,
                                allowed.equals(stock[0]),
                                block + ": " + allowed + " not " + stock[0]);
                    }
                    setUp.run();
                })
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    seen.clear();
                    Outcome after = click(helper, player, pos);
                    require(
                            helper,
                            after.equals(stock[0]) && seen.isEmpty(),
                            block + ": after unsubscribing " + after);
                    helper.getLevel().getServer().getPlayerList().remove(player);
                })
                .thenSucceed();
    }

    /**
     * NeoForge reports the removal by a wrench as a placement of air, and a cancel puts the block
     * back after the drops were handed out. A plugin that refuses placements must not get that one:
     * the block goes and the drops exist once, as without a plugin.
     */
    private static void takesDownOnce(
            GameTestHelper helper, String block, boolean breakListener, int x) {
        if (!CompatAudit.loaded("create")) {
            helper.succeed();
            return;
        }
        ServerPlayer player = join(helper);
        BlockPos pos = helper.absolutePos(new BlockPos(x, 3, 2));
        Outcome[] stock = new Outcome[1];
        Runnable setUp = () -> place(helper, player, pos, block, WRENCH);
        helper.startSequence()
                .thenExecute(setUp)
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    stock[0] = click(helper, player, pos);
                    require(helper, !stock[0].unchanged(), block + ": " + stock[0]);
                    setUp.run();
                })
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    ErisGameBridge bridge = PluginService.bridge();
                    require(helper, bridge != null, "no live bridge");
                    List<BlockBreak> seen = new ArrayList<>();
                    try (Subscription places =
                                    bridge.blocks()
                                            .hooks()
                                            .placeBlock()
                                            .subscribe(event -> event.cancelled(true));
                            Subscription breaks =
                                    breakListener ? listen(helper, seen, false) : null) {
                        Outcome outcome = click(helper, player, pos);
                        require(
                                helper,
                                outcome.equals(stock[0]),
                                block + ": " + outcome + " not " + stock[0]);
                    }
                    if (block.endsWith(WATERLOGGED)) {
                        require(
                                helper,
                                helper.getLevel().getBlockState(pos).is(Blocks.WATER),
                                block + ": no water left");
                        helper.getLevel().setBlock(pos, Blocks.AIR.defaultBlockState(), 2 | 16);
                    }
                    helper.getLevel().getServer().getPlayerList().remove(player);
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = BATCH + "_air_water")
    public static void aRefusedPlacementKeepsNoCopyOfAWaterloggedBlock(GameTestHelper helper) {
        takesDownOnce(helper, "create:cogwheel" + WATERLOGGED, false, 14);
    }

    @GameTest(template = "empty", batch = BATCH + "_air_hopper")
    public static void aRefusedPlacementKeepsNoCopyOfAHopper(GameTestHelper helper) {
        takesDownOnce(helper, "minecraft:hopper", true, 10);
    }

    @GameTest(template = "empty", batch = BATCH + "_air_rail")
    public static void aRefusedPlacementWithoutABreakListenerKeepsNoCopy(GameTestHelper helper) {
        takesDownOnce(helper, "minecraft:rail", false, 11);
    }

    @GameTest(template = "empty", batch = BATCH + "_air_cog")
    public static void aRefusedPlacementKeepsNoCopyOfACreateBlock(GameTestHelper helper) {
        takesDownOnce(helper, "create:cogwheel", false, 12);
    }

    @GameTest(template = "empty", batch = BATCH + "_air_cart")
    public static void aRefusedPlacementKeepsNoCopyOfACartAssembler(GameTestHelper helper) {
        takesDownOnce(helper, "create:cart_assembler", true, 13);
    }

    private static List<String> sites(String modId) {
        return CompatAudit.SITES.stream()
                .filter(site -> site.modId().equals(modId))
                .map(CompatAudit.Site::target)
                .toList();
    }

    private static final String WRENCH = "create:wrench";

    @GameTest(template = "empty", batch = BATCH)
    public static void createWrenchPickup(GameTestHelper helper) {
        protects(helper, "create", "minecraft:hopper", WRENCH, 1);
    }

    @GameTest(template = "empty", batch = BATCH + "_rail")
    public static void createWrenchPickupOfARail(GameTestHelper helper) {
        protects(helper, "create", "minecraft:rail", WRENCH, 2);
    }

    @GameTest(template = "empty", batch = BATCH + "_cart")
    public static void createCartAssembler(GameTestHelper helper) {
        protects(helper, "create", "create:cart_assembler", WRENCH, 3);
    }

    @GameTest(template = "empty", batch = BATCH + "_ae2")
    public static void appliedEnergisticsWrench(GameTestHelper helper) {
        protects(helper, "ae2", "ae2:inscriber", WRENCH, 4);
    }

    @GameTest(template = "empty", batch = BATCH + "_mek")
    public static void mekanismWrench(GameTestHelper helper) {
        protects(helper, "mekanism", "mekanism:basic_energy_cube", WRENCH, 5);
    }

    @GameTest(template = "empty", batch = BATCH + "_powah")
    public static void powahWrench(GameTestHelper helper) {
        protects(helper, "powah", "powah:energy_cell_starter", WRENCH, 6);
    }

    @GameTest(template = "empty", batch = BATCH + "_rs")
    public static void refinedStorageWrench(GameTestHelper helper) {
        protects(helper, "refinedstorage", "refinedstorage:controller", "refinedstorage:wrench", 7);
    }

    @GameTest(template = "empty", batch = BATCH + "_eio")
    public static void enderIoWrench(GameTestHelper helper) {
        protects(helper, "enderio", "enderio:alloy_smelter", WRENCH, 8);
    }

    @GameTest(template = "empty", batch = BATCH + "_pack")
    public static void sophisticatedBackpackPickup(GameTestHelper helper) {
        protects(helper, "sophisticatedbackpacks", "sophisticatedbackpacks:backpack", null, 9);
    }

    // ---- dropItems(false): the mod hands out nothing ------------------------------------

    /** A handler that switches the drops off: the block goes, and nothing comes of it. */
    private static void noDrops(GameTestHelper helper, String modId, String block, String tool) {
        if (!CompatAudit.loaded(modId)) {
            helper.succeed();
            return;
        }
        ServerPlayer player = join(helper);
        BlockPos pos = helper.absolutePos(new BlockPos(1, 3, 2));
        helper.startSequence()
                .thenExecute(() -> place(helper, player, pos, block, tool))
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    ErisGameBridge bridge = PluginService.bridge();
                    require(helper, bridge != null, "no live bridge");
                    try (Subscription breaks =
                            bridge.blocks()
                                    .hooks()
                                    .breakBlock()
                                    .subscribe(event -> event.dropItems(false))) {
                        Outcome outcome = click(helper, player, pos);
                        require(
                                helper,
                                !outcome.unchanged() && outcome.gained() == 0,
                                block + ": " + outcome);
                    }
                    helper.getLevel().getServer().getPlayerList().remove(player);
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = BATCH + "_nd_hopper")
    public static void noDropsOfAWrenchPickup(GameTestHelper helper) {
        noDrops(helper, "create", "minecraft:hopper", WRENCH);
    }

    @GameTest(template = "empty", batch = BATCH + "_nd_cog")
    public static void noDropsOfACreateBlock(GameTestHelper helper) {
        noDrops(helper, "create", "create:cogwheel", WRENCH);
    }

    @GameTest(template = "empty", batch = BATCH + "_nd_cart")
    public static void noDropsOfACartAssembler(GameTestHelper helper) {
        noDrops(helper, "create", "create:cart_assembler", WRENCH);
    }

    @GameTest(template = "empty", batch = BATCH + "_nd_ae2")
    public static void noDropsOfAnAe2Machine(GameTestHelper helper) {
        noDrops(helper, "ae2", "ae2:inscriber", WRENCH);
    }

    @GameTest(template = "empty", batch = BATCH + "_nd_mek")
    public static void noDropsOfAMekanismMachine(GameTestHelper helper) {
        noDrops(helper, "mekanism", "mekanism:basic_energy_cube", WRENCH);
    }

    @GameTest(template = "empty", batch = BATCH + "_nd_powah")
    public static void noDropsOfAPowahBlock(GameTestHelper helper) {
        noDrops(helper, "powah", "powah:energy_cell_starter", WRENCH);
    }

    @GameTest(template = "empty", batch = BATCH + "_nd_rs")
    public static void noDropsOfARefinedStorageBlock(GameTestHelper helper) {
        noDrops(helper, "refinedstorage", "refinedstorage:controller", "refinedstorage:wrench");
    }

    @GameTest(template = "empty", batch = BATCH + "_nd_eio")
    public static void noDropsOfAnEnderIoMachine(GameTestHelper helper) {
        noDrops(helper, "enderio", "enderio:alloy_smelter", WRENCH);
    }

    @GameTest(template = "empty", batch = BATCH + "_nd_pack")
    public static void noDropsOfABackpack(GameTestHelper helper) {
        noDrops(helper, "sophisticatedbackpacks", "sophisticatedbackpacks:backpack", null);
    }

    private static int count(
            ServerPlayer player, BlockPos pos, net.minecraft.world.item.Item item) {
        int count = player.getInventory().countItem(item);
        for (ItemEntity entity :
                player.serverLevel()
                        .getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(4))) {
            if (entity.getItem().is(item)) {
                count += entity.getItem().getCount();
            }
        }
        return count;
    }

    /**
     * An auto-pickup plugin: no drops, and its own copy of the block. There is one hopper after it,
     * and the hopper's contents spill as in a normal break. A handler that replaces the block stops
     * the tool.
     */
    @GameTest(template = "empty", batch = BATCH + "_nd_contents")
    public static void noDropsKeepsTheContents(GameTestHelper helper) {
        if (!CompatAudit.loaded("create")) {
            helper.succeed();
            return;
        }
        ServerPlayer player = join(helper);
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(1, 3, 2));
        var hopper = net.minecraft.world.item.Items.HOPPER;
        var diamond = net.minecraft.world.item.Items.DIAMOND;
        Runnable fill =
                () -> {
                    place(helper, player, pos, "minecraft:hopper", WRENCH);
                    ((net.minecraft.world.Container) level.getBlockEntity(pos))
                            .setItem(0, new ItemStack(diamond, 7));
                };
        helper.startSequence()
                .thenExecute(fill)
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    var hooks = PluginService.bridge().blocks().hooks();
                    try (Subscription breaks =
                            hooks.breakBlock()
                                    .subscribe(event -> {
                                        event.dropItems(false);
                                        player.getInventory().add(new ItemStack(hopper));
                                    })) {
                        click(helper, player, pos);
                    }
                    require(helper, level.getBlockState(pos).isAir(), "not removed");
                    require(
                            helper,
                            count(player, pos, hopper) == 1,
                            "hoppers " + count(player, pos, hopper));
                    require(
                            helper,
                            count(player, pos, diamond) == 7,
                            "diamonds " + count(player, pos, diamond));
                    fill.run();
                    try (Subscription breaks =
                            hooks.breakBlock()
                                    .subscribe(event ->
                                            level.setBlock(
                                                    pos,
                                                    Blocks.GOLD_BLOCK.defaultBlockState(),
                                                    3))) {
                        click(helper, player, pos);
                    }
                    require(
                            helper,
                            level.getBlockState(pos).is(Blocks.GOLD_BLOCK)
                                    && count(player, pos, hopper) == 0,
                            "a replaced block was taken: " + count(player, pos, hopper));
                    level.getServer().getPlayerList().remove(player);
                })
                .thenSucceed();
    }

    // ---- Changes of more than the clicked block ------------------------------------------

    private static String row(ServerLevel level, BlockPos pos) {
        StringBuilder out = new StringBuilder();
        for (int y = 0; y < 2; y++) {
            for (int z = 0; z < 4; z++) {
                out.append(
                                BuiltInRegistries.BLOCK.getKey(
                                        level.getBlockState(pos.offset(0, y, z)).getBlock()))
                        .append(' ');
            }
        }
        return out.toString();
    }

    private static void build(
            GameTestHelper helper,
            ServerPlayer player,
            BlockPos pos,
            java.util.function.Consumer<BlockPos> scene) {
        ServerLevel level = helper.getLevel();
        for (BlockPos at : BlockPos.betweenClosed(pos.offset(-1, 0, -1), pos.offset(1, 2, 5))) {
            level.setBlock(at, Blocks.AIR.defaultBlockState(), 2 | 16);
        }
        for (int z = -1; z < 6; z++) {
            level.setBlock(pos.offset(0, -1, z), Blocks.STONE.defaultBlockState(), 2 | 16);
        }
        place(helper, player, pos, "minecraft:stone", WRENCH);
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        scene.accept(pos);
    }

    private static final int NOBODY_ASKS_BREAKS = -2;

    /**
     * The click with every break allowed and every placement refused ends as without a plugin. With
     * {@code refuseFrom} of 0 or more, the breaks from that distance on are refused instead, and
     * then nothing moves.
     */
    private static void whole(
            GameTestHelper helper, java.util.function.Consumer<BlockPos> scene, int refuseFrom) {
        if (!CompatAudit.loaded("create")) {
            helper.succeed();
            return;
        }
        ServerPlayer player = join(helper);
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(1, 3, 2));
        Runnable setUp = () -> build(helper, player, pos, scene);
        Outcome[] stock = new Outcome[1];
        String[] left = new String[2];
        helper.startSequence()
                .thenExecute(setUp)
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    left[1] = row(level, pos);
                    require(
                            helper,
                            !left[1].contains("create:crushing_wheel ")
                                    || left[1].contains("create:crushing_wheel_controller"),
                            "no controller: " + left[1]);
                    stock[0] = click(helper, player, pos);
                    left[0] = row(level, pos);
                    require(helper, !stock[0].unchanged(), "stock: " + stock[0]);
                    setUp.run();
                })
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    var hooks = PluginService.bridge().blocks().hooks();
                    try (Subscription places =
                                    hooks.placeBlock().subscribe(event -> event.cancelled(true));
                            Subscription breaks =
                                    refuseFrom == NOBODY_ASKS_BREAKS
                                            ? null
                                            : hooks.breakBlock()
                                                    .subscribe(event ->
                                                            event.cancelled(
                                                                    refuseFrom >= 0
                                                                            && event.z()
                                                                                    >= pos.getZ()
                                                                                            + refuseFrom))) {
                        Outcome outcome = click(helper, player, pos);
                        String now = row(level, pos);
                        if (refuseFrom < 0) {
                            require(
                                    helper,
                                    outcome.equals(stock[0]) && now.equals(left[0]),
                                    outcome + " " + now + " not " + stock[0] + " " + left[0]);
                        } else {
                            require(
                                    helper,
                                    outcome.unchanged()
                                            && outcome.gained() == 0
                                            && now.equals(left[1]),
                                    "refused, but " + outcome + " " + now);
                        }
                    }
                    level.getServer().getPlayerList().remove(player);
                })
                .thenSucceed();
    }

    private static java.util.function.Consumer<BlockPos> belt(GameTestHelper helper) {
        return pos -> {
            BlockState shaft =
                    BuiltInRegistries.BLOCK
                            .get(ResourceLocation.parse("create:shaft"))
                            .defaultBlockState()
                            .setValue(BlockStateProperties.AXIS, Direction.Axis.X);
            helper.getLevel().setBlock(pos, shaft, 3);
            helper.getLevel().setBlock(pos.offset(0, 0, 3), shaft, 3);
            try {
                Class.forName("com.simibubi.create.content.kinetics.belt.item.BeltConnectorItem")
                        .getMethod(
                                "createBelts",
                                net.minecraft.world.level.Level.class,
                                BlockPos.class,
                                BlockPos.class)
                        .invoke(null, helper.getLevel(), pos, pos.offset(0, 0, 3));
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        };
    }

    @GameTest(template = "empty", batch = BATCH + "_multi_belt")
    public static void aBeltComesDownOnce(GameTestHelper helper) {
        whole(helper, belt(helper), -1);
    }

    @GameTest(template = "empty", batch = BATCH + "_multi_border")
    public static void aBeltRefusedAtTheClickedSegmentStays(GameTestHelper helper) {
        whole(helper, belt(helper), 0);
    }

    @GameTest(template = "empty", batch = BATCH + "_multi_wire")
    public static void poweredWireComesDownOnce(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        whole(
                helper,
                pos -> {
                    for (int i = 0; i < 3; i++) {
                        level.setBlock(
                                pos.offset(0, 0, i), Blocks.REDSTONE_WIRE.defaultBlockState(), 3);
                    }
                    level.setBlock(
                            pos.offset(0, 0, -1), Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
                },
                -1);
    }

    @GameTest(template = "empty", batch = BATCH + "_multi_lever")
    public static void aPoweredLeverComesDownOnce(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        whole(
                helper,
                pos -> {
                    level.setBlock(
                            pos.offset(0, 0, 1), Blocks.REDSTONE_WIRE.defaultBlockState(), 3);
                    level.setBlock(
                            pos,
                            Blocks.LEVER
                                    .defaultBlockState()
                                    .setValue(
                                            BlockStateProperties.ATTACH_FACE,
                                            net.minecraft.world.level.block.state.properties
                                                    .AttachFace.FLOOR)
                                    .setValue(BlockStateProperties.POWERED, true),
                            3);
                },
                -1);
    }

    @GameTest(template = "empty", batch = BATCH + "_multi_comparator")
    public static void aPoweredComparatorComesDownOnce(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        whole(
                helper,
                pos -> {
                    level.setBlock(
                            pos.offset(0, 0, -1), Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
                    level.setBlock(
                            pos,
                            Blocks.COMPARATOR
                                    .defaultBlockState()
                                    .setValue(
                                            BlockStateProperties.HORIZONTAL_FACING,
                                            Direction.NORTH),
                            3);
                    level.setBlock(
                            pos.offset(0, 0, 1), Blocks.REDSTONE_WIRE.defaultBlockState(), 3);
                    level.scheduleTick(pos, Blocks.COMPARATOR, 1);
                },
                -1);
    }

    /** The torch on the hopper pops off with it: that is no placement anybody may refuse. */
    @GameTest(template = "empty", batch = BATCH + "_multi_torch")
    public static void aBlockThatPopsOffDoesNotBringTheTakenOneBack(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        whole(
                helper,
                pos -> {
                    level.setBlock(pos, Blocks.HOPPER.defaultBlockState(), 3);
                    level.setBlock(pos.above(), Blocks.REDSTONE_WIRE.defaultBlockState(), 3);
                },
                -1);
    }

    @GameTest(template = "empty", batch = BATCH + "_multi_belt_place")
    public static void aBeltComesDownOnceWithoutABreakListener(GameTestHelper helper) {
        whole(helper, belt(helper), NOBODY_ASKS_BREAKS);
    }

    /** Mekanism's bounding blocks go with their machine: they are parts of it, not placements. */
    @GameTest(template = "empty", batch = BATCH + "_multi_bounding")
    public static void aMachineWithBoundingBlocksComesDownOnce(GameTestHelper helper) {
        if (!CompatAudit.loaded("mekanism")) {
            helper.succeed();
            return;
        }
        ServerLevel level = helper.getLevel();
        whole(
                helper,
                pos -> {
                    BlockState machine =
                            BuiltInRegistries.BLOCK
                                    .get(ResourceLocation.parse("mekanism:solar_neutron_activator"))
                                    .defaultBlockState();
                    level.setBlock(pos, machine, 3);
                    // Its bounding blocks come with being placed, not with the block.
                    machine.getBlock().setPlacedBy(level, pos, machine, null, ItemStack.EMPTY);
                    require(
                            helper,
                            !level.getBlockState(pos.above()).isAir(),
                            "no bounding block was placed");
                },
                -1);
    }

    /** Items riding a belt come out once. */
    @GameTest(template = "empty", batch = BATCH + "_multi_loaded")
    public static void aLoadedBeltHandsItsItemsOutOnce(GameTestHelper helper) {
        if (!CompatAudit.loaded("create")) {
            helper.succeed();
            return;
        }
        ServerPlayer player = join(helper);
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(1, 3, 2));
        var diamond = net.minecraft.world.item.Items.DIAMOND;
        helper.startSequence()
                .thenExecute(() -> build(helper, player, pos, belt(helper)))
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    var items =
                            level.getCapability(
                                    net.neoforged.neoforge.capabilities.Capabilities.ItemHandler
                                            .BLOCK,
                                    pos.offset(0, 0, 1),
                                    Direction.UP);
                    require(helper, items != null, "the belt takes no items");
                    require(
                            helper,
                            items.insertItem(0, new ItemStack(diamond, 5), false).isEmpty(),
                            "not loaded");
                    var hooks = PluginService.bridge().blocks().hooks();
                    try (Subscription places =
                                    hooks.placeBlock().subscribe(event -> event.cancelled(true));
                            Subscription breaks = listen(helper, new ArrayList<>(), false)) {
                        click(helper, player, pos);
                    }
                    require(
                            helper,
                            count(player, pos, diamond) == 5,
                            "diamonds " + count(player, pos, diamond));
                    require(helper, !row(level, pos).contains("create:belt"), "belt stays");
                    level.getServer().getPlayerList().remove(player);
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = BATCH + "_nd_belt")
    public static void noDropsOfABelt(GameTestHelper helper) {
        if (!CompatAudit.loaded("create")) {
            helper.succeed();
            return;
        }
        ServerPlayer player = join(helper);
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(1, 3, 2));
        var connector = BuiltInRegistries.ITEM.get(ResourceLocation.parse("create:belt_connector"));
        helper.startSequence()
                .thenExecute(() -> build(helper, player, pos, belt(helper)))
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    try (Subscription breaks =
                            PluginService.bridge()
                                    .blocks()
                                    .hooks()
                                    .breakBlock()
                                    .subscribe(event -> event.dropItems(false))) {
                        click(helper, player, pos);
                    }
                    require(helper, level.getBlockState(pos).isAir(), "not removed");
                    require(
                            helper,
                            count(player, pos, connector) == 0,
                            "connectors " + count(player, pos, connector));
                    level.getServer().getPlayerList().remove(player);
                })
                .thenSucceed();
    }

    /** Create's handler for the wrenches of other mods is a take-down by wrench as well. */
    @GameTest(template = "empty", batch = BATCH + "_nd_other")
    public static void noDropsOfACreateBlockByAnotherWrench(GameTestHelper helper) {
        if (!CompatAudit.loaded("refinedstorage")) {
            helper.succeed();
            return;
        }
        noDrops(helper, "create", "create:cogwheel", "refinedstorage:wrench");
    }

    @GameTest(template = "empty", batch = BATCH + "_note")
    public static void aTakeDownNoteIsOfItsPlayer(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        ServerPlayer other = join(helper);
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(1, 3, 2));
        ModBreakSupport.noting(true);
        ModBreakSupport.allowed(level, player, pos);
        require(helper, ModBreakSupport.noted(level, player, pos), "not noted");
        require(helper, !ModBreakSupport.noted(level, other, pos), "noted for another player");
        ModBreakSupport.noting(false);
        BlockState rail = Blocks.RAIL.defaultBlockState();
        require(
                helper,
                !ModBreakSupport.leftBehind(rail, Blocks.POWERED_RAIL.defaultBlockState()),
                "a rail for a rail is a placement");
        require(
                helper,
                !ModBreakSupport.leftBehind(rail, Blocks.STONE.defaultBlockState()),
                "stone for a rail is a placement");
        level.getServer().getPlayerList().remove(player);
        level.getServer().getPlayerList().remove(other);
        helper.succeed();
    }

    // ---- One break event per click, as for a break by hand -------------------------------

    /** Sets a scene, clicks once without a plugin's say in {@code SETTLE} ticks, then checks. */
    private static void scene(
            GameTestHelper helper,
            String modId,
            java.util.function.Consumer<BlockPos> build,
            java.util.function.BiConsumer<ServerPlayer, BlockPos> check) {
        if (!CompatAudit.loaded(modId)) {
            helper.succeed();
            return;
        }
        ServerPlayer player = join(helper);
        BlockPos pos = helper.absolutePos(new BlockPos(1, 3, 2));
        helper.startSequence()
                .thenExecute(() -> build(helper, player, pos, build))
                .thenIdle(SETTLE)
                .thenExecute(() -> {
                    check.accept(player, pos);
                    helper.getLevel().getServer().getPlayerList().remove(player);
                })
                .thenSucceed();
    }

    /**
     * An auto-pickup plugin that pays its own copy at every break event, on a structure whose far
     * end it would refuse: it is asked once, about the clicked block, and pays once.
     */
    private static void paysOnce(
            GameTestHelper helper, String modId, java.util.function.Consumer<BlockPos> build) {
        scene(
                helper,
                modId,
                build,
                (player, pos) -> {
                    var paper = net.minecraft.world.item.Items.PAPER;
                    int[] events = new int[1];
                    int far = pos.getZ() + 1;
                    try (Subscription breaks =
                            PluginService.bridge()
                                    .blocks()
                                    .hooks()
                                    .breakBlock()
                                    .subscribe(event -> {
                                        events[0]++;
                                        if (event.z() >= far) {
                                            event.cancelled(true);
                                            return;
                                        }
                                        event.dropItems(false);
                                        player.getInventory().add(new ItemStack(paper));
                                    })) {
                        for (int i = 0; i < 3; i++) {
                            if (!helper.getLevel().getBlockState(pos).isAir()) {
                                click(helper, player, pos);
                            }
                        }
                    }
                    require(
                            helper,
                            events[0] == 1 && count(player, pos, paper) == 1,
                            "events " + events[0] + ", copies " + count(player, pos, paper));
                });
    }

    @GameTest(template = "empty", batch = BATCH + "_pay_belt")
    public static void aBeltPaysAnAutoPickupOnce(GameTestHelper helper) {
        paysOnce(helper, "create", belt(helper));
    }

    @GameTest(template = "empty", batch = BATCH + "_pay_miner")
    public static void aDigitalMinerPaysAnAutoPickupOnce(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        paysOnce(
                helper,
                "mekanism",
                pos -> {
                    BlockState miner =
                            BuiltInRegistries.BLOCK
                                    .get(ResourceLocation.parse("mekanism:digital_miner"))
                                    .defaultBlockState();
                    level.setBlock(pos, miner, 3);
                    miner.getBlock().setPlacedBy(level, pos, miner, null, ItemStack.EMPTY);
                });
    }

    /** The controller between two crushing wheels is emptied when one wheel goes. */
    @GameTest(template = "empty", batch = BATCH + "_multi_crusher")
    public static void aCrushingWheelComesDownOnce(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        whole(
                helper,
                pos -> {
                    BlockState wheel =
                            BuiltInRegistries.BLOCK
                                    .get(ResourceLocation.parse("create:crushing_wheel"))
                                    .defaultBlockState()
                                    .setValue(BlockStateProperties.AXIS, Direction.Axis.X);
                    level.setBlock(pos, wheel, 3);
                    level.setBlock(pos.offset(0, 0, 2), wheel, 3);
                    try {
                        wheel.getBlock()
                                .getClass()
                                .getMethod(
                                        "updateControllers",
                                        BlockState.class,
                                        net.minecraft.world.level.Level.class,
                                        BlockPos.class,
                                        Direction.class)
                                .invoke(wheel.getBlock(), wheel, level, pos, Direction.SOUTH);
                    } catch (ReflectiveOperationException e) {
                        throw new IllegalStateException(e);
                    }
                },
                -1);
    }

    private static int parts(ServerLevel level, BlockPos pos) {
        Object host = level.getBlockEntity(pos);
        if (host == null) {
            return 0;
        }
        try {
            var get = host.getClass().getMethod("getPart", Direction.class);
            int count = get.invoke(host, (Object) null) == null ? 0 : 1;
            for (Direction side : Direction.values()) {
                count += get.invoke(host, side) == null ? 0 : 1;
            }
            return count;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void cableBus(ServerLevel level, BlockPos pos) {
        level.setBlock(
                pos,
                BuiltInRegistries.BLOCK
                        .get(ResourceLocation.parse("ae2:cable_bus"))
                        .defaultBlockState(),
                3);
        Object host = level.getBlockEntity(pos);
        try {
            java.lang.reflect.Method add = null;
            for (var method : host.getClass().getMethods()) {
                if (method.getName().equals("addPart") && method.getParameterCount() == 3) {
                    add = method;
                }
            }
            Object[][] wanted = {
                {"ae2:fluix_glass_cable", null},
                {"ae2:terminal", Direction.UP},
                {"ae2:crafting_terminal", Direction.NORTH},
                {"ae2:storage_bus", Direction.SOUTH}
            };
            for (Object[] part : wanted) {
                add.invoke(
                        host,
                        BuiltInRegistries.ITEM.get(ResourceLocation.parse((String) part[0])),
                        part[1],
                        null);
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** With drops off a cable bus loses the part the wrench takes, and no more. */
    @GameTest(template = "empty", batch = BATCH + "_part_bus")
    public static void noDropsTakesOnePartOfACableBus(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        scene(
                helper,
                "ae2",
                pos -> cableBus(level, pos),
                (player, pos) -> {
                    int before = parts(level, pos);
                    require(helper, before == 4, "parts " + before);
                    Outcome outcome;
                    try (Subscription breaks =
                            PluginService.bridge()
                                    .blocks()
                                    .hooks()
                                    .breakBlock()
                                    .subscribe(event -> event.dropItems(false))) {
                        outcome = click(helper, player, pos);
                    }
                    require(
                            helper,
                            parts(level, pos) == 3 && outcome.gained() == 0,
                            "parts " + parts(level, pos) + " " + outcome);
                    // Without the listener: the part on the north face, one part and one item.
                    ItemStack wrench = player.getMainHandItem();
                    player.gameMode.useItemOn(
                            player,
                            level,
                            wrench,
                            InteractionHand.MAIN_HAND,
                            new BlockHitResult(
                                    Vec3.atCenterOf(pos).add(0, 0, -0.5),
                                    Direction.NORTH,
                                    pos,
                                    false));
                    int gained =
                            player.getInventory().items.stream()
                                    .filter(item -> !item.isEmpty() && !item.is(wrench.getItem()))
                                    .mapToInt(ItemStack::getCount)
                                    .sum();
                    require(
                            helper,
                            parts(level, pos) == 2 && gained == 1,
                            "afterwards " + parts(level, pos) + " gained " + gained);
                });
    }

    /** With drops off the cart assembler goes and its rail stays, as with the wrench alone. */
    @GameTest(template = "empty", batch = BATCH + "_part_cart")
    public static void noDropsLeavesTheRailOfACartAssembler(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        scene(
                helper,
                "create",
                pos ->
                        level.setBlock(
                                pos,
                                BuiltInRegistries.BLOCK
                                        .get(ResourceLocation.parse("create:cart_assembler"))
                                        .defaultBlockState(),
                                3),
                (player, pos) -> {
                    Outcome outcome;
                    try (Subscription breaks =
                            PluginService.bridge()
                                    .blocks()
                                    .hooks()
                                    .breakBlock()
                                    .subscribe(event -> event.dropItems(false))) {
                        outcome = click(helper, player, pos);
                    }
                    require(
                            helper,
                            level.getBlockState(pos).getBlock()
                                            instanceof net.minecraft.world.level.block.BaseRailBlock
                                    && !level.getBlockState(pos)
                                            .getBlock()
                                            .getDescriptionId()
                                            .contains("cart_assembler")
                                    && outcome.gained() == 0,
                            level.getBlockState(pos) + " " + outcome);
                });
    }

    /** A handler that replaces the block stops the wrench, on Create's own BreakEvent too. */
    @GameTest(template = "empty", batch = BATCH + "_nd_replaced")
    public static void aReplacedCreateBlockIsNotTaken(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        scene(
                helper,
                "create",
                pos ->
                        level.setBlock(
                                pos,
                                BuiltInRegistries.BLOCK
                                        .get(ResourceLocation.parse("create:cogwheel"))
                                        .defaultBlockState(),
                                3),
                (player, pos) -> {
                    Outcome outcome;
                    try (Subscription breaks =
                            PluginService.bridge()
                                    .blocks()
                                    .hooks()
                                    .breakBlock()
                                    .subscribe(event ->
                                            level.setBlock(
                                                    pos,
                                                    Blocks.GOLD_BLOCK.defaultBlockState(),
                                                    3))) {
                        outcome = click(helper, player, pos);
                    }
                    require(
                            helper,
                            level.getBlockState(pos).is(Blocks.GOLD_BLOCK) && outcome.gained() == 0,
                            level.getBlockState(pos) + " " + outcome);
                });
    }

    // ---- Contents are not drops ------------------------------------------------------------

    /** With drops off the machine goes without its own item, and what was in it is still given. */
    private static void keepsContents(GameTestHelper helper, String machine, String content) {
        ServerLevel level = helper.getLevel();
        scene(
                helper,
                "ae2",
                pos -> {
                    level.setBlock(
                            pos,
                            BuiltInRegistries.BLOCK
                                    .get(ResourceLocation.parse(machine))
                                    .defaultBlockState(),
                            3);
                    Object entity = level.getBlockEntity(pos);
                    try {
                        Object inventory =
                                entity.getClass().getMethod("getInternalInventory").invoke(entity);
                        Class.forName(
                                        "appeng.api.inventories.InternalInventory",
                                        false,
                                        entity.getClass().getClassLoader())
                                .getMethod("setItemDirect", int.class, ItemStack.class)
                                .invoke(
                                        inventory,
                                        0,
                                        new ItemStack(
                                                BuiltInRegistries.ITEM.get(
                                                        ResourceLocation.parse(content))));
                    } catch (ReflectiveOperationException e) {
                        throw new IllegalStateException(e);
                    }
                },
                (player, pos) -> {
                    try (Subscription breaks =
                            PluginService.bridge()
                                    .blocks()
                                    .hooks()
                                    .breakBlock()
                                    .subscribe(event -> event.dropItems(false))) {
                        click(helper, player, pos);
                    }
                    int kept =
                            count(
                                    player,
                                    pos,
                                    BuiltInRegistries.ITEM.get(ResourceLocation.parse(content)));
                    int machines =
                            count(
                                    player,
                                    pos,
                                    BuiltInRegistries.ITEM.get(ResourceLocation.parse(machine)));
                    require(
                            helper,
                            level.getBlockState(pos).isAir() && kept == 1 && machines == 0,
                            "contents " + kept + ", machines " + machines);
                });
    }

    @GameTest(template = "empty", batch = BATCH + "_keep_drive")
    public static void noDropsKeepsTheCellOfADrive(GameTestHelper helper) {
        keepsContents(helper, "ae2:drive", "ae2:item_storage_cell_64k");
    }

    @GameTest(template = "empty", batch = BATCH + "_keep_inscriber")
    public static void noDropsKeepsWhatIsInAnInscriber(GameTestHelper helper) {
        keepsContents(helper, "ae2:inscriber", "minecraft:diamond");
    }

    // ---- Hand-outs that Create makes before its BreakEvent --------------------------------

    /** Two chain conveyors with a chain between them, set as the block entities keep it. */
    @SuppressWarnings("unchecked")
    private static void chained(ServerLevel level, BlockPos pos) {
        BlockState conveyor =
                BuiltInRegistries.BLOCK
                        .get(ResourceLocation.parse("create:chain_conveyor"))
                        .defaultBlockState();
        BlockPos other = pos.offset(0, 0, 4);
        level.setBlock(pos, conveyor, 3);
        level.setBlock(other, conveyor, 3);
        try {
            Object near = level.getBlockEntity(pos);
            Object far = level.getBlockEntity(other);
            var connections = near.getClass().getField("connections");
            ((java.util.Set<BlockPos>) connections.get(near)).add(other.subtract(pos));
            ((java.util.Set<BlockPos>) connections.get(far)).add(pos.subtract(other));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void copycat(ServerLevel level, BlockPos pos) {
        level.setBlock(
                pos,
                BuiltInRegistries.BLOCK
                        .get(ResourceLocation.parse("create:copycat_panel"))
                        .defaultBlockState(),
                3);
        Object entity = level.getBlockEntity(pos);
        try {
            entity.getClass()
                    .getMethod("setMaterial", BlockState.class)
                    .invoke(entity, Blocks.DIAMOND_BLOCK.defaultBlockState());
            entity.getClass()
                    .getMethod("setConsumedItem", ItemStack.class)
                    .invoke(entity, new ItemStack(Blocks.DIAMOND_BLOCK));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A click that need not sneak. */
    private static void touch(
            GameTestHelper helper, ServerPlayer player, BlockPos pos, boolean sneak) {
        ItemStack held = player.getMainHandItem();
        player.setShiftKeyDown(sneak);
        player.setPose(
                sneak
                        ? net.minecraft.world.entity.Pose.CROUCHING
                        : net.minecraft.world.entity.Pose.STANDING);
        player.gameMode.useItemOn(
                player,
                helper.getLevel(),
                held,
                InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(pos).add(0, 0.5, 0), Direction.UP, pos, false));
    }

    /**
     * Refused, three clicks give nothing and change no block; allowed, one click asks once and
     * hands {@code item} out.
     */
    private static void askedFirst(
            GameTestHelper helper,
            java.util.function.Consumer<BlockPos> build,
            boolean sneak,
            net.minecraft.world.item.Item item) {
        scene(
                helper,
                "create",
                build,
                (player, pos) -> {
                    ServerLevel level = helper.getLevel();
                    BlockState before = level.getBlockState(pos);
                    int[] asked = new int[1];
                    boolean[] refuse = {true};
                    try (Subscription breaks =
                            PluginService.bridge()
                                    .blocks()
                                    .hooks()
                                    .breakBlock()
                                    .subscribe(event -> {
                                        asked[0]++;
                                        event.cancelled(refuse[0]);
                                    })) {
                        for (int i = 0; i < 3; i++) {
                            touch(helper, player, pos, sneak);
                        }
                        require(
                                helper,
                                count(player, pos, item) == 0 && level.getBlockState(pos) == before,
                                "refused, but " + count(player, pos, item) + " given");
                        asked[0] = 0;
                        refuse[0] = false;
                        touch(helper, player, pos, sneak);
                    }
                    require(
                            helper,
                            asked[0] == 1 && count(player, pos, item) > 0,
                            "allowed: asked " + asked[0] + ", given " + count(player, pos, item));
                });
    }

    @GameTest(template = "empty", batch = BATCH + "_first_chain")
    public static void aChainConveyorAsksBeforeItsChains(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        askedFirst(helper, pos -> chained(level, pos), true, net.minecraft.world.item.Items.CHAIN);
    }

    @GameTest(template = "empty", batch = BATCH + "_first_copycat")
    public static void aCopycatAsksBeforeItsMaterial(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        askedFirst(
                helper,
                pos -> copycat(level, pos),
                true,
                net.minecraft.world.item.Items.DIAMOND_BLOCK);
    }

    @GameTest(template = "empty", batch = BATCH + "_first_material")
    public static void takingTheMaterialOfACopycatAsks(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        askedFirst(
                helper,
                pos -> copycat(level, pos),
                false,
                net.minecraft.world.item.Items.DIAMOND_BLOCK);
    }

    /** With drops off the copycat is not given; its material, which it holds, is. */
    @GameTest(template = "empty", batch = BATCH + "_keep_copycat")
    public static void noDropsKeepsTheMaterialOfACopycat(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        scene(
                helper,
                "create",
                pos -> copycat(level, pos),
                (player, pos) -> {
                    try (Subscription breaks =
                            PluginService.bridge()
                                    .blocks()
                                    .hooks()
                                    .breakBlock()
                                    .subscribe(event -> event.dropItems(false))) {
                        click(helper, player, pos);
                    }
                    int material = count(player, pos, net.minecraft.world.item.Items.DIAMOND_BLOCK);
                    int copycats =
                            count(
                                    player,
                                    pos,
                                    BuiltInRegistries.ITEM.get(
                                            ResourceLocation.parse("create:copycat_panel")));
                    require(
                            helper,
                            level.getBlockState(pos).isAir() && material == 1 && copycats == 0,
                            "material " + material + ", copycats " + copycats);
                });
    }

    // ---- Tracks, factory panels and facades ------------------------------------------------

    private static net.minecraft.world.item.Item item(String id) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
    }

    private static Object couple(Object first, Object second) throws ReflectiveOperationException {
        return Class.forName("net.createmod.catnip.data.Couple")
                .getMethod("create", Object.class, Object.class)
                .invoke(null, first, second);
    }

    /** Two track ends joined by a curve, as the block entities keep it. */
    private static void curve(ServerLevel level, BlockPos pos) {
        BlockPos other = pos.offset(0, 0, 4);
        Block block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:track"));
        var turn =
                (net.minecraft.world.level.block.state.properties.BooleanProperty)
                        block.getStateDefinition().getProperty("turn");
        level.setBlock(pos, block.defaultBlockState().setValue(turn, true), 3);
        level.setBlock(other, block.defaultBlockState().setValue(turn, true), 3);
        try {
            String tracks = "com.simibubi.create.content.trains.track.";
            Class<?> bezier = Class.forName(tracks + "BezierConnection");
            Object material =
                    Class.forName(tracks + "TrackMaterial").getField("ANDESITE").get(null);
            Vec3 along = new Vec3(0, 0, 1);
            Vec3 up = new Vec3(0, 1, 0);
            Object connection = null;
            for (var constructor : bezier.getConstructors()) {
                if (constructor.getParameterCount() == 7) {
                    connection =
                            constructor.newInstance(
                                    couple(pos, other),
                                    couple(
                                            Vec3.atBottomCenterOf(pos).add(along.scale(.5)),
                                            Vec3.atBottomCenterOf(other).subtract(along.scale(.5))),
                                    couple(along, along.scale(-1)),
                                    couple(up, up),
                                    true,
                                    false,
                                    material);
                }
            }
            Object near = level.getBlockEntity(pos);
            Object far = level.getBlockEntity(other);
            near.getClass().getMethod("addConnection", bezier).invoke(near, connection);
            far.getClass()
                    .getMethod("addConnection", bezier)
                    .invoke(far, bezier.getMethod("secondary").invoke(connection));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    @GameTest(template = "empty", batch = BATCH + "_first_track")
    public static void aTrackAsksBeforeItsCurveRails(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        askedFirst(helper, pos -> curve(level, pos), true, item("create:track"));
    }

    private static void panels(ServerLevel level, BlockPos pos) {
        level.setBlock(
                pos,
                BuiltInRegistries.BLOCK
                        .get(ResourceLocation.parse("create:factory_gauge"))
                        .defaultBlockState()
                        .setValue(
                                BlockStateProperties.ATTACH_FACE,
                                net.minecraft.world.level.block.state.properties.AttachFace.FLOOR),
                3);
        Object entity = level.getBlockEntity(pos);
        try {
            Class<?> slot =
                    Class.forName(
                            "com.simibubi.create.content.logistics.factoryBoard"
                                    + ".FactoryPanelBlock$PanelSlot");
            for (Object each : slot.getEnumConstants()) {
                entity.getClass()
                        .getMethod("addPanel", slot, UUID.class)
                        .invoke(entity, each, UUID.randomUUID());
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * One click refused, one with drops off, one without a say: nothing, a part gone and nothing
     * given, a part gone and its item given. {@code left} tells the parts from one another.
     */
    private static void takesAPart(
            GameTestHelper helper,
            String modId,
            java.util.function.Consumer<BlockPos> build,
            net.minecraft.world.item.Item part,
            java.util.function.Function<BlockPos, String> left,
            Direction face) {
        scene(
                helper,
                modId,
                build,
                (player, pos) -> {
                    var hooks = PluginService.bridge().blocks().hooks();
                    String before = left.apply(pos);
                    try (Subscription breaks =
                            hooks.breakBlock().subscribe(event -> event.cancelled(true))) {
                        onFace(player, pos, face);
                    }
                    require(
                            helper,
                            left.apply(pos).equals(before) && count(player, pos, part) == 0,
                            "refused: " + left.apply(pos) + ", " + count(player, pos, part));
                    try (Subscription breaks =
                            hooks.breakBlock().subscribe(event -> event.dropItems(false))) {
                        onFace(player, pos, face);
                    }
                    require(
                            helper,
                            !left.apply(pos).equals(before) && count(player, pos, part) == 0,
                            "drops off: " + left.apply(pos) + ", " + count(player, pos, part));
                });
    }

    private static void onFace(ServerPlayer player, BlockPos pos, Direction face) {
        player.setShiftKeyDown(true);
        player.setPose(net.minecraft.world.entity.Pose.CROUCHING);
        Vec3 at = Vec3.atCenterOf(pos).add(Vec3.atLowerCornerOf(face.getNormal()).scale(.5));
        player.gameMode.useItemOn(
                player,
                player.serverLevel(),
                player.getMainHandItem(),
                InteractionHand.MAIN_HAND,
                new BlockHitResult(at, face, pos, false));
    }

    private static String panelCount(ServerLevel level, BlockPos pos) {
        Object entity = level.getBlockEntity(pos);
        if (entity == null) {
            return "gone";
        }
        try {
            return String.valueOf(entity.getClass().getMethod("activePanels").invoke(entity));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    @GameTest(template = "empty", batch = BATCH + "_part_panel")
    public static void aFactoryPanelHandsNothingOutWithDropsOff(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        takesAPart(
                helper,
                "create",
                pos -> panels(level, pos),
                item("create:factory_gauge"),
                pos -> panelCount(level, pos),
                Direction.UP);
    }

    private static boolean facaded(ServerLevel level, BlockPos pos) {
        Object host = level.getBlockEntity(pos);
        try {
            Object box = host.getClass().getMethod("getFacadeContainer").invoke(host);
            return Class.forName("appeng.api.parts.IFacadeContainer")
                            .getMethod("getFacade", Direction.class)
                            .invoke(box, Direction.EAST)
                    != null;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void facadedBus(ServerLevel level, BlockPos pos) {
        cableBus(level, pos);
        Object host = level.getBlockEntity(pos);
        try {
            var facade = item("ae2:facade");
            Object stack =
                    facade.getClass()
                            .getMethod("createFacadeForItemUnchecked", ItemStack.class)
                            .invoke(facade, new ItemStack(Blocks.STONE));
            Object part =
                    facade.getClass()
                            .getMethod("createPartFromItemStack", ItemStack.class, Direction.class)
                            .invoke(facade, stack, Direction.EAST);
            Object box = host.getClass().getMethod("getFacadeContainer").invoke(host);
            for (var method : Class.forName("appeng.api.parts.IFacadeContainer").getMethods()) {
                if (method.getName().equals("addFacade")) {
                    method.invoke(box, part);
                }
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        require(facaded(level, pos), "no facade");
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }

    @GameTest(template = "empty", batch = BATCH + "_part_facade")
    public static void aFacadeIsNotHandedOutWithDropsOff(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        takesAPart(
                helper,
                "ae2",
                pos -> facadedBus(level, pos),
                item("ae2:facade"),
                pos -> String.valueOf(facaded(level, pos)),
                Direction.EAST);
    }

    /**
     * Taking a copycat's material leaves the block. A plugin that switched the drops off has given
     * its own copycat for it, so the block goes too, or every click would give one more.
     */
    @GameTest(template = "empty", batch = BATCH + "_part_copycat")
    public static void aPlainClickOnACopycatPaysAnAutoPickupOnce(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        scene(
                helper,
                "create",
                pos -> copycat(level, pos),
                (player, pos) -> {
                    var panel = item("create:copycat_panel");
                    var material = net.minecraft.world.item.Items.DIAMOND_BLOCK;
                    try (Subscription breaks =
                            PluginService.bridge()
                                    .blocks()
                                    .hooks()
                                    .breakBlock()
                                    .subscribe(event -> {
                                        event.dropItems(false);
                                        player.getInventory().add(new ItemStack(panel));
                                    })) {
                        for (int i = 0; i < 3; i++) {
                            if (!level.getBlockState(pos).isAir()) {
                                touch(helper, player, pos, false);
                            }
                        }
                    }
                    require(
                            helper,
                            level.getBlockState(pos).isAir()
                                    && count(player, pos, panel) == 1
                                    && count(player, pos, material) == 1,
                            "copycats "
                                    + count(player, pos, panel)
                                    + ", material "
                                    + count(player, pos, material));
                });
    }
}
