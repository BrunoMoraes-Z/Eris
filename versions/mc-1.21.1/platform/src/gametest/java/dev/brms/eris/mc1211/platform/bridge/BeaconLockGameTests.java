// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.BeaconEffect;
import dev.brms.eris.bridge.BeaconToggle;
import dev.brms.eris.bridge.BlockHooks;
import dev.brms.eris.bridge.EffectInfo;
import dev.brms.eris.bridge.LockCheck;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.Tri;
import dev.brms.eris.mc1211.platform.BeaconMixinSupport;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The hooks of the beacon and of the container lock (ADR-071 track E6). */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class BeaconLockGameTests {

    private static final BlockPos BEACON = new BlockPos(1, 3, 1);
    private static final BlockPos CHEST = new BlockPos(1, 2, 1);
    private static final TicketType<ChunkPos> HOLD =
            TicketType.create(
                    "eris_test_beacon", java.util.Comparator.comparingLong(ChunkPos::toLong));

    private BeaconLockGameTests() {}

    @GameTest(template = "empty", batch = "eris_beacon_switches")
    public static void beaconAndLockWithoutListenersInstallNothing(GameTestHelper helper) {
        require(helper, BeaconMixinSupport.toggle() == null, "toggle");
        require(helper, BeaconMixinSupport.effect() == null, "effect");
        require(helper, BeaconMixinSupport.lock() == null, "lock");
        BlockHooks hooks = hooks(helper);
        try (Subscription toggle = hooks.beacon().subscribe(t -> {});
                Subscription effect = hooks.beaconEffect().subscribe(e -> {});
                Subscription lock = hooks.lockCheck().subscribe(l -> {})) {
            require(helper, BeaconMixinSupport.toggle() != null, "no toggle");
            require(helper, BeaconMixinSupport.effect() != null, "no effect");
            require(helper, BeaconMixinSupport.lock() != null, "no lock");
        }
        require(helper, BeaconMixinSupport.toggle() == null, "toggle stayed");
        require(helper, BeaconMixinSupport.effect() == null, "effect stayed");
        require(helper, BeaconMixinSupport.lock() == null, "lock stayed");
        helper.succeed();
    }

    // ---- Toggle ----

    @GameTest(template = "empty", batch = "eris_beacon_toggle", timeoutTicks = 500)
    public static void aBeaconIsToldOnAndOffAndEveryRemovalIsOff(GameTestHelper helper) {
        BlockPos at = helper.absolutePos(BEACON);
        List<BeaconToggle.Kind> seen = new ArrayList<>();
        Subscription listening =
                hooks(helper)
                        .beacon()
                        .subscribe(toggle -> {
                            if (same(toggle.block(), at)) {
                                seen.add(toggle.kind());
                            }
                        });
        pyramid(helper.getLevel(), at, 1);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(seen.size() == 1, "on " + seen))
                .thenIdle(100)
                .thenExecute(() -> {
                    require(helper, seen.equals(List.of(BeaconToggle.Kind.ON)), "once " + seen);
                    helper.getLevel()
                            .setBlockAndUpdate(at.below(), Blocks.STONE.defaultBlockState());
                })
                .thenWaitUntil(() -> helper.assertTrue(seen.size() == 2, "off " + seen))
                .thenExecute(() -> {
                    require(helper, seen.get(1) == BeaconToggle.Kind.OFF, "off " + seen);
                    // An inactive beacon: its removal is a deactivation too, as on Paper.
                    helper.getLevel().removeBlock(at, false);
                    require(helper, seen.size() == 3, "removal " + seen);
                    require(helper, seen.get(2) == BeaconToggle.Kind.OFF, "removal " + seen);
                    listening.close();
                    clear(helper.getLevel(), at, 1);
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "eris_beacon_handler", timeoutTicks = 300)
    public static void aHandlerThatBreaksTheBeaconOnActivationIsToldOff(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = helper.absolutePos(BEACON);
        List<BeaconToggle.Kind> seen = new ArrayList<>();
        Subscription listening =
                hooks(helper)
                        .beacon()
                        .subscribe(toggle -> {
                            if (!same(toggle.block(), at)) {
                                return;
                            }
                            seen.add(toggle.kind());
                            if (toggle.kind() == BeaconToggle.Kind.ON) {
                                level.removeBlock(at, false);
                            }
                        });
        pyramid(level, at, 1);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(!seen.isEmpty(), "on"))
                .thenIdle(90)
                .thenExecute(() -> {
                    require(
                            helper,
                            seen.equals(List.of(BeaconToggle.Kind.ON, BeaconToggle.Kind.OFF)),
                            "seen " + seen);
                    listening.close();
                    clear(level, at, 1);
                })
                .thenSucceed();
    }

    /**
     * Two beacons and a chest in a chunk that unloads: the handler reads all three, the chunk is
     * not loaded again, and each beacon is told off once.
     */
    @GameTest(template = "empty", batch = "eris_beacon_unload", timeoutTicks = 600)
    public static void anUnloadTellsEveryBeaconOffWithoutLoadingItsChunk(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ThreadLocalRandom random = ThreadLocalRandom.current();
        ChunkPos pos = new ChunkPos(random.nextInt(2_000, 500_000), random.nextInt(2_000, 500_000));
        BlockPos first = new BlockPos(pos.getMinBlockX() + 3, 80, pos.getMinBlockZ() + 3);
        BlockPos second = first.east(4);
        BlockPos chest = first.south(4);
        level.getChunkSource().addRegionTicket(HOLD, pos, 0, pos);
        level.getChunk(pos.x, pos.z);
        level.setBlockAndUpdate(first, Blocks.BEACON.defaultBlockState());
        level.setBlockAndUpdate(second, Blocks.BEACON.defaultBlockState());
        level.setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState());
        ((ChestBlockEntity) level.getBlockEntity(chest))
                .setItem(0, new ItemStack(Items.DIAMOND, 5));
        McWorld world = bridge(helper).mcWorlds().forLevel(level);
        List<String> seen = new ArrayList<>();
        int[] loads = {0};
        Consumer<ChunkEvent.Load> loaded =
                event -> {
                    if (event.getLevel() == level && event.getChunk().getPos().equals(pos)) {
                        loads[0]++;
                    }
                };
        Subscription listening =
                hooks(helper)
                        .beacon()
                        .subscribe(toggle -> {
                            if (toggle.block().pos().x() >> 4 != pos.x
                                    || toggle.block().pos().z() >> 4 != pos.z) {
                                return;
                            }
                            BlockPos self =
                                    new BlockPos(
                                            toggle.block().pos().x(),
                                            toggle.block().pos().y(),
                                            toggle.block().pos().z());
                            BlockPos other = self.equals(first) ? second : first;
                            // Loading an unloaded chunk clears the chunk source's cache, and four
                            // reads of others push an entry out of it.
                            for (int i = 2; i <= 6; i++) {
                                level.getChunk(pos.x + 10 * i, pos.z);
                            }
                            String read =
                                    toggle.kind()
                                            + " "
                                            + level.getBlockState(self).is(Blocks.BEACON)
                                            + " "
                                            + (level.getBlockEntity(self)
                                                    instanceof BeaconBlockEntity)
                                            + " "
                                            + (level.getBlockEntity(other)
                                                    instanceof BeaconBlockEntity)
                                            + " "
                                            + world.blockState(
                                                            chest.getX(),
                                                            chest.getY(),
                                                            chest.getZ())
                                                    .startsWith("minecraft:chest")
                                            + " "
                                            + ((ChestBlockEntity) level.getBlockEntity(chest))
                                                    .countItem(Items.DIAMOND);
                            seen.add(read);
                        });
        NeoForge.EVENT_BUS.addListener(loaded);
        level.getChunkSource().removeRegionTicket(HOLD, pos, 0, pos);
        level.getChunkSource().save(true);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(seen.size() >= 2, "told " + seen))
                .thenIdle(40)
                .thenExecute(() -> {
                    NeoForge.EVENT_BUS.unregister(loaded);
                    listening.close();
                    require(
                            helper,
                            seen.equals(
                                    List.of(
                                            "OFF true true true true 5",
                                            "OFF true true true true 5")),
                            "seen " + seen);
                    require(helper, loads[0] == 0, "the chunk was loaded again: " + loads[0]);
                    require(
                            helper,
                            level.getChunkSource().getChunkNow(pos.x, pos.z) == null,
                            "the chunk stayed");
                })
                .thenSucceed();
    }

    // ---- Effects ----

    @GameTest(template = "empty", batch = "eris_beacon_effect", timeoutTicks = 600)
    public static void aPluginCancelsAndEditsTheEffectsOfEachPower(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = helper.absolutePos(new BlockPos(1, 40, 1));
        ServerPlayer player = join(helper, Vec3.atCenterOf(at.above(2)));
        List<String> seen = new ArrayList<>();
        int[] phase = {0};
        Consumer<BeaconEffect> handler =
                offered -> {
                    if (!offered.player().uuid().equals(player.getUUID())) {
                        return;
                    }
                    EffectInfo effect = offered.effect();
                    seen.add(effect.key() + " " + effect.amplifier() + " " + offered.primary());
                    if (phase[0] == 0 && offered.primary()) {
                        offered.cancelled(true);
                    } else if (phase[0] == 0) {
                        offered.effect(
                                new EffectInfo(
                                        effect.key(),
                                        effect.durationTicks(),
                                        3,
                                        effect.ambient(),
                                        effect.particles(),
                                        effect.icon()));
                    }
                };
        Subscription listening = hooks(helper).beaconEffect().subscribe(handler);
        pyramid(level, at, 4);
        CompoundTag powers = new CompoundTag();
        powers.putString("primary_effect", "minecraft:speed");
        powers.putString("secondary_effect", "minecraft:regeneration");
        level.getBlockEntity(at).loadWithComponents(powers, level.registryAccess());
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(seen.size() >= 2, "asked " + seen))
                .thenExecute(() -> {
                    require(
                            helper,
                            seen.equals(
                                    List.of(
                                            "minecraft:speed 0 true",
                                            "minecraft:regeneration 0 false")),
                            "seen " + seen);
                    require(helper, !player.hasEffect(MobEffects.MOVEMENT_SPEED), "speed given");
                    require(
                            helper,
                            player.getEffect(MobEffects.REGENERATION).getAmplifier() == 3,
                            "regeneration not edited");
                    listening.close();
                    clear(level, at, 4);
                    helper.getLevel().getServer().getPlayerList().remove(player);
                })
                .thenSucceed();
    }

    // ---- Lock ----

    @GameTest(template = "empty", batch = "eris_lock")
    public static void aPluginDecidesWhoOpensALockedContainer(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChestBlockEntity chest = locked(helper, CHEST, Blocks.CHEST.defaultBlockState());
        ServerPlayer player = join(helper, Vec3.atCenterOf(helper.absolutePos(CHEST.above())));
        require(helper, !chest.canOpen(player), "the lock does not hold by itself");
        List<LockCheck> asked = new ArrayList<>();
        AtomicReference<Consumer<LockCheck>> answer = new AtomicReference<>();
        try (Subscription listening =
                hooks(helper)
                        .lockCheck()
                        .subscribe(check -> {
                            asked.add(check);
                            if (answer.get() != null) {
                                answer.get().accept(check);
                            }
                        })) {
            require(helper, !chest.canOpen(player), "an untouched event keeps it shut");
            require(
                    helper,
                    asked.size() == 1
                            && asked.get(0).messageJson().orElseThrow().contains("isLocked")
                            && asked.get(0).sound().isPresent(),
                    "payload");
            answer.set(check -> check.result(Tri.TRUE));
            require(helper, chest.canOpen(player), "allow");
            answer.set(check -> {
                check.messageJson(Optional.empty());
                check.sound(Optional.empty());
            });
            require(helper, !chest.canOpen(player), "no message, no sound");
            answer.set(check ->
                    check.keyItem(
                            Optional.of(bridge(helper).itemCodec().snapshot(named("secret")))));
            require(helper, chest.canOpen(player), "custom key");
            require(helper, player.getMainHandItem().isEmpty(), "custom key given away");
            answer.set(check ->
                    check.keyItem(
                            Optional.of(bridge(helper).itemCodec().snapshot(named("wrong")))));
            require(helper, !chest.canOpen(player), "wrong custom key");
            player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, named("secret"));
            require(helper, !chest.canOpen(player), "a custom key replaces the hand");
            answer.set(null);
            require(helper, chest.canOpen(player), "the key in the hand");
            require(helper, player.getMainHandItem().getCount() == 1, "the key was used up");
            player.getInventory().clearContent();
            player.setGameMode(GameType.SPECTATOR);
            require(helper, chest.canOpen(player), "a spectator passes");
            answer.set(check -> check.result(Tri.FALSE));
            require(helper, !chest.canOpen(player), "deny stops a spectator");
        }
        player.setGameMode(GameType.SURVIVAL);
        require(helper, !chest.canOpen(player), "closed again without a listener");
        level.getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    /** What a mod refuses on top of the lock stays refused when a plugin allows. */
    @GameTest(template = "empty", batch = "eris_lock")
    public static void anAllowedLockKeepsAModsOwnRefusal(GameTestHelper helper) {
        ServerPlayer player = join(helper, Vec3.atCenterOf(helper.absolutePos(CHEST.above())));
        ChestBlockEntity chest =
                new ChestBlockEntity(helper.absolutePos(CHEST), Blocks.CHEST.defaultBlockState()) {
                    @Override
                    public boolean canOpen(Player who) {
                        return super.canOpen(who) && false;
                    }
                };
        helper.getLevel().setBlockAndUpdate(chest.getBlockPos(), Blocks.CHEST.defaultBlockState());
        helper.getLevel().setBlockEntity(chest);
        int[] asked = {0};
        try (Subscription listening =
                hooks(helper)
                        .lockCheck()
                        .subscribe(check -> {
                            asked[0]++;
                            check.result(Tri.TRUE);
                        })) {
            require(helper, !chest.canOpen(player), "the mod's refusal was lost");
            require(helper, asked[0] == 1, "asked " + asked[0]);
        }
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eris_lock")
    public static void theBeaconAndBothHalvesOfADoubleChestAreAsked(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockState left =
                Blocks.CHEST
                        .defaultBlockState()
                        .setValue(ChestBlock.FACING, Direction.NORTH)
                        .setValue(ChestBlock.TYPE, ChestType.LEFT);
        locked(helper, CHEST, left);
        locked(helper, CHEST.east(), left.setValue(ChestBlock.TYPE, ChestType.RIGHT));
        ServerPlayer player = join(helper, Vec3.atCenterOf(helper.absolutePos(CHEST.above())));
        BlockEntity beacon = place(helper, BEACON.above(), Blocks.BEACON.defaultBlockState());
        CompoundTag tag = new CompoundTag();
        tag.putString("Lock", "secret");
        beacon.loadWithComponents(tag, level.registryAccess());
        List<Integer> asked = new ArrayList<>();
        try (Subscription listening =
                hooks(helper)
                        .lockCheck()
                        .subscribe(check -> {
                            asked.add(check.block().pos().x());
                            check.result(Tri.TRUE);
                        })) {
            BlockPos at = helper.absolutePos(CHEST);
            require(
                    helper,
                    level.getBlockState(at)
                                    .getMenuProvider(level, at)
                                    .createMenu(1, player.getInventory(), player)
                            != null,
                    "double chest");
            require(helper, asked.size() == 2 && !asked.get(0).equals(asked.get(1)), "" + asked);
            require(
                    helper,
                    ((BeaconBlockEntity) beacon).createMenu(2, player.getInventory(), player)
                            != null,
                    "beacon");
            require(helper, asked.size() == 3, "" + asked);
        }
        require(
                helper,
                ((BeaconBlockEntity) beacon).createMenu(3, player.getInventory(), player) == null,
                "the beacon's lock");
        level.getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    // ---- State data ----

    /** ADR-063 Amendment B: what a write gives, takes away and leaves alone on a live beacon. */
    @GameTest(template = "empty", batch = "eris_beacon_data")
    public static void aBeaconsDataIsWrittenAndTakenAway(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockEntity beacon = place(helper, BEACON, Blocks.BEACON.defaultBlockState());
        BlockPos at = beacon.getBlockPos();
        CompoundTag given = new CompoundTag();
        given.putString("primary_effect", "minecraft:speed");
        given.putString("CustomName", "\"Lamp\"");
        given.putString("Lock", "secret");
        given.putInt("Levels", 4);
        require(helper, write(helper, at, given), "not written");
        CompoundTag saved = beacon.saveWithoutMetadata(level.registryAccess());
        require(
                helper,
                saved.getString("primary_effect").equals("minecraft:speed")
                        && saved.getString("Lock").equals("secret")
                        && saved.getString("CustomName").contains("Lamp")
                        && saved.getInt("Levels") == 0,
                "given " + saved);
        CompoundTag taken = new CompoundTag();
        taken.putString("primary_effect", "");
        taken.putString("CustomName", "");
        taken.putString("Lock", "");
        require(helper, write(helper, at, taken), "not taken");
        saved = beacon.saveWithoutMetadata(level.registryAccess());
        require(
                helper,
                !saved.contains("primary_effect")
                        && !saved.contains("Lock")
                        && !saved.contains("CustomName"),
                "taken " + saved);
        helper.succeed();
    }

    private static boolean write(GameTestHelper helper, BlockPos at, CompoundTag values) {
        var bytes = new java.io.ByteArrayOutputStream();
        try {
            net.minecraft.nbt.NbtIo.write(
                    values, (java.io.DataOutput) new java.io.DataOutputStream(bytes));
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        return bridge(helper)
                .mcWorlds()
                .forLevel(helper.getLevel())
                .setBlockEntityData(
                        at.getX(), at.getY(), at.getZ(), "minecraft:beacon", bytes.toByteArray());
    }

    // ---- Allocation ----

    /** A listener adds nothing to a beacon tick that changes nothing and gives no effect. */
    @GameTest(template = "empty", batch = "eris_beacon_allocation")
    public static void anIdleBeaconTickAllocatesNothingMoreWithListeners(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BeaconBlockEntity beacon =
                (BeaconBlockEntity) place(helper, BEACON, Blocks.BEACON.defaultBlockState());
        Runnable tick =
                () ->
                        BeaconBlockEntity.tick(
                                level, beacon.getBlockPos(), beacon.getBlockState(), beacon);
        BlockHooks hooks = hooks(helper);
        long idle = allocated(tick);
        long listened;
        try (Subscription toggle = hooks.beacon().subscribe(t -> {});
                Subscription effect = hooks.beaconEffect().subscribe(e -> {})) {
            listened = allocated(tick);
        }
        require(helper, listened <= idle + 16L * CALLS, "idle " + idle + " listened " + listened);
        helper.succeed();
    }

    /** The lock check without a listener costs what an unlisted check costs; listening, bounded. */
    @GameTest(template = "empty", batch = "eris_lock_allocation")
    public static void aLockCheckAllocatesOnlyForAListener(GameTestHelper helper) {
        ChestBlockEntity chest =
                (ChestBlockEntity) place(helper, CHEST, Blocks.CHEST.defaultBlockState());
        ServerPlayer player = join(helper, Vec3.atCenterOf(helper.absolutePos(CHEST.above())));
        Runnable check = () -> chest.canOpen(player);
        long idle = allocated(check);
        long listened;
        try (Subscription listening = hooks(helper).lockCheck().subscribe(c -> {})) {
            listened = allocated(check);
        }
        long after = allocated(check);
        helper.getLevel().getServer().getPlayerList().remove(player);
        System.getLogger("eris-test")
                .log(
                        System.Logger.Level.INFO,
                        "lock check bytes per {0} calls: idle {1}, one empty listener {2}",
                        CALLS,
                        idle,
                        listened);
        // Per call: the JIT moves the game's own allocation, so the runs are not compared.
        require(helper, idle <= PLAIN && after <= PLAIN, "idle " + idle + " after " + after);
        require(helper, listened / CALLS < 8_000, "listened " + listened / CALLS);
        helper.succeed();
    }

    private static final int CALLS = 10_000;

    /** What {@link #CALLS} lock checks of the game alone stay under: 200 bytes each. */
    private static final long PLAIN = 200L * CALLS;

    /** The smallest allocation of several runs of {@link #CALLS} calls, after a warm up. */
    private static long allocated(Runnable action) {
        var bean = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long best = Long.MAX_VALUE;
        for (int run = 0; run < 8; run++) {
            long before = bean.getCurrentThreadAllocatedBytes();
            for (int i = 0; i < CALLS; i++) {
                action.run();
            }
            best = Math.min(best, bean.getCurrentThreadAllocatedBytes() - before);
        }
        return best;
    }

    // ---- Helpers ----

    private static ItemStack named(String name) {
        ItemStack stack = new ItemStack(Items.TRIPWIRE_HOOK);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        return stack;
    }

    private static BlockEntity place(GameTestHelper helper, BlockPos relative, BlockState state) {
        BlockPos at = helper.absolutePos(relative);
        helper.getLevel().setBlock(at, state, Block.UPDATE_CLIENTS);
        return helper.getLevel().getBlockEntity(at);
    }

    private static ChestBlockEntity locked(
            GameTestHelper helper, BlockPos relative, BlockState state) {
        ChestBlockEntity chest = (ChestBlockEntity) place(helper, relative, state);
        CompoundTag tag = new CompoundTag();
        tag.putString("Lock", "secret");
        chest.loadWithComponents(tag, helper.getLevel().registryAccess());
        return chest;
    }

    private static void pyramid(ServerLevel level, BlockPos beacon, int layers) {
        for (int layer = 1; layer <= layers; layer++) {
            for (int x = -layer; x <= layer; x++) {
                for (int z = -layer; z <= layer; z++) {
                    level.setBlock(
                            beacon.offset(x, -layer, z),
                            Blocks.IRON_BLOCK.defaultBlockState(),
                            Block.UPDATE_CLIENTS);
                }
            }
        }
        level.setBlockAndUpdate(beacon, Blocks.BEACON.defaultBlockState());
    }

    private static void clear(ServerLevel level, BlockPos beacon, int layers) {
        level.removeBlock(beacon, false);
        for (int layer = 1; layer <= layers; layer++) {
            for (int x = -layer; x <= layer; x++) {
                for (int z = -layer; z <= layer; z++) {
                    level.setBlock(
                            beacon.offset(x, -layer, z),
                            Blocks.AIR.defaultBlockState(),
                            Block.UPDATE_CLIENTS);
                }
            }
        }
    }

    private static boolean same(dev.brms.eris.bridge.BlockRef block, BlockPos pos) {
        return block.pos().x() == pos.getX()
                && block.pos().y() == pos.getY()
                && block.pos().z() == pos.getZ();
    }

    private static ServerPlayer join(GameTestHelper helper, Vec3 at) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-b-" + id.toString().substring(0, 8)), false);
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
        player.getInventory().clearContent();
        player.moveTo(at);
        return player;
    }

    private static BlockHooks hooks(GameTestHelper helper) {
        return bridge(helper).blocks().hooks();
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
