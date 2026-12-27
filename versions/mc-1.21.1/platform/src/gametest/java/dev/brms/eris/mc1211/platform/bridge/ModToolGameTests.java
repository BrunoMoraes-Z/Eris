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
}
