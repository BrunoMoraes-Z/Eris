// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.Vec3d;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.ModBreakSupport;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.entity.player.CanPlayerSleepEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * ADR-072 piece B1: what a player does and the state around it, through the bridge. A test joins
 * its own player, subscribes, acts and closes in one tick.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings({"try", "removal"}) // held subscriptions; the only way to a player in the level
public final class PlayerActionGameTests {

    private static final String BATCH = "eris_player_actions";

    private static final BlockPos STAND = new BlockPos(2, 2, 2);

    private PlayerActionGameTests() {}

    private record Joined(ServerPlayer player, EmbeddedChannel channel, PlayerBridge bridge) {

        int heldSlotPackets() {
            int count = 0;
            for (Object message : channel.outboundMessages()) {
                if (message instanceof ClientboundContainerSetSlotPacket packet
                        && packet.getContainerId()
                                == ClientboundContainerSetSlotPacket.PLAYER_INVENTORY) {
                    count++;
                }
            }
            return count;
        }
    }

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge;
    }

    private static Joined join(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-a-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        player.getInventory().clearContent();
        BlockPos at = helper.absolutePos(STAND);
        player.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        channel.outboundMessages().clear();
        return new Joined(player, channel, bridge(helper).wrap(player));
    }

    private static void leave(GameTestHelper helper, ServerPlayer player) {
        var list = helper.getLevel().getServer().getPlayerList();
        ServerPlayer live = list.getPlayer(player.getUUID());
        if (live != null) {
            list.remove(live);
        }
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static <T> void equal(GameTestHelper helper, T actual, T expected, String what) {
        require(helper, expected.equals(actual), what + ": " + actual + " instead of " + expected);
    }

    private static List<ItemEntity> items(GameTestHelper helper, BlockPos around) {
        return helper.getLevel()
                .getEntitiesOfClass(ItemEntity.class, new AABB(around).inflate(2.5));
    }

    private static int count(GameTestHelper helper, BlockPos around) {
        return items(helper, around).stream().mapToInt(e -> e.getItem().getCount()).sum();
    }

    private static void clearItems(GameTestHelper helper, BlockPos around) {
        items(helper, around).forEach(ItemEntity::discard);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPlayersStateIsReadAndWritten(GameTestHelper helper) {
        require(helper, MixinAudit.isApplied("PlayerListSaveInvoker"), "save invoker not applied");
        Joined joined = join(helper);
        ServerPlayer player = joined.player();
        PlayerBridge bridge = joined.bridge();
        try {
            bridge.setSprinting(true);
            require(helper, bridge.isSprinting() && player.isSprinting(), "sprinting");
            bridge.setSprinting(false);

            bridge.resetAttackStrength();
            require(helper, bridge.attackStrength(0) == 0, "reset: " + bridge.attackStrength(0));
            equal(
                    helper,
                    bridge.attackPeriod(),
                    player.getCurrentItemAttackStrengthDelay(),
                    "period");
            equal(helper, bridge.attackStrength(100), 1f, "ahead");

            player.getFoodData().setExhaustion(1.5f);
            equal(helper, bridge.exhaustion(), 1.5f, "exhaustion");

            // The game keeps this one and does not set it on a change, unlike Paper.
            equal(
                    helper,
                    bridge.previousGameMode().isPresent(),
                    player.gameMode.getPreviousGameModeForPlayer() != null,
                    "previous mode of a new player");
            net.minecraft.nbt.CompoundTag modes = new net.minecraft.nbt.CompoundTag();
            modes.putInt("playerGameType", GameType.SURVIVAL.getId());
            modes.putInt("previousPlayerGameType", GameType.CREATIVE.getId());
            player.loadGameTypes(modes);
            equal(
                    helper,
                    bridge.previousGameMode(),
                    java.util.Optional.of(dev.brms.eris.bridge.GameModeKind.CREATIVE),
                    "previous mode");

            require(helper, bridge.lastDeathPoint().isEmpty(), "no death yet");
            var here = bridge.location();
            bridge.setLastDeathPoint(here);
            equal(
                    helper,
                    player.getLastDeathLocation().orElseThrow().pos(),
                    BlockPos.containing(here.x(), here.y(), here.z()),
                    "death point");
            equal(
                    helper,
                    bridge.lastDeathPoint().orElseThrow().worldKey(),
                    here.worldKey(),
                    "world");
            bridge.setLastDeathPoint(null);
            require(helper, player.getLastDeathLocation().isEmpty(), "forgotten");

            bridge.resetIdle();
            require(helper, bridge.idleMillis() < 1000, "idle: " + bridge.idleMillis());

            bridge.giveLevels(3);
            equal(helper, player.experienceLevel, 3, "levels");
            equal(helper, bridge.experienceToNextLevel(), player.getXpNeededForNextLevel(), "next");

            require(helper, !bridge.isBlocking() && bridge.itemUse().isEmpty(), "idle hands");
            player.getInventory().setItem(player.getInventory().selected, new ItemStack(Items.BOW));
            player.getInventory().setItem(9, new ItemStack(Items.ARROW));
            player.startUsingItem(net.minecraft.world.InteractionHand.MAIN_HAND);
            require(helper, bridge.itemUse().isPresent(), "drawing a bow");
            player.stopUsingItem();

            require(helper, bridge.fishingHook().isEmpty(), "no hook");
            require(helper, bridge.spectated().isEmpty(), "own eyes");
            var stand = helper.spawn(net.minecraft.world.entity.EntityType.ARMOR_STAND, STAND);
            bridge.setSpectated(bridge(helper).entity(stand));
            require(helper, player.getCamera() == player, "not a spectator");
            player.setGameMode(GameType.SPECTATOR);
            bridge.setSpectated(bridge(helper).entity(stand));
            require(helper, player.getCamera() == stand, "spectating");
            equal(helper, bridge.spectated().orElseThrow().uuid(), stand.getUUID(), "target");
            bridge.setSpectated(null);
            require(helper, player.getCamera() == player, "ended");
            player.setGameMode(GameType.SURVIVAL);
            stand.discard();

            Vec3 target = player.getEyePosition().add(0, 0, 5);
            bridge.lookAt(new Vec3d(target.x, target.y, target.z), true);
            require(helper, Math.abs(player.getYRot()) < 0.01f, "yaw: " + player.getYRot());
            bridge.saveData();
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aCooldownIsAskedOnceAndReadBack(GameTestHelper helper) {
        Joined joined = join(helper);
        PlayerBridge bridge = joined.bridge();
        String pearl = "minecraft:ender_pearl";
        try {
            AtomicInteger asked = new AtomicInteger();
            try (Subscription s =
                    bridge(helper)
                            .hooks()
                            .items()
                            .cooldown()
                            .subscribe(e -> asked.incrementAndGet())) {
                bridge.setItemCooldown(pearl, 40);
            }
            equal(helper, asked.get(), 1, "asked");
            equal(helper, bridge.itemCooldown(pearl), 40, "ticks");
            require(
                    helper,
                    joined.player().getCooldowns().isOnCooldown(Items.ENDER_PEARL),
                    "the game knows it");
            bridge.setItemCooldown(pearl, 0);
            equal(helper, bridge.itemCooldown(pearl), 0, "taken away");
            try (Subscription s =
                    bridge(helper).hooks().items().cooldown().subscribe(e -> e.cancelled(true))) {
                bridge.setItemCooldown(pearl, 40);
            }
            equal(helper, bridge.itemCooldown(pearl), 0, "refused");
            bridge.setItemCooldown("missing:item", 40);
            equal(helper, bridge.itemCooldown("missing:item"), 0, "unknown item");
            require(
                    helper,
                    !joined.player().getCooldowns().isOnCooldown(Items.AIR),
                    "an unknown key cooled air");
        } finally {
            leave(helper, joined.player());
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPluginsBreakGoesThroughTheGame(GameTestHelper helper) {
        ErisGameBridge game = bridge(helper);
        var blocks = game.blocks().hooks();
        Joined joined = join(helper);
        ServerPlayer player = joined.player();
        PlayerBridge bridge = joined.bridge();
        BlockPos at = helper.absolutePos(new BlockPos(3, 2, 2));
        BlockPos other = helper.absolutePos(new BlockPos(1, 2, 2));
        try {
            player.getInventory()
                    .setItem(player.getInventory().selected, new ItemStack(Items.IRON_PICKAXE));
            ItemStack tool = player.getMainHandItem();
            helper.getLevel().setBlock(at, Blocks.IRON_ORE.defaultBlockState(), 3);
            require(helper, bridge.digSpeed(at.getX(), at.getY(), at.getZ()) > 0, "no dig speed");

            Consumer<BlockEvent.BreakEvent> mod =
                    e -> {
                        if (e.getPlayer() == player) {
                            e.setCanceled(true);
                        }
                    };
            NeoForge.EVENT_BUS.addListener(BlockEvent.BreakEvent.class, mod);
            try {
                require(helper, !bridge.breakBlock(at.getX(), at.getY(), at.getZ()), "mod refused");
            } finally {
                NeoForge.EVENT_BUS.unregister(mod);
            }
            try (Subscription s = blocks.breakBlock().subscribe(e -> e.cancelled(true))) {
                require(helper, !bridge.breakBlock(at.getX(), at.getY(), at.getZ()), "refused");
            }
            require(helper, helper.getLevel().getBlockState(at).is(Blocks.IRON_ORE), "block gone");
            equal(helper, tool.getDamageValue(), 0, "wear of refusals");
            equal(helper, count(helper, at), 0, "drops of refusals");

            // The handler asks for the same block: one break, one drop, one point of wear.
            AtomicInteger asked = new AtomicInteger();
            List<Boolean> inner = new ArrayList<>();
            try (Subscription s =
                    blocks.breakBlock()
                            .subscribe(e -> {
                                asked.incrementAndGet();
                                inner.add(bridge.breakBlock(at.getX(), at.getY(), at.getZ()));
                            })) {
                require(helper, bridge.breakBlock(at.getX(), at.getY(), at.getZ()), "not broken");
            }
            equal(helper, asked.get(), 1, "asked");
            equal(helper, inner, List.of(false), "the nested call");
            equal(helper, count(helper, at), 1, "drops");
            equal(helper, tool.getDamageValue(), 1, "wear");
            clearItems(helper, at);

            // Another block from the handler: the outer refusal of drops stays its own.
            helper.getLevel().setBlock(at, Blocks.IRON_ORE.defaultBlockState(), 3);
            helper.getLevel().setBlock(other, Blocks.GOLD_ORE.defaultBlockState(), 3);
            try (Subscription s =
                            blocks.breakBlock()
                                    .subscribe(e -> {
                                        if (e.x() == at.getX()) {
                                            e.dropItems(false);
                                            bridge.breakBlock(
                                                    other.getX(), other.getY(), other.getZ());
                                        }
                                    });
                    Subscription drops = blocks.dropItems().subscribe(e -> {})) {
                require(helper, bridge.breakBlock(at.getX(), at.getY(), at.getZ()), "outer");
            }
            require(helper, helper.getLevel().getBlockState(other).isAir(), "inner stands");
            List<ItemEntity> fallen = items(helper, at);
            require(
                    helper,
                    fallen.stream().noneMatch(e -> e.getItem().is(Items.RAW_IRON)),
                    "the outer block dropped");
            equal(
                    helper,
                    fallen.stream()
                            .filter(e -> e.getItem().is(Items.RAW_GOLD))
                            .mapToInt(e -> e.getItem().getCount())
                            .sum(),
                    1,
                    "the inner block's drop");
            clearItems(helper, at);

            helper.getLevel().setBlock(at, Blocks.STONE.defaultBlockState(), 3);
            player.setHealth(0);
            require(helper, !bridge.breakBlock(at.getX(), at.getY(), at.getZ()), "a dead player");
            require(helper, helper.getLevel().getBlockState(at).is(Blocks.STONE), "broken dead");
        } finally {
            clearItems(helper, at);
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theHeldItemIsDroppedOnce(GameTestHelper helper) {
        ErisGameBridge game = bridge(helper);
        Joined joined = join(helper);
        ServerPlayer player = joined.player();
        PlayerBridge bridge = joined.bridge();
        BlockPos at = player.blockPosition();
        int slot = player.getInventory().selected;
        try {
            clearItems(helper, at);
            require(helper, !bridge.dropHeld(true), "an empty hand");
            equal(helper, count(helper, at), 0, "drops of an empty hand");

            player.getInventory().setItem(slot, new ItemStack(Items.DIRT, 5));
            joined.channel().outboundMessages().clear();
            require(helper, bridge.dropHeld(false), "one");
            equal(helper, count(helper, at), 1, "one fell");
            equal(helper, player.getInventory().getItem(slot).getCount(), 4, "kept");
            require(helper, joined.heldSlotPackets() > 0, "the client was not told");
            require(helper, bridge.dropHeld(true), "all");
            equal(helper, count(helper, at), 5, "all fell");
            require(helper, player.getInventory().getItem(slot).isEmpty(), "hand");
            clearItems(helper, at);

            player.getInventory().setItem(slot, new ItemStack(Items.DIRT, 5));
            try (Subscription s = game.inventoryHooks().drop().subscribe(e -> e.cancelled(true))) {
                require(helper, !bridge.dropHeld(true), "a plugin's refusal");
            }
            equal(helper, count(helper, at), 0, "fell although refused");
            equal(helper, player.getInventory().countItem(Items.DIRT), 5, "returned");

            // A mod's refusal of the toss keeps the game's meaning: the stack left the inventory.
            Consumer<ItemTossEvent> mod =
                    e -> {
                        if (e.getPlayer() == player) {
                            e.setCanceled(true);
                        }
                    };
            NeoForge.EVENT_BUS.addListener(ItemTossEvent.class, mod);
            joined.channel().outboundMessages().clear();
            try {
                require(helper, !bridge.dropHeld(true), "a mod's refusal");
            } finally {
                NeoForge.EVENT_BUS.unregister(mod);
            }
            require(helper, joined.heldSlotPackets() > 0, "the client keeps a ghost");
            equal(helper, count(helper, at), 0, "fell although a mod refused");

            player.getInventory().setItem(slot, new ItemStack(Items.DIRT, 5));
            player.setHealth(0);
            require(helper, !bridge.dropHeld(true), "a dead player");
            equal(helper, player.getInventory().getItem(slot).getCount(), 5, "a dead hand");
        } finally {
            clearItems(helper, at);
            leave(helper, player);
        }
        helper.succeed();
    }

    /**
     * A vein miner: each break handler breaks the next block of a column. Returns the heights asked
     * about; the claimed one refuses.
     */
    private static List<Integer> mine(
            GameTestHelper helper, PlayerBridge bridge, BlockPos foot, int height, int claimed) {
        var level = helper.getLevel();
        for (int i = 1; i <= height; i++) {
            level.setBlock(foot.above(i - 1), Blocks.STONE.defaultBlockState(), 2);
        }
        List<Integer> asked = new ArrayList<>();
        try (Subscription s =
                bridge(helper)
                        .blocks()
                        .hooks()
                        .breakBlock()
                        .subscribe(e -> {
                            int at = e.y() - foot.getY() + 1;
                            asked.add(at);
                            if (at == claimed) {
                                e.cancelled(true);
                            } else if (at < height) {
                                bridge.breakBlock(e.x(), e.y() + 1, e.z());
                            }
                        })) {
            bridge.breakBlock(foot.getX(), foot.getY(), foot.getZ());
        }
        return asked;
    }

    @GameTest(template = "empty", batch = BATCH + "_chain")
    public static void aChainOfBreaksNeverBreaksABlockUnasked(GameTestHelper helper) {
        Joined joined = join(helper);
        ServerPlayer player = joined.player();
        BlockPos foot = helper.absolutePos(new BlockPos(3, 2, 3));
        var level = helper.getLevel();
        try {
            // Past the old cap of the shared stack.
            List<Integer> asked = mine(helper, joined.bridge(), foot, 12, 9);
            require(helper, asked.contains(9), "9 was not asked: " + asked);
            require(helper, level.getBlockState(foot.above(8)).is(Blocks.STONE), "9 broke");
            require(helper, level.getBlockState(foot.above(7)).isAir(), "8 stands");

            int deep = BridgeReentry.MAX_BREAK_DEPTH;
            asked = mine(helper, joined.bridge(), foot, deep + 6, deep + 2);
            equal(helper, asked.size(), deep, "asked");
            require(helper, level.getBlockState(foot.above(deep - 1)).isAir(), "the last asked");
            for (int i = deep; i < deep + 6; i++) {
                require(
                        helper,
                        level.getBlockState(foot.above(i)).is(Blocks.STONE),
                        "broken unasked: " + (i + 1));
            }
            equal(helper, BridgeReentry.depth(), 0, "unwound");
        } finally {
            for (int i = 0; i < BridgeReentry.MAX_BREAK_DEPTH + 6; i++) {
                level.setBlock(foot.above(i), Blocks.AIR.defaultBlockState(), 2);
            }
            clearItems(helper, foot);
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPluginsBreakDuringAWrenchClickIsItsOwn(GameTestHelper helper) {
        Joined joined = join(helper);
        ServerPlayer player = joined.player();
        PlayerBridge bridge = joined.bridge();
        var level = helper.getLevel();
        BlockPos taken = helper.absolutePos(new BlockPos(3, 2, 2));
        BlockPos other = helper.absolutePos(new BlockPos(1, 2, 2));
        level.setBlock(taken, Blocks.IRON_BLOCK.defaultBlockState(), 3);
        level.setBlock(other, Blocks.DIRT.defaultBlockState(), 3);
        try (Subscription s =
                bridge(helper)
                        .blocks()
                        .hooks()
                        .breakBlock()
                        .subscribe(e -> {
                            if (e.x() == taken.getX()) {
                                bridge.breakBlock(other.getX(), other.getY(), other.getZ());
                            } else {
                                e.dropItems(false);
                            }
                        })) {
            ModBreakSupport.wrenching(player);
            require(helper, !ModBreakSupport.refused(level, taken, player), "refused");
            require(helper, level.getBlockState(other).isAir(), "the nested break");
            equal(helper, count(helper, other), 0, "its drops");
            require(helper, ModBreakSupport.isWrenching(player), "the wrench was forgotten");
            require(helper, !ModBreakSupport.isSilencing(), "the wrench's hand-out would vanish");
        } finally {
            ModBreakSupport.wrenching(null);
            clearItems(helper, other);
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void airIsAskedAboutAndNotBroken(GameTestHelper helper) {
        Joined joined = join(helper);
        BlockPos at = helper.absolutePos(new BlockPos(3, 3, 2));
        try {
            AtomicInteger asked = new AtomicInteger();
            try (Subscription s =
                    bridge(helper)
                            .blocks()
                            .hooks()
                            .breakBlock()
                            .subscribe(e -> asked.incrementAndGet())) {
                require(
                        helper,
                        !joined.bridge().breakBlock(at.getX(), at.getY(), at.getZ()),
                        "air was broken");
            }
            equal(helper, asked.get(), 1, "asked");
        } finally {
            leave(helper, joined.player());
        }
        helper.succeed();
    }

    /** The dismount of a quit comes after the player's file was written. */
    @GameTest(template = "empty", batch = BATCH + "_quit")
    public static void nothingIsSavedOrDroppedAfterTheQuitSave(GameTestHelper helper) {
        Joined joined = join(helper);
        ServerPlayer player = joined.player();
        PlayerBridge bridge = joined.bridge();
        var server = helper.getLevel().getServer();
        var boat = helper.spawn(net.minecraft.world.entity.EntityType.CHEST_BOAT, STAND);
        BlockPos at = player.blockPosition();
        clearItems(helper, at);
        player.getInventory().setItem(player.getInventory().selected, new ItemStack(Items.DIRT, 5));
        require(helper, player.startRiding(boat, true), "setup");
        List<Boolean> dropped = new ArrayList<>();
        try (Subscription s =
                bridge(helper)
                        .entityHooks()
                        .vehicles()
                        .dismount()
                        .subscribe(e -> {
                            bridge.saveData();
                            dropped.add(bridge.dropHeld(true));
                        })) {
            server.getPlayerList().remove(player);
        } finally {
            if (server.getPlayerList().getPlayer(player.getUUID()) != null) {
                leave(helper, player);
            }
        }
        require(helper, !dropped.isEmpty(), "the dismount was not asked");
        equal(helper, dropped.get(0), false, "dropped after the save");
        equal(helper, count(helper, at), 0, "items in the world");
        var file =
                server.getWorldPath(net.minecraft.world.level.storage.LevelResource.PLAYER_DATA_DIR)
                        .resolve(player.getStringUUID() + ".dat");
        try {
            var saved =
                    net.minecraft.nbt.NbtIo.readCompressed(
                            file, net.minecraft.nbt.NbtAccounter.unlimitedHeap());
            require(helper, saved.contains("RootVehicle"), "the mount left the player's file");
        } catch (java.io.IOException e) {
            helper.fail("no player file: " + e);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH + "_quitevent")
    public static void theQuitEventStillSavesAndDrops(GameTestHelper helper) {
        Joined joined = join(helper);
        ServerPlayer player = joined.player();
        PlayerBridge bridge = joined.bridge();
        var server = helper.getLevel().getServer();
        BlockPos at = player.blockPosition();
        clearItems(helper, at);
        int slot = player.getInventory().selected;
        player.getInventory().setItem(slot, new ItemStack(Items.DIRT, 5));
        var file =
                server.getWorldPath(net.minecraft.world.level.storage.LevelResource.PLAYER_DATA_DIR)
                        .resolve(player.getStringUUID() + ".dat");
        List<Boolean> done = new ArrayList<>();
        try (Subscription s =
                bridge(helper)
                        .hooks()
                        .quit()
                        .subscribe(e -> {
                            try {
                                java.nio.file.Files.deleteIfExists(file);
                            } catch (java.io.IOException failure) {
                                helper.fail("could not delete: " + failure);
                            }
                            bridge.saveData();
                            done.add(java.nio.file.Files.exists(file));
                            done.add(bridge.dropHeld(false));
                        })) {
            server.getPlayerList().remove(player);
        } finally {
            if (server.getPlayerList().getPlayer(player.getUUID()) != null) {
                leave(helper, player);
            }
        }
        equal(helper, done, List.of(true, true), "saved and dropped in the quit event");
        equal(helper, count(helper, at), 1, "dropped");
        equal(helper, player.getInventory().getItem(slot).getCount(), 4, "kept");
        clearItems(helper, at);

        // The same object put back, as a mod may: its writes count again.
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        player.revive();
        server.getPlayerList()
                .placeNewPlayer(
                        connection,
                        player,
                        CommonListenerCookie.createInitial(player.getGameProfile(), false));
        try {
            player.getInventory()
                    .setItem(player.getInventory().selected, new ItemStack(Items.DIRT));
            require(helper, bridge(helper).wrap(player).dropHeld(true), "still refused");
        } finally {
            clearItems(helper, player.blockPosition());
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH + "_dead")
    public static void aDeadPlayerIsNotPutToSleepInAModsBed(GameTestHelper helper) {
        Joined joined = join(helper);
        ServerPlayer player = joined.player();
        BlockPos at = helper.absolutePos(new BlockPos(3, 2, 2));
        helper.getLevel()
                .setBlock(at, dev.brms.eris.mc1211.platform.TestModBeds.COT.defaultBlockState(), 2);
        // As a mod whose bed has no facing: the game's own test for a dead sleeper is not reached.
        Consumer<CanPlayerSleepEvent> mod =
                e -> {
                    if (e.getEntity() == player) {
                        e.setProblem(null);
                    }
                };
        NeoForge.EVENT_BUS.addListener(CanPlayerSleepEvent.class, mod);
        try {
            player.setHealth(0);
            require(
                    helper,
                    !joined.bridge().sleepAt(at.getX(), at.getY(), at.getZ(), false),
                    "a dead player sleeps");
            require(helper, !player.isSleeping(), "asleep");
        } finally {
            NeoForge.EVENT_BUS.unregister(mod);
            leave(helper, player);
        }
        helper.succeed();
    }

    private static BlockPos bed(GameTestHelper helper) {
        BlockPos head = helper.absolutePos(new BlockPos(3, 2, 2));
        BlockState state =
                Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.EAST);
        helper.getLevel().setBlock(head.west(), state.setValue(BedBlock.PART, BedPart.FOOT), 2);
        helper.getLevel().setBlock(head, state.setValue(BedBlock.PART, BedPart.HEAD), 2);
        return head;
    }

    @GameTest(template = "empty", batch = BATCH + "_sleep")
    public static void aPluginLaysAPlayerIntoBed(GameTestHelper helper) {
        var level = helper.getLevel();
        long time = level.getDayTime();
        Joined joined = join(helper);
        ServerPlayer player = joined.player();
        PlayerBridge bridge = joined.bridge();
        BlockPos head = bed(helper);
        try {
            level.setDayTime(6000);
            level.updateSkyBrightness();
            BlockPos no = head.above();
            require(helper, !bridge.sleepAt(no.getX(), no.getY(), no.getZ(), true), "not a bed");
            require(
                    helper,
                    !bridge.sleepAt(head.getX(), head.getY(), head.getZ(), false),
                    "by day");

            Consumer<CanPlayerSleepEvent> mod =
                    e -> {
                        if (e.getEntity() == player) {
                            e.setProblem(Player.BedSleepingProblem.NOT_SAFE);
                        }
                    };
            NeoForge.EVENT_BUS.addListener(CanPlayerSleepEvent.class, mod);
            try {
                require(
                        helper,
                        !bridge.sleepAt(head.getX(), head.getY(), head.getZ(), true),
                        "force overrode a mod");
            } finally {
                NeoForge.EVENT_BUS.unregister(mod);
            }

            require(helper, bridge.sleepAt(head.getX(), head.getY(), head.getZ(), true), "forced");
            require(helper, player.isSleeping(), "not asleep");
            equal(helper, bridge.bed().orElseThrow().x(), head.getX(), "bed");
            equal(helper, bridge.sleepTicks(), player.getSleepTimer(), "ticks");
            require(
                    helper,
                    !bridge.sleepAt(head.getX(), head.getY(), head.getZ(), true),
                    "asleep already");
            bridge.wakeUp(false);
            require(helper, !player.isSleeping() && bridge.bed().isEmpty(), "awake");
            bridge.wakeUp(false);

            // The listener of a forced sleep is gone afterwards.
            require(
                    helper,
                    !bridge.sleepAt(head.getX(), head.getY(), head.getZ(), false),
                    "force stuck");
        } finally {
            level.setDayTime(time);
            level.updateSkyBrightness();
            leave(helper, player);
        }
        helper.succeed();
    }
}
