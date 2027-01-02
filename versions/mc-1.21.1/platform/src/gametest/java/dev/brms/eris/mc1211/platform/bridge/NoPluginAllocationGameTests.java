// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.mc1211.platform.CommandMixinSupport;
import dev.brms.eris.mc1211.platform.EntityWorldMixinSupport;
import dev.brms.eris.mc1211.platform.FireMixinSupport;
import dev.brms.eris.mc1211.platform.FluidMixinSupport;
import dev.brms.eris.mc1211.platform.PlacementFrames;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.lang.management.ManagementFactory;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * With no plugin, an Eris Mixin handler must not allocate on a hot path. A cancellable
 * {@code @Inject} makes Mixin build a {@code CallbackInfo} before the handler runs; the handlers
 * are therefore a tiny shell that C2 inlines, so the object never escapes and is scalar-replaced.
 *
 * <p>The game's own code allocates too, so each call is measured one at a time ({@code
 * ERIS-ALLOC-CALL}: the allocation of every single call, 100 000 calls, the most frequent value)
 * and compared with the same game with the Mixin left out of the run ({@code
 * -Peris.gametest.skipMixins=<simple Mixin name>}, test-only). The result of the stability track
 * (ADR-030, which has the full numbers), six alternating pairs on 21.1.268:
 *
 * <ul>
 *   <li>{@code AbstractContainerMenu#clicked}: 56 B/call with and without the Mixin in every run:
 *       the injection adds 0 B. The test fails above {@link #CLICK_BUDGET_BYTES}.
 *   <li>{@code ChunkMap$TrackedEntity#updatePlayer}: 416 B/call with and without (one "with" run
 *       read 392; never above vanilla).
 *   <li>{@code handleMovePlayer}: 3.9 to 4.4 KB per call, bimodal with or without the Mixin, so 24
 *       B is not resolvable by counting bytes. The evidence that the {@code CallbackInfo} does not
 *       survive is the C2 inlining log ({@code PrintInlining}: the constructor and the shell are
 *       inlined, {@code eris$moveSlow} is pruned) and JFR allocation samples (none with a {@code
 *       CallbackInfo} after the warm-up in about 3 300 samples). The number is printed and not
 *       asserted.
 * </ul>
 *
 * <p>The run uses {@code -Xbatch}: compilation happens in the foreground, so the background
 * compiler's timing is not part of the measurement. It hides one real cost: until C2 compiles the
 * call site, Eris's own {@code Object[]} (final-veto wraps) or {@code CallbackInfo} ({@code
 * clicked}) adds 24 B per call, with no plugin (ADR-031 B.5).
 *
 * <p>They run alone in a fresh JVM and world ({@code ./gradlew
 * :versions:mc-1.21.1:platform:runAllocationGameTestServer}), not with the other GameTests: those
 * switch hooks on (a hidden player installs the tracker handler for the rest of the JVM, the move
 * tests turn the move gate on), and C2 keeps code compiled with that profile after the hooks are
 * off. Then the {@code CallbackInfo} escapes into the slow path and every call pays one more 24 B:
 * {@code updatePlayer} read 440 B/call instead of 416 in the shared JVM with the Mixin unchanged. A
 * server without plugins never installs a handler, so it never pays this.
 *
 * <p>Do not run these measurements on a world that other runs have used: the vanilla figure grows
 * with the player data the earlier runs left behind (6.2 KB to 9.6 KB over ten runs), which would
 * look like an Eris effect.
 */
@GameTestHolder(NoPluginAllocationGameTests.NAMESPACE)
@PrefixGameTestTemplate(false)
public final class NoPluginAllocationGameTests {

    /**
     * Its own namespace, so the default GameTest run (namespace {@code eris}) does not load these:
     * they run through {@code runAllocationGameTestServer} (see the class comment).
     */
    static final String NAMESPACE = "eris_alloc";

    /** The game's own 56 B/call plus less than one CallbackInfo (24 B). */
    static final long CLICK_BUDGET_BYTES = 72;

    /** Vanilla 416 B/call plus less than one CallbackInfo (24 B). */
    static final long UPDATE_PLAYER_BUDGET_BYTES = 432;

    /**
     * ADR-031 hot sites: the event the NeoForge hook method itself allocates, measured with and
     * without the wrap Mixins on 21.1.268 (damage 32, pickup 32, right-click item 48 B/call). The
     * wrap must add nothing, so the budget is exactly that: an escaping {@code Operation} would add
     * 16 B or more.
     */
    static final long DAMAGE_BUDGET_BYTES = 32;

    static final long PICKUP_BUDGET_BYTES = 32;
    static final long RIGHT_CLICK_ITEM_BUDGET_BYTES = 48;

    /**
     * ADR-018 Amendment C.2: a play-phase {@code send} of a ping, measured with the Mixin left out
     * (48 B/call, the game's own) and with it (48 B/call). A first version with the whole decision
     * in the handler read 64 B: the handler was too big to inline, so the {@code Operation}
     * escaped; the slow path is now a separate method behind a one-line shell.
     */
    static final long SEND_BUDGET_BYTES = 48;

    /**
     * A large-regression ceiling for a creative {@code setBlock} plus {@code destroyBlock}, not the
     * gate on Eris's hook (that one is exact). On 21.1.268 with the hook installed the call read
     * 1656 to 1816 B, and alternating runs with and without the hook ranged from 1680 to 1864 B.
     * One JVM, with the hook installed, read 2408 B for every call (and 56 B in {@code
     * fireItemPickupPre}); the likely cause is code that C2 had not finished compiling. 3072 is
     * above it.
     */
    static final long DESTROY_BLOCK_CEILING_BYTES = 3072;

    /** ADR-044: an item spawn, merge or despawn with an empty listener. */
    static final long ITEM_HOOK_BUDGET_BYTES = 400;

    /**
     * ADR-019: a marker's save allocated 1080 B/call both with {@code EntityPluginDataMixin} and
     * with it left out (21.1.268). Below one more small object.
     */
    static final long ENTITY_SAVE_BUDGET_BYTES = 1080;

    /** ADR-070: the game's own figure, measured with the two Mixins left out. */
    static final long FURNACE_TICK_BUDGET_BYTES = 288;

    /** ADR-071 B4: the game's own figures, measured with the two level Mixins left out. */
    static final long FLUID_TICK_BUDGET_BYTES = 1128;

    static final long FARM_TICK_BUDGET_BYTES = 1856;

    static final long STAND_TICK_BUDGET_BYTES = 0;

    /** ADR-071 B3: the game's own figure, measured with the Mixin left out. */
    static final long KNOCKBACK_BUDGET_BYTES = 104;

    /** ADR-071 A3: the game's own figures, measured with the entity life Mixins left out. */
    static final long ENTITY_SECTION_BUDGET_BYTES = 504;

    static final long ENTITY_ADD_BUDGET_BYTES = 1792;

    static final long CHUNK_MAP_TICK_BUDGET_BYTES = 40;

    /** ADR-071 B2: the game's own figures, measured with the effect Mixins left out. */
    static final long EFFECT_TICK_BUDGET_BYTES = 15;

    static final long EFFECT_REFRESH_BUDGET_BYTES = 80;

    static final long CLOUD_TICK_BUDGET_BYTES = 728;

    /** ADR-071 B6: the game's own figures, measured with the three Mixins left out. */
    static final long CAN_PLACE_BUDGET_BYTES = 240;

    static final long CRACK_BUDGET_BYTES = 32;
    static final long TNT_NEIGHBOUR_BUDGET_BYTES = 312;

    /** ADR-071 I2: the game's own figure, measured with ItemStackWearMixin left out. */
    static final long WEAR_BUDGET_BYTES = 536;

    private static final int WARM_UP = 300_000;
    private static final int MEASURED = 50_000;
    private static final int ROUNDS = 5;
    private static final int PER_CALL_SAMPLES = 100_000;

    private static volatile boolean booleanSink;

    /** A static field, so the control allocation escapes and C2 keeps it. */
    private static volatile Object sink;

    private NoPluginAllocationGameTests() {}

    private static long bytesPerCall(Runnable call) {
        com.sun.management.ThreadMXBean bean =
                (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long thread = Thread.currentThread().threadId();
        for (int i = 0; i < WARM_UP; i++) {
            call.run();
        }
        // The smallest of several rounds: a round that caught a JIT compilation allocates more.
        long best = Long.MAX_VALUE;
        for (int round = 0; round < ROUNDS; round++) {
            long before = bean.getThreadAllocatedBytes(thread);
            for (int i = 0; i < MEASURED; i++) {
                call.run();
            }
            best = Math.min(best, (bean.getThreadAllocatedBytes(thread) - before) / MEASURED);
        }
        return best;
    }

    /**
     * The allocation of every single call, from {@code getCurrentThreadAllocatedBytes} (exact, it
     * includes the used part of the TLAB), minus the same measurement around an empty call. The
     * game's own allocation of an identical call is deterministic once compiled, so the most
     * frequent value (the mode) resolves a few bytes where the average over a long loop (1 KB of
     * JIT and rehash noise) cannot. Returns {@code {min, median, mode, modeShare%, p90}}.
     */
    private static long[] perCall(Runnable call) {
        com.sun.management.ThreadMXBean bean =
                (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        for (int i = 0; i < WARM_UP; i++) {
            call.run();
        }
        long[] empty = deltas(bean, () -> {});
        long[] real = deltas(bean, call);
        long floor = mode(empty)[0];
        long[] sorted = real.clone();
        java.util.Arrays.sort(sorted);
        long[] mode = mode(real);
        return new long[] {
            sorted[0] - floor,
            sorted[sorted.length / 2] - floor,
            mode[0] - floor,
            mode[1] * 100 / real.length,
            sorted[sorted.length * 9 / 10] - floor
        };
    }

    private static long[] deltas(com.sun.management.ThreadMXBean bean, Runnable call) {
        long[] out = new long[PER_CALL_SAMPLES];
        for (int i = 0; i < out.length; i++) {
            long before = bean.getCurrentThreadAllocatedBytes();
            call.run();
            out[i] = bean.getCurrentThreadAllocatedBytes() - before;
        }
        return out;
    }

    /** {@code {value, count}} of the most frequent value. */
    private static long[] mode(long[] values) {
        java.util.HashMap<Long, Integer> counts = new java.util.HashMap<>();
        long best = 0;
        int bestCount = -1;
        for (long v : values) {
            int c = counts.merge(v, 1, Integer::sum);
            if (c > bestCount || (c == bestCount && v < best)) {
                best = v;
                bestCount = c;
            }
        }
        return new long[] {best, bestCount};
    }

    private static String describe(long[] stats) {
        return "min="
                + stats[0]
                + " median="
                + stats[1]
                + " mode="
                + stats[2]
                + " ("
                + stats[3]
                + "% of calls) p90="
                + stats[4];
    }

    /**
     * Switches every plugin-facing handler off for a measurement and returns what puts them back.
     * The GameTests share one bridge and some of them leave handlers installed (a hidden player
     * leaves the tracker handler for the rest of the run), so which handlers are live depends on
     * the order the batches ran in. Measured before this existed: {@code updatePlayer} read 416
     * B/call when the batch ran first and 440 B/call (one {@code CallbackInfo}, the active path: it
     * escapes into {@code eris$hiddenSlow}) when it ran after the hide test, with the Mixin
     * unchanged. The handlers are restored so later tests see what their predecessors left.
     */
    private static Runnable suspendPlugins() {
        var tracker = dev.brms.eris.mc1211.platform.TrackerMixinSupport.handler();
        var inventory = dev.brms.eris.mc1211.platform.InventoryMixinSupport.handler();
        var blockDrops = dev.brms.eris.mc1211.platform.BlockDropMixinSupport.handler();
        var tnt = dev.brms.eris.mc1211.platform.BlockActionMixinSupport.tnt();
        var bell = dev.brms.eris.mc1211.platform.BlockActionMixinSupport.bell();
        var note = dev.brms.eris.mc1211.platform.BlockActionMixinSupport.note();
        var canBuild = dev.brms.eris.mc1211.platform.BlockActionMixinSupport.canBuild();
        var progress = dev.brms.eris.mc1211.platform.BlockActionMixinSupport.progress();
        dev.brms.eris.mc1211.platform.BlockActionMixinSupport.set(null, null, null, null, null);
        boolean move = PlatformHooks.MOVE.active();
        boolean teleport = PlatformHooks.TELEPORT.active();
        var ignite = FireMixinSupport.ignite();
        var spreading = FireMixinSupport.spreading();
        var burn = FireMixinSupport.burn();
        FireMixinSupport.set(null, null, null);
        var place = FluidMixinSupport.place();
        var flow = FluidMixinSupport.flow();
        var bucket = FluidMixinSupport.bucket();
        FluidMixinSupport.set(null, null, null);
        var moves = dev.brms.eris.mc1211.platform.HopperMixinSupport.move();
        var pickups = dev.brms.eris.mc1211.platform.HopperMixinSupport.pickup();
        dev.brms.eris.mc1211.platform.HopperMixinSupport.set(null, null);
        var typed = CommandMixinSupport.typed();
        CommandMixinSupport.set(null);
        var serverCommands = CommandMixinSupport.server();
        CommandMixinSupport.setServer(null);
        var worldChange = EntityWorldMixinSupport.change();
        var worldUse = EntityWorldMixinSupport.use();
        var worldForm = EntityWorldMixinSupport.form();
        EntityWorldMixinSupport.set(null, null, null);
        var hangPlace = dev.brms.eris.mc1211.platform.HangingMixinSupport.place();
        var hangBreak = dev.brms.eris.mc1211.platform.HangingMixinSupport.breaking();
        var hangDamage = dev.brms.eris.mc1211.platform.HangingMixinSupport.damage();
        dev.brms.eris.mc1211.platform.HangingMixinSupport.set(null, null, null);
        var modes = dev.brms.eris.mc1211.platform.PlayerStateMixinSupport.gameModes();
        var food = dev.brms.eris.mc1211.platform.PlayerStateMixinSupport.food();
        var heals = dev.brms.eris.mc1211.platform.PlayerStateMixinSupport.heals();
        dev.brms.eris.mc1211.platform.PlayerStateMixinSupport.set(null, null, null);
        var merge = dev.brms.eris.mc1211.platform.ItemMixinSupport.merge();
        var despawn = dev.brms.eris.mc1211.platform.ItemMixinSupport.despawn();
        var travel = dev.brms.eris.mc1211.platform.ItemMixinSupport.travel();
        dev.brms.eris.mc1211.platform.ItemMixinSupport.set(null, null, null);
        var drops = dev.brms.eris.mc1211.platform.DeathMixinSupport.drops();
        dev.brms.eris.mc1211.platform.DeathMixinSupport.set(null);
        var playerDeaths = dev.brms.eris.mc1211.platform.DeathMixinSupport.playerDeaths();
        dev.brms.eris.mc1211.platform.DeathMixinSupport.setPlayers(null);
        Object placements = PlacementFrames.listener();
        PlacementFrames.listen(placements, false);
        dev.brms.eris.mc1211.platform.TrackerMixinSupport.handler(null);
        dev.brms.eris.mc1211.platform.InventoryMixinSupport.handler(null);
        boolean pickupItems = dev.brms.eris.mc1211.platform.PickupMixinSupport.items();
        var pickupArrows = dev.brms.eris.mc1211.platform.PickupMixinSupport.arrows();
        dev.brms.eris.mc1211.platform.PickupMixinSupport.items(false);
        dev.brms.eris.mc1211.platform.PickupMixinSupport.arrows(null);
        dev.brms.eris.mc1211.platform.BlockDropMixinSupport.handler(null);
        PlatformHooks.MOVE.setActive(false);
        PlatformHooks.TELEPORT.setActive(false);
        return () -> {
            CommandMixinSupport.set(typed);
            CommandMixinSupport.setServer(serverCommands);
            dev.brms.eris.mc1211.platform.TrackerMixinSupport.handler(tracker);
            dev.brms.eris.mc1211.platform.InventoryMixinSupport.handler(inventory);
            dev.brms.eris.mc1211.platform.PickupMixinSupport.items(pickupItems);
            dev.brms.eris.mc1211.platform.PickupMixinSupport.arrows(pickupArrows);
            dev.brms.eris.mc1211.platform.BlockDropMixinSupport.handler(blockDrops);
            dev.brms.eris.mc1211.platform.BlockActionMixinSupport.set(
                    tnt, bell, note, canBuild, progress);
            PlatformHooks.MOVE.setActive(move);
            PlatformHooks.TELEPORT.setActive(teleport);
            FireMixinSupport.set(ignite, spreading, burn);
            FluidMixinSupport.set(place, flow, bucket);
            dev.brms.eris.mc1211.platform.HopperMixinSupport.set(moves, pickups);
            dev.brms.eris.mc1211.platform.HangingMixinSupport.set(hangPlace, hangBreak, hangDamage);
            EntityWorldMixinSupport.set(worldChange, worldUse, worldForm);
            dev.brms.eris.mc1211.platform.PlayerStateMixinSupport.set(modes, food, heals);
            dev.brms.eris.mc1211.platform.ItemMixinSupport.set(merge, despawn, travel);
            dev.brms.eris.mc1211.platform.DeathMixinSupport.set(drops);
            dev.brms.eris.mc1211.platform.DeathMixinSupport.setPlayers(playerDeaths);
            if (placements != null) {
                PlacementFrames.listen(placements, true);
            }
        };
    }

    private static ServerPlayer player(GameTestHelper helper) {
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
        new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        return player;
    }

    /**
     * ADR-070: a furnace tick that starts and finishes an item, so that every smelting hook runs,
     * and the tick of an idle brewing stand. Compare with {@code
     * -Peris.gametest.skipMixins=AbstractFurnaceBlockEntityMixin,BrewingStandBlockEntityMixin}.
     */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void furnaceAndStandTicksAllocateNothingExtra(GameTestHelper helper)
            throws ReflectiveOperationException {
        var level = helper.getLevel();
        BlockPos furnaceAt = helper.absolutePos(new BlockPos(1, 2, 1));
        BlockPos standAt = helper.absolutePos(new BlockPos(3, 2, 1));
        level.setBlock(furnaceAt, Blocks.FURNACE.defaultBlockState(), 2 | 16);
        level.setBlock(standAt, Blocks.BREWING_STAND.defaultBlockState(), 2 | 16);
        var furnace = (AbstractFurnaceBlockEntity) level.getBlockEntity(furnaceAt);
        var stand = (BrewingStandBlockEntity) level.getBlockEntity(standAt);
        var lit = AbstractFurnaceBlockEntity.class.getDeclaredField("litTime");
        var total = AbstractFurnaceBlockEntity.class.getDeclaredField("cookingTotalTime");
        lit.setAccessible(true);
        total.setAccessible(true);
        furnace.setItem(0, new ItemStack(Items.RAW_IRON, 64));
        var input = furnace.getItem(0);
        lit.setInt(furnace, 1000);
        var furnaceState = level.getBlockState(furnaceAt).setValue(AbstractFurnaceBlock.LIT, true);
        level.setBlock(furnaceAt, furnaceState, 2 | 16);
        // A tick that smelts ends in setChanged, which for a state that is not air walks the six
        // neighbours (Level#updateNeighbourForOutputSignal): 40 B for Direction.values() and six
        // BlockPos of 24 B that the compiler removes only when it inlines the neighbour calls. That
        // depends on what else this server has run, and read as 328 B or 472 B, with and without
        // the furnace Mixins. The state handed to the tick is read only there (the lit state does
        // not change), so air leaves the walk out. The one Eris hook on the walk is asked below.
        var noNeighbours = Blocks.AIR.defaultBlockState();
        var chunks = level.getChunkSource();
        long[] chunkTest =
                perCall(() -> {
                    booleanSink = chunks.hasChunk(furnaceAt.getX() >> 4, furnaceAt.getZ() >> 4);
                });
        long[] smelting =
                perCall(() -> {
                    try {
                        lit.setInt(furnace, 1000);
                        total.setInt(furnace, 1);
                    } catch (IllegalAccessException e) {
                        throw new IllegalStateException(e);
                    }
                    input.setCount(64);
                    furnace.setItem(2, ItemStack.EMPTY);
                    AbstractFurnaceBlockEntity.serverTick(level, furnaceAt, noNeighbours, furnace);
                });
        var standState = level.getBlockState(standAt);
        long[] idle =
                perCall(() ->
                        BrewingStandBlockEntity.serverTick(level, standAt, standState, stand));
        System.out.println("ERIS-ALLOC-CALL furnaceTick " + describe(smelting));
        System.out.println("ERIS-ALLOC-CALL idleStandTick " + describe(idle));
        if (chunkTest[2] > 0) {
            helper.fail("hasChunk allocates " + describe(chunkTest));
        }
        if (furnace.getItem(2).isEmpty()) {
            helper.fail("the measured furnace never smelted");
        }
        if (smelting[2] > FURNACE_TICK_BUDGET_BYTES) {
            helper.fail("furnace tick allocates " + describe(smelting));
        }
        if (idle[2] > STAND_TICK_BUDGET_BYTES) {
            helper.fail("idle stand tick allocates " + describe(idle));
        }
        helper.succeed();
    }

    /**
     * ADR-071 track B4: a fluid tick that changes its level and a random tick that wets farmland.
     * Compare with {@code -Peris.gametest.skipMixins=FlowingFluidLevelMixin,FarmMoistureMixin} for
     * the game's own figures.
     */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void fluidAndFarmTicksAllocateNothingExtra(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos waterAt = helper.absolutePos(new BlockPos(1, 2, 1));
        BlockPos farmAt = helper.absolutePos(new BlockPos(4, 2, 4));
        level.setBlock(waterAt.below(), Blocks.STONE.defaultBlockState(), 2 | 16);
        level.setBlock(farmAt.east(), Blocks.WATER.defaultBlockState(), 2 | 16);
        var orphan =
                Blocks.WATER
                        .defaultBlockState()
                        .setValue(
                                net.minecraft.world.level.block.state.properties
                                        .BlockStateProperties.LEVEL,
                                7);
        var fluid = orphan.getFluidState();
        long[] drying =
                perCall(() -> {
                    level.setBlock(waterAt, orphan, 2 | 16);
                    fluid.tick(level, waterAt);
                });
        var dry = Blocks.FARMLAND.defaultBlockState();
        long[] wetting =
                perCall(() -> {
                    level.setBlock(farmAt, dry, 2 | 16);
                    dry.randomTick(level, farmAt, level.getRandom());
                });
        System.out.println("ERIS-ALLOC-CALL fluidTick " + describe(drying));
        System.out.println("ERIS-ALLOC-CALL farmTick " + describe(wetting));
        if (!level.getBlockState(waterAt).isAir() || level.getBlockState(farmAt) == dry) {
            helper.fail("the measured ticks changed nothing");
        }
        if (drying[2] > FLUID_TICK_BUDGET_BYTES) {
            helper.fail("fluid tick allocates " + describe(drying));
        }
        if (wetting[2] > FARM_TICK_BUDGET_BYTES) {
            helper.fail("farmland random tick allocates " + describe(wetting));
        }
        helper.succeed();
    }

    /**
     * ADR-071 I2: an item wearing, a very busy site also for mods. Compare with {@code
     * -Peris.gametest.skipMixins=ItemStackWearMixin}. The listening figure is reported, not
     * bounded: a subscriber pays for the hook and its live stack.
     */
    @GameTest(template = "empty", batch = "eris_alloc")
    @SuppressWarnings("try") // a held subscription
    public static void wearAllocatesNothingExtra(GameTestHelper helper) {
        var level = helper.getLevel();
        var zombie = net.minecraft.world.entity.EntityType.ZOMBIE.create(level);
        ItemStack pickaxe = new ItemStack(Items.IRON_PICKAXE);
        // Written once, so the measured calls only replace the value of the component.
        pickaxe.setDamageValue(1);
        Runnable wear =
                () -> {
                    pickaxe.hurtAndBreak(1, level, zombie, item -> {});
                    pickaxe.setDamageValue(1);
                };
        long[] idle = perCall(wear);
        System.out.println("ERIS-ALLOC-CALL wear idle " + describe(idle));
        ErisGameBridge bridge =
                new ErisGameBridge(level.getServer(), System.getLogger("eris-test"));
        try (var subscription = bridge.hooks().items().itemDamage().subscribe(e -> {})) {
            System.out.println("ERIS-ALLOC-CALL wear listening " + describe(perCall(wear)));
        } finally {
            bridge.close();
        }
        if (pickaxe.getCount() != 1 || pickaxe.getDamageValue() != 1) {
            helper.fail("the measured item changed");
        }
        if (idle[2] > WEAR_BUDGET_BYTES) {
            helper.fail("wear allocates " + describe(idle));
        }
        helper.succeed();
    }

    /**
     * ADR-071 B3: a knockback, the hot path of combat. Compare with {@code
     * -Peris.gametest.skipMixins=LivingKnockbackMixin} for the game's own figure (NeoForge's event
     * and the vectors).
     */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void knockbackAllocatesNothingExtra(GameTestHelper helper) {
        var level = helper.getLevel();
        var cow = net.minecraft.world.entity.EntityType.COW.create(level);
        BlockPos at = helper.absolutePos(new BlockPos(2, 2, 2));
        cow.moveTo(at.getX(), at.getY(), at.getZ(), 0, 0);
        long[] hit =
                perCall(() -> {
                    cow.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
                    cow.knockback(0.4, 1, 0);
                });
        System.out.println("ERIS-ALLOC-CALL knockback " + describe(hit));
        if (cow.getDeltaMovement().lengthSqr() == 0) {
            helper.fail("the measured knockback pushed nothing");
        }
        if (hit[2] > KNOCKBACK_BUDGET_BYTES) {
            helper.fail("knockback allocates " + describe(hit));
        }
        helper.succeed();
    }

    /**
     * ADR-071 track B6: a placement check, a crack update and a neighbour update of an unpowered
     * TNT, the sites a plugin-less server passes often. Compare with {@code
     * -Peris.gametest.skipMixins=BlockItemCanBuildMixin,BreakProgressMixin,TntBlockMixin} for the
     * game's own figures.
     */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void blockActionSitesAllocateNothingExtra(GameTestHelper helper)
            throws ReflectiveOperationException {
        var level = helper.getLevel();
        Runnable restore = suspendPlugins();
        try {
            BlockPos at = helper.absolutePos(new BlockPos(2, 3, 2));
            level.setBlock(at.below(), Blocks.STONE.defaultBlockState(), 2 | 16);
            level.setBlock(at, Blocks.AIR.defaultBlockState(), 2 | 16);
            var item = (net.minecraft.world.item.BlockItem) net.minecraft.world.item.Items.STONE;
            var context =
                    new net.minecraft.world.item.context.BlockPlaceContext(
                            level,
                            null,
                            net.minecraft.world.InteractionHand.MAIN_HAND,
                            new net.minecraft.world.item.ItemStack(item),
                            new net.minecraft.world.phys.BlockHitResult(
                                    net.minecraft.world.phys.Vec3.atCenterOf(at),
                                    net.minecraft.core.Direction.UP,
                                    at,
                                    false));
            var canPlace =
                    net.minecraft.world.item.BlockItem.class.getDeclaredMethod(
                            "canPlace",
                            net.minecraft.world.item.context.BlockPlaceContext.class,
                            net.minecraft.world.level.block.state.BlockState.class);
            canPlace.setAccessible(true);
            var stone = Blocks.STONE.defaultBlockState();
            Object[] arguments = {context, stone};
            long[] placing =
                    perCall(() -> {
                        try {
                            booleanSink = (Boolean) canPlace.invoke(item, arguments);
                        } catch (ReflectiveOperationException e) {
                            throw new AssertionError(e);
                        }
                    });
            long[] cracking = perCall(() -> level.destroyBlockProgress(-7, at, 4));
            level.setBlock(at, Blocks.TNT.defaultBlockState(), 2 | 16);
            var tnt = level.getBlockState(at);
            long[] neighbour =
                    perCall(() ->
                            tnt.handleNeighborChanged(level, at, Blocks.STONE, at.east(), false));
            System.out.println("ERIS-ALLOC-CALL canPlace " + describe(placing));
            System.out.println("ERIS-ALLOC-CALL destroyProgress " + describe(cracking));
            System.out.println("ERIS-ALLOC-CALL tntNeighbor " + describe(neighbour));
            level.setBlock(at, Blocks.AIR.defaultBlockState(), 2 | 16);
            requireBudget(helper, "canPlace", placing[2], CAN_PLACE_BUDGET_BYTES);
            requireBudget(helper, "destroyBlockProgress", cracking[2], CRACK_BUDGET_BYTES);
            requireBudget(helper, "tnt neighbour", neighbour[2], TNT_NEIGHBOUR_BUDGET_BYTES);
        } finally {
            restore.run();
        }
        helper.succeed();
    }

    /**
     * ADR-019: the save hook of an entity without plugin data. Compare with {@code
     * -Peris.gametest.skipMixins=EntityPluginDataMixin} for the game's own figure.
     */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void entitySaveWithoutDataAllocatesNothingExtra(GameTestHelper helper) {
        var marker = net.minecraft.world.entity.EntityType.MARKER.create(helper.getLevel());
        long[] stats =
                perCall(() -> sink = marker.saveWithoutId(new net.minecraft.nbt.CompoundTag()));
        System.out.println("ERIS-ALLOC-CALL entitySave " + describe(stats));
        if (stats[2] > ENTITY_SAVE_BUDGET_BYTES) {
            helper.fail("entity save allocates " + describe(stats));
        }
        helper.succeed();
    }

    /** ADR-014 Amendment F: with no plugin the rule is off and a command check allocates 0 B. */
    /**
     * ADR-070: the tick events are the hot site of the server hooks, and without a subscriber they
     * have no listener at all, so a tick pays nothing for them.
     */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void serverTickHooksHaveNoListenerWhileIdle(GameTestHelper helper) {
        ErisServerHooks hooks =
                new ErisServerHooks(helper.getLevel().getServer(), System.getLogger("eris"));
        try {
            if (hooks.listeningToTicks()) {
                helper.fail("listening with no subscriber");
            }
            var start = hooks.tickStart().subscribe(tick -> {});
            var end = hooks.tickEnd().subscribe(tick -> {});
            if (!hooks.listeningToTicks()) {
                helper.fail("not listening with subscribers");
            }
            start.close();
            end.close();
            if (hooks.listeningToTicks()) {
                helper.fail("a listener stayed after the last subscriber left");
            }
        } finally {
            hooks.close();
        }
        helper.succeed();
    }

    /** ADR-070 track V: the collision hooks sit on {@code Entity#move} and the cart's tick. */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void vehicleCollisionHooksAreOffWithoutPlugins(GameTestHelper helper) {
        if (dev.brms.eris.mc1211.platform.VehicleMixinSupport.hitEntity() != null
                || dev.brms.eris.mc1211.platform.VehicleMixinSupport.hitBlock() != null) {
            helper.fail("a vehicle collision hook is on without a listener");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eris_alloc")
    public static void commandCheckAllocatesNothingWithoutPlugins(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        var source = player.createCommandSourceStack();
        var root = helper.getLevel().getServer().getCommands().getDispatcher().getRoot();
        var list = root.getChild("list");
        var stop = root.getChild("stop");
        long bytes =
                bytesPerCall(() -> {
                    list.canUse(source);
                    stop.canUse(source);
                });
        System.out.println("ERIS-ALLOC command canUse: " + bytes + " B/call");
        if (PermissionService.paperDefaults() || bytes != 0) {
            helper.fail("canUse allocated " + bytes + " B/call without plugins");
        }
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eris_alloc")
    public static void movePacketAllocatesNothingWithoutPlugins(GameTestHelper helper) {
        Runnable restore = suspendPlugins();
        ServerPlayer player = player(helper);
        try {
            // The client confirms the join teleport so packets are processed.
            player.connection.handleAcceptTeleportPacket(
                    new net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket(
                            1));
            double x = player.getX();
            double y = player.getY();
            double z = player.getZ();
            ServerboundMovePlayerPacket packet = new ServerboundMovePlayerPacket.Pos(x, y, z, true);
            long bytes = bytesPerCall(() -> player.connection.handleMovePlayer(packet));
            System.out.println("ERIS-ALLOC handleMovePlayer bytes/call=" + bytes);
            System.out.println(
                    "ERIS-ALLOC-CALL handleMovePlayer "
                            + describe(perCall(() -> player.connection.handleMovePlayer(packet))));
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
            restore.run();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eris_alloc")
    public static void containerClickAllocatesNothingWithoutPlugins(GameTestHelper helper) {
        Runnable restore = suspendPlugins();
        ServerPlayer player = player(helper);
        try {
            long bytes =
                    bytesPerCall(
                            () -> player.containerMenu.clicked(0, 0, ClickType.PICKUP, player));
            System.out.println("ERIS-ALLOC clicked bytes/call=" + bytes);
            System.out.println(
                    "ERIS-ALLOC-CALL clicked "
                            + describe(
                                    perCall(() ->
                                            player.containerMenu.clicked(
                                                    0, 0, ClickType.PICKUP, player))));
            if (bytes > CLICK_BUDGET_BYTES) {
                helper.fail("clicked allocates " + bytes + " B/call, budget " + CLICK_BUDGET_BYTES);
            }
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
            restore.run();
        }
        helper.succeed();
    }

    /**
     * ADR-018 Amendment C.2: {@code ConfigSendOrderMixin} wraps every clientbound send. With no
     * grant ({@code NegotiationGuardState} off) the wrap must add nothing to the game's own
     * allocation of the same send (measured with and without the Mixin: {@code
     * -Peris.gametest.skipMixins=ConfigSendOrderMixin}); an escaping {@code Operation} would add 16
     * B or more. The packet is a play-phase ping and the channel's outbound queue is drained in the
     * call, so only the send itself is measured.
     */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void sendAllocatesNothingWithoutAGrant(GameTestHelper helper) {
        Runnable restore = suspendPlugins();
        ServerPlayer player = player(helper);
        try {
            EmbeddedChannel channel = (EmbeddedChannel) player.connection.getConnection().channel();
            while (channel.readOutbound() != null) {
                // the join packets
            }
            net.minecraft.network.protocol.common.ClientboundPingPacket packet =
                    new net.minecraft.network.protocol.common.ClientboundPingPacket(1);
            Runnable call =
                    () -> {
                        player.connection.send(packet);
                        channel.readOutbound();
                    };
            long bytes = bytesPerCall(call);
            System.out.println("ERIS-ALLOC send bytes/call=" + bytes);
            System.out.println("ERIS-ALLOC-CALL send " + describe(perCall(call)));
            if (bytes > SEND_BUDGET_BYTES) {
                helper.fail("send allocates " + bytes + " B/call, budget " + SEND_BUDGET_BYTES);
            }
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
            restore.run();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eris_alloc")
    public static void trackerUpdateAllocatesNothingWithoutPlugins(GameTestHelper helper)
            throws ReflectiveOperationException {
        Runnable restore = suspendPlugins();
        ServerPlayer viewer = player(helper);
        ServerPlayer other = player(helper);
        try {
            // Reflection on game classes is fine in a test; the Mixin target is a private inner
            // class of ChunkMap.
            net.minecraft.server.level.ChunkMap map = helper.getLevel().getChunkSource().chunkMap;
            java.lang.reflect.Field field =
                    net.minecraft.server.level.ChunkMap.class.getDeclaredField("entityMap");
            field.setAccessible(true);
            @SuppressWarnings("unchecked")
            it.unimi.dsi.fastutil.ints.Int2ObjectMap<Object> tracked =
                    (it.unimi.dsi.fastutil.ints.Int2ObjectMap<Object>) field.get(map);
            Object entry = tracked.get(other.getId());
            if (entry == null) {
                helper.fail("no tracker entry for the second player");
                return;
            }
            java.lang.reflect.Method update =
                    entry.getClass().getDeclaredMethod("updatePlayer", ServerPlayer.class);
            update.setAccessible(true);
            java.lang.invoke.MethodHandle handle =
                    java.lang.invoke.MethodHandles.lookup().unreflect(update);
            Runnable call =
                    () -> {
                        try {
                            handle.invoke(entry, viewer);
                        } catch (Throwable t) {
                            throw new IllegalStateException(t);
                        }
                    };
            System.out.println("ERIS-ALLOC updatePlayer bytes/call=" + bytesPerCall(call));
            System.out.println("ERIS-ALLOC-CALL updatePlayer " + describe(perCall(call)));
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(other);
            helper.getLevel().getServer().getPlayerList().remove(viewer);
            restore.run();
        }
        helper.succeed();
    }

    /**
     * ADR-071 track A3: the injections on an entity's add, removal, section change and on {@code
     * ChunkMap#tick} count an integer. The figures are printed for the comparison with the same run
     * without the Mixins ({@code -Peris.gametest.skipMixins}); the budgets are the game's own.
     */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void entityLifeAllocatesNothingExtraWithoutPlugins(GameTestHelper helper)
            throws Throwable {
        if (dev.brms.eris.mc1211.platform.EntityLifeSupport.handler() != null) {
            helper.fail("the allocation run must have no listener");
            return;
        }
        var level = helper.getLevel();
        net.minecraft.world.phys.Vec3 at =
                helper.absoluteVec(new net.minecraft.world.phys.Vec3(1, 2, 1));
        var stand = net.minecraft.world.entity.EntityType.ARMOR_STAND.create(level);
        stand.setPos(at);
        level.addFreshEntity(stand);
        // Between two sections, so every call changes section.
        Runnable section =
                () -> {
                    stand.setPos(stand.getX(), stand.getY() > at.y + 8 ? at.y : at.y + 16, at.z);
                };
        Runnable addRemove =
                () -> {
                    var marker = net.minecraft.world.entity.EntityType.MARKER.create(level);
                    marker.setPos(at);
                    level.addFreshEntity(marker);
                    marker.discard();
                };
        java.lang.reflect.Method tick =
                net.minecraft.server.level.ChunkMap.class.getDeclaredMethod("tick");
        tick.setAccessible(true);
        java.lang.invoke.MethodHandle handle =
                java.lang.invoke.MethodHandles.lookup()
                        .unreflect(tick)
                        .bindTo(level.getChunkSource().chunkMap);
        Runnable chunkMap =
                () -> {
                    try {
                        handle.invoke();
                    } catch (Throwable t) {
                        throw new IllegalStateException(t);
                    }
                };
        long[] figures = {perCall(section)[2], perCall(addRemove)[2], perCall(chunkMap)[2]};
        stand.discard();
        System.out.println(
                "ERIS-ALLOC entity section="
                        + figures[0]
                        + " addRemove="
                        + figures[1]
                        + " chunkMapTick="
                        + figures[2]);
        long[] budgets = {
            ENTITY_SECTION_BUDGET_BYTES, ENTITY_ADD_BUDGET_BYTES, CHUNK_MAP_TICK_BUDGET_BYTES
        };
        for (int i = 0; i < figures.length; i++) {
            if (figures[i] > budgets[i]) {
                helper.fail("case " + i + " allocates " + figures[i] + " B, budget " + budgets[i]);
                return;
            }
        }
        helper.succeed();
    }

    /**
     * ADR-044: what one item entity costs while a plugin listens for spawns with an empty handler:
     * the join event with the bridge's listener minus the same event without a bridge. The
     * binding's own objects (the Bukkit wrapper and event) are not part of it.
     */
    @GameTest(template = "empty", batch = "eris_alloc")
    @SuppressWarnings("try") // the subscription is held open, not called
    public static void itemHooksWithAnEmptyListenerStayInBudget(GameTestHelper helper)
            throws Throwable {
        Runnable restore = suspendPlugins();
        var level = helper.getLevel();
        var item =
                new net.minecraft.world.entity.item.ItemEntity(
                        level,
                        0,
                        100,
                        0,
                        new net.minecraft.world.item.ItemStack(
                                net.minecraft.world.item.Items.STONE));
        Runnable call =
                () ->
                        sink =
                                net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(
                                        new net.neoforged.neoforge.event.entity
                                                .EntityJoinLevelEvent(item, level));
        ErisGameBridge bridge = null;
        try {
            if (PluginService.bridge() != null) {
                helper.fail("the allocation run must have no plugin bridge");
                return;
            }
            long bare = bytesPerCall(call);
            long bareNanos = nanosPerCall(call);
            bridge = new ErisGameBridge(level.getServer(), System.getLogger("eris-alloc"));
            try (var subscription = bridge.entityHooks().spawn().subscribe(spawn -> {})) {
                long with = bytesPerCall(call);
                long withNanos = nanosPerCall(call);
                System.out.println(
                        "ERIS-ALLOC item spawn (empty listener) bytes/item="
                                + (with - bare)
                                + " (join event "
                                + bare
                                + " B) ns/item="
                                + (withNanos - bareNanos));
                if (with - bare > ITEM_HOOK_BUDGET_BYTES) {
                    helper.fail(
                            "an item spawn allocates "
                                    + (with - bare)
                                    + " B, budget "
                                    + ITEM_HOOK_BUDGET_BYTES);
                }
            }
            measureMergeAndDespawn(helper, bridge, item);
        } finally {
            if (bridge != null) {
                bridge.close();
            }
            restore.run();
        }
        helper.succeed();
    }

    /** ADR-044: merge and despawn with an empty listener, on the merged handlers alone. */
    @SuppressWarnings("try") // the subscriptions are held open
    private static void measureMergeAndDespawn(
            GameTestHelper helper,
            ErisGameBridge bridge,
            net.minecraft.world.entity.item.ItemEntity target)
            throws Throwable {
        var type = net.minecraft.world.entity.item.ItemEntity.class;
        var item =
                new net.minecraft.world.entity.item.ItemEntity(
                        helper.getLevel(), 0, 100, 0, target.getItem().copy());
        var one = target.getItem();
        var two = item.getItem();
        var merging = merged(type, "eris$merge");
        var expiring = merged(type, "eris$despawn");
        try (var merges = bridge.entityHooks().itemMerge().subscribe(event -> {});
                var despawns = bridge.entityHooks().itemDespawn().subscribe(event -> {})) {
            long merge =
                    smallestRound(() ->
                            intSink =
                                    (boolean) merging.invokeExact(item, target, one, item, two)
                                            ? 1
                                            : 0)
                            / PER_CALL_SAMPLES;
            // At the age limit, so that the question is asked.
            item.lifespan = 0;
            long despawn =
                    smallestRound(() -> intSink = (int) expiring.invokeExact(item, 0))
                            / PER_CALL_SAMPLES;
            System.out.println("ERIS-ALLOC item merge (empty listener) bytes/call=" + merge);
            System.out.println("ERIS-ALLOC item despawn (empty listener) bytes/call=" + despawn);
            if (merge > ITEM_HOOK_BUDGET_BYTES || despawn > ITEM_HOOK_BUDGET_BYTES) {
                helper.fail("merge " + merge + " B, despawn " + despawn + " B, budget 400");
            }
        }
    }

    private static long nanosPerCall(Runnable call) {
        long best = Long.MAX_VALUE;
        for (int round = 0; round < ROUNDS; round++) {
            long before = System.nanoTime();
            for (int i = 0; i < MEASURED; i++) {
                call.run();
            }
            best = Math.min(best, (System.nanoTime() - before) / MEASURED);
        }
        return best;
    }

    /**
     * ADR-044: the item entity and death drop hooks, measured on the merged method alone, with no
     * plugin allocate 0 B. The control installs handlers that allocate one 16 B object, which must
     * be seen through every hook. Run also with C1 only. The {@code CallbackInfo} of the travel
     * injection is built at its call site, so it is not part of this number (that path is one
     * dimension change).
     */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void itemHooksAllocateNothingWithoutPlugins(GameTestHelper helper)
            throws Throwable {
        Runnable restore = suspendPlugins();
        try {
            var level = helper.getLevel();
            var at = helper.absolutePos(new net.minecraft.core.BlockPos(2, 3, 2));
            var one = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STONE);
            var two = one.copy();
            var target =
                    new net.minecraft.world.entity.item.ItemEntity(
                            level, at.getX(), at.getY(), at.getZ(), one);
            var item =
                    new net.minecraft.world.entity.item.ItemEntity(
                            level, at.getX(), at.getY(), at.getZ(), two);
            var type = net.minecraft.world.entity.item.ItemEntity.class;
            var merging = merged(type, "eris$merge");
            var expiring = merged(type, "eris$despawn");
            var travelling = merged(net.minecraft.server.level.ServerLevel.class, "eris$travel");
            var info =
                    new org.spongepowered.asm.mixin.injection.callback.CallbackInfo("test", false);
            var dropping =
                    merged(net.neoforged.neoforge.common.CommonHooks.class, "eris$livingDrops");
            var victim = net.minecraft.world.entity.EntityType.PIG.create(level);
            var source = level.damageSources().generic();
            java.util.Collection<net.minecraft.world.entity.item.ItemEntity> fallen =
                    java.util.List.of();
            java.util.Map<String, HookCall> calls = new java.util.LinkedHashMap<>();
            calls.put(
                    "merge",
                    () ->
                            intSink =
                                    (boolean) merging.invokeExact(item, target, one, item, two)
                                            ? 1
                                            : 0);
            calls.put("despawn", () -> intSink = (int) expiring.invokeExact(item, 0));
            calls.put(
                    "travel",
                    () -> {
                        travelling.invokeExact(
                                level, (net.minecraft.world.entity.Entity) item, info);
                    });

            calls.put(
                    "drops",
                    () ->
                            intSink =
                                    (boolean)
                                                    dropping.invokeExact(
                                                            false,
                                                            (net.minecraft.world.entity
                                                                            .LivingEntity)
                                                                    victim,
                                                            source,
                                                            fallen)
                                            ? 1
                                            : 0);
            var dying = merged(net.neoforged.neoforge.common.CommonHooks.class, "eris$livingDeath");
            ServerPlayer player = player(helper);
            calls.put(
                    "player death",
                    () ->
                            intSink =
                                    (boolean)
                                                    dying.invokeExact(
                                                            false,
                                                            (net.minecraft.world.entity
                                                                            .LivingEntity)
                                                                    player,
                                                            source)
                                            ? 1
                                            : 0);

            java.util.List<String> failures = new java.util.ArrayList<>();
            for (var entry : calls.entrySet()) {
                long idle = smallestRound(entry.getValue());
                System.out.println(
                        "ERIS-ALLOC item "
                                + entry.getKey()
                                + " idle bytes="
                                + idle
                                + "/"
                                + PER_CALL_SAMPLES);
                if (idle != 0) {
                    failures.add(entry.getKey() + " allocates " + idle + " B with no plugin");
                }
            }
            dev.brms.eris.mc1211.platform.ItemMixinSupport.set(
                    (a, b) -> {
                        sink = new Object();
                        return true;
                    },
                    a -> {
                        sink = new Object();
                        return false;
                    },
                    a -> sink = new Object());
            dev.brms.eris.mc1211.platform.DeathMixinSupport.set(
                    (entity, items, cancelled) -> sink = new Object());
            dev.brms.eris.mc1211.platform.DeathMixinSupport.setPlayers(
                    (dead, cause) -> sink = new Object());
            // At the age limit, so that the despawn question is asked.
            item.lifespan = 0;
            for (var entry : calls.entrySet()) {
                long read = smallestRound(entry.getValue()) / PER_CALL_SAMPLES;
                System.out.println(
                        "ERIS-ALLOC item " + entry.getKey() + " control bytes/call=" + read);
                if (read < 16) {
                    failures.add(entry.getKey() + " control reads " + read + " B/call");
                }
            }
            helper.getLevel().getServer().getPlayerList().remove(player);
            if (!failures.isEmpty()) {
                helper.fail(String.join("; ", failures));
            }
        } finally {
            dev.brms.eris.mc1211.platform.ItemMixinSupport.set(null, null, null);
            dev.brms.eris.mc1211.platform.DeathMixinSupport.set(null);
            dev.brms.eris.mc1211.platform.DeathMixinSupport.setPlayers(null);
            restore.run();
        }
        helper.succeed();
    }

    /** ADR-067: the hooks on the two {@code playerTouch} paths, which run every tick. */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void pickupHooksAllocateNothingWithoutPlugins(GameTestHelper helper)
            throws Throwable {
        Runnable restore = suspendPlugins();
        ServerPlayer player = player(helper);
        try {
            var level = helper.getLevel();
            var entity =
                    new net.minecraft.world.entity.item.ItemEntity(
                            level,
                            0,
                            0,
                            0,
                            new net.minecraft.world.item.ItemStack(
                                    net.minecraft.world.item.Items.STONE));
            var arrow = net.minecraft.world.entity.EntityType.ARROW.create(level);
            var held = entity.getItem();
            var type = net.minecraft.world.entity.item.ItemEntity.class;
            var arrows = net.minecraft.world.entity.projectile.AbstractArrow.class;
            var start = merged(type, "eris$startTouch");
            var stack = merged(type, "eris$replacedStack");
            var fly = merged(type, "eris$flyAtPlayer");
            var asking = merged(arrows, "eris$pickingUp");
            var forget = merged(arrows, "eris$forget");
            java.util.Map<String, HookCall> calls = new java.util.LinkedHashMap<>();
            calls.put(
                    "start",
                    () -> {
                        var same =
                                (net.minecraft.world.entity.item.ItemEntity)
                                        start.invokeExact(entity, entity);
                        intSink = same == entity ? 1 : 0;
                    });
            calls.put(
                    "stack",
                    () -> {
                        var same =
                                (net.minecraft.world.item.ItemStack)
                                        stack.invokeExact(entity, held);
                        intSink = same == held ? 1 : 0;
                    });
            calls.put(
                    "fly",
                    () ->
                            intSink =
                                    (boolean)
                                                    fly.invokeExact(
                                                            entity,
                                                            (net.minecraft.world.entity.player
                                                                            .Player)
                                                                    player,
                                                            (net.minecraft.world.entity.Entity)
                                                                    entity,
                                                            1)
                                            ? 1
                                            : 0);
            calls.put(
                    "arrow",
                    () ->
                            intSink =
                                    (int)
                                            asking.invoke(
                                                    arrow,
                                                    0,
                                                    (net.minecraft.world.entity.player.Player)
                                                            player));
            calls.put("forget", () -> intSink = (boolean) forget.invoke(arrow, true) ? 1 : 0);
            java.util.List<String> failures = new java.util.ArrayList<>();
            for (var entry : calls.entrySet()) {
                long idle = smallestRound(entry.getValue());
                System.out.println(
                        "ERIS-ALLOC pickup "
                                + entry.getKey()
                                + " idle bytes="
                                + idle
                                + "/"
                                + PER_CALL_SAMPLES);
                if (idle != 0) {
                    failures.add(entry.getKey() + " allocates " + idle + " B with no plugin");
                }
            }
            if (!failures.isEmpty()) {
                helper.fail(String.join("; ", failures));
            }
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
            restore.run();
        }
        helper.succeed();
    }

    /** ADR-071 track B5: the sleep counter's hook, on a tick, and the four of an attack. */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void momentHooksAllocateNothingWithoutPlugins(GameTestHelper helper)
            throws Throwable {
        if (dev.brms.eris.mc1211.platform.PlayerMomentMixinSupport.handler() != null) {
            helper.fail("a plugin listens: the measurement needs none");
        }
        ServerPlayer player = player(helper);
        try {
            var deepSleep =
                    merged(net.minecraft.world.entity.player.Player.class, "eris$deepSleep");
            net.minecraft.world.entity.player.Player sleeper = player;
            var type = net.minecraft.world.entity.player.Player.class;
            var notAttackable = merged(type, "eris$notAttackable");
            var attack = merged(type, "eris$askAttack");
            var hit = merged(type, "eris$landedHit");
            var cooldown = merged(type, "eris$askCooldown");
            net.minecraft.world.entity.Entity target = player;
            java.util.Map<String, HookCall> calls = new java.util.LinkedHashMap<>();
            calls.put("deepSleep", () -> intSink = (int) deepSleep.invokeExact(sleeper, 100));
            calls.put(
                    "notAttackable",
                    () ->
                            intSink =
                                    (boolean) notAttackable.invokeExact(sleeper, true, target)
                                            ? 1
                                            : 0);
            calls.put(
                    "attack",
                    () -> intSink = (boolean) attack.invokeExact(sleeper, false, target) ? 1 : 0);
            calls.put("hit", () -> intSink = (boolean) hit.invokeExact(sleeper, true) ? 1 : 0);
            calls.put(
                    "cooldown",
                    () ->
                            intSink =
                                    (boolean) cooldown.invokeExact(sleeper, sleeper, target)
                                            ? 1
                                            : 0);
            java.util.List<String> failures = new java.util.ArrayList<>();
            for (var entry : calls.entrySet()) {
                long idle = smallestRound(entry.getValue());
                System.out.println(
                        "ERIS-ALLOC moment "
                                + entry.getKey()
                                + " idle bytes="
                                + idle
                                + "/"
                                + PER_CALL_SAMPLES);
                if (idle != 0) {
                    failures.add(entry.getKey() + " allocates " + idle + " B with no plugin");
                }
            }
            if (!failures.isEmpty()) {
                helper.fail(String.join("; ", failures));
            }
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /**
     * ADR-071 track X1: the orb's value hooks, on every pickup and on every pair the merge scan
     * finds. The level and furnace hooks run only on a change or a broken furnace.
     */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void experienceHooksAllocateNothingWithoutPlugins(GameTestHelper helper)
            throws Throwable {
        var support = dev.brms.eris.mc1211.platform.ExperienceMixinSupport.class;
        if (dev.brms.eris.mc1211.platform.ExperienceMixinSupport.gain() != null
                || dev.brms.eris.mc1211.platform.ExperienceMixinSupport.orbMerge() != null
                || dev.brms.eris.mc1211.platform.ExperienceMixinSupport.mend() != null
                || dev.brms.eris.mc1211.platform.ExperienceMixinSupport.cooldown() != null) {
            helper.fail("a plugin listens: the measurement needs none (" + support + ")");
        }
        ServerPlayer player = player(helper);
        try {
            var type = net.minecraft.world.entity.ExperienceOrb.class;
            var orb = new net.minecraft.world.entity.ExperienceOrb(helper.getLevel(), 0, 0, 0, 3);
            var other = new net.minecraft.world.entity.ExperienceOrb(helper.getLevel(), 0, 0, 0, 3);
            var stack =
                    new net.minecraft.world.item.ItemStack(
                            net.minecraft.world.item.Items.IRON_PICKAXE);
            var picked =
                    java.util.Optional
                            .<net.minecraft.world.item.enchantment.EnchantedItemInUse>empty();
            var cooldown = merged(type, "eris$cooldown");
            var gain = merged(type, "eris$gain");
            var mend = merged(type, "eris$mend");
            var keepDamage = merged(type, "eris$keepDamage");
            var keepExperience = merged(type, "eris$keepExperience");
            var merge = merged(type, "eris$merge");
            net.minecraft.world.entity.player.Player toucher = player;
            java.util.Map<String, HookCall> calls = new java.util.LinkedHashMap<>();
            calls.put("cooldown", () -> intSink = (int) cooldown.invokeExact(orb, 2, toucher));
            calls.put("gain", () -> intSink = (int) gain.invokeExact(orb, 7, toucher));
            calls.put(
                    "mend",
                    () -> intSink = (int) mend.invokeExact(orb, 8, player, 10, stack, picked, 20));
            calls.put(
                    "keepDamage",
                    () -> intSink = (boolean) keepDamage.invokeExact(orb, stack, 3) ? 1 : 0);
            calls.put(
                    "keepExperience", () -> intSink = (int) keepExperience.invokeExact(orb, 4, 10));
            calls.put(
                    "merge", () -> intSink = (boolean) merge.invokeExact(orb, orb, other) ? 1 : 0);
            java.util.List<String> failures = new java.util.ArrayList<>();
            for (var entry : calls.entrySet()) {
                long idle = smallestRound(entry.getValue());
                System.out.println(
                        "ERIS-ALLOC experience "
                                + entry.getKey()
                                + " idle bytes="
                                + idle
                                + "/"
                                + PER_CALL_SAMPLES);
                if (idle != 0) {
                    failures.add(entry.getKey() + " allocates " + idle + " B with no plugin");
                }
            }
            if (!failures.isEmpty()) {
                helper.fail(String.join("; ", failures));
            }
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /**
     * ADR-071 track E2: the glide, swim and pose writes run every tick for every entity. Without a
     * plugin, and with a listener while nothing changes, they allocate nothing.
     */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void movementStateHooksAllocateNothing(GameTestHelper helper) throws Throwable {
        if (dev.brms.eris.mc1211.platform.MobMovementMixinSupport.glide() != null
                || dev.brms.eris.mc1211.platform.MobMovementMixinSupport.swim() != null
                || dev.brms.eris.mc1211.platform.MobMovementMixinSupport.pose() != null) {
            helper.fail("a plugin listens: the measurement needs none");
        }
        ServerPlayer player = player(helper);
        var zombie =
                helper.spawnWithNoFreeWill(
                        net.minecraft.world.entity.EntityType.ZOMBIE,
                        new net.minecraft.core.BlockPos(1, 2, 1));
        try {
            var entity = net.minecraft.world.entity.Entity.class;
            var updated = merged(net.minecraft.world.entity.LivingEntity.class, "eris$updated");
            var landed = merged(net.minecraft.world.entity.LivingEntity.class, "eris$landed");
            var flying = merged(net.minecraft.world.entity.player.Player.class, "eris$flying");
            var swim = merged(entity, "eris$swim");
            var pose = merged(entity, "eris$pose");
            net.minecraft.world.entity.LivingEntity living = zombie;
            net.minecraft.world.entity.Entity any = zombie;
            net.minecraft.world.entity.player.Player looking = player;
            var data = zombie.getEntityData();
            @SuppressWarnings("rawtypes")
            net.minecraft.network.syncher.EntityDataAccessor key = null;
            Object standing = zombie.getPose();
            java.util.Map<String, HookCall> calls = new java.util.LinkedHashMap<>();
            calls.put(
                    "glide update",
                    () ->
                            intSink =
                                    (boolean) updated.invokeExact(living, living, 7, false)
                                            ? 1
                                            : 0);
            calls.put(
                    "glide land",
                    () -> intSink = (boolean) landed.invokeExact(living, living, 7, false) ? 1 : 0);
            calls.put(
                    "glide fly",
                    () ->
                            intSink =
                                    (boolean) flying.invokeExact(looking, looking, 7, false)
                                            ? 1
                                            : 0);
            calls.put(
                    "swim", () -> intSink = (boolean) swim.invokeExact(any, any, 4, false) ? 1 : 0);
            calls.put(
                    "pose",
                    () -> intSink = (boolean) pose.invokeExact(any, data, key, standing) ? 1 : 0);
            java.util.List<String> failures = new java.util.ArrayList<>();
            // The switches on, as with a plugin that listens: this server has no plugin runtime.
            // Nothing changes in these calls, so the handler may never be reached.
            var support = dev.brms.eris.mc1211.platform.MobMovementMixinSupport.class;
            var type = dev.brms.eris.mc1211.platform.MobMovementMixinSupport.Handler.class;
            var reached =
                    (dev.brms.eris.mc1211.platform.MobMovementMixinSupport.Handler)
                            java.lang.reflect.Proxy.newProxyInstance(
                                    support.getClassLoader(),
                                    new Class<?>[] {type},
                                    (proxy, method, arguments) -> {
                                        throw new AssertionError("asked without a change");
                                    });
            for (boolean listening : new boolean[] {false, true}) {
                if (listening) {
                    dev.brms.eris.mc1211.platform.MobMovementMixinSupport.set(
                            reached, reached, reached, null, null, null, null, null);
                }
                try {
                    for (var entry : calls.entrySet()) {
                        long bytes = smallestRound(entry.getValue());
                        System.out.println(
                                "ERIS-ALLOC movement "
                                        + entry.getKey()
                                        + (listening ? " listening" : " idle")
                                        + " bytes="
                                        + bytes
                                        + "/"
                                        + PER_CALL_SAMPLES);
                        if (bytes != 0) {
                            failures.add(entry.getKey() + " allocates " + bytes + " B");
                        }
                    }
                } finally {
                    dev.brms.eris.mc1211.platform.MobMovementMixinSupport.set(
                            null, null, null, null, null, null, null, null);
                }
            }
            if (!failures.isEmpty()) {
                helper.fail(String.join("; ", failures));
            }
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
            zombie.discard();
        }
        helper.succeed();
    }

    /** ADR-071 track E1: sitting is set every tick by the cat goals. */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void animalHooksAllocateNothingWithoutPlugins(GameTestHelper helper)
            throws Throwable {
        if (dev.brms.eris.mc1211.platform.AnimalMixinSupport.sit() != null
                || dev.brms.eris.mc1211.platform.AnimalMixinSupport.love() != null) {
            helper.fail("a plugin listens: the measurement needs none");
        }
        ServerPlayer player = player(helper);
        var wolf = helper.spawn(net.minecraft.world.entity.EntityType.WOLF, new BlockPos(2, 2, 2));
        var fox = helper.spawn(net.minecraft.world.entity.EntityType.FOX, new BlockPos(2, 2, 2));
        var panda =
                helper.spawn(net.minecraft.world.entity.EntityType.PANDA, new BlockPos(2, 2, 2));
        var horse =
                helper.spawn(net.minecraft.world.entity.EntityType.HORSE, new BlockPos(2, 2, 2));
        try {
            var stick =
                    new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STICK);
            java.util.Map<String, HookCall> calls = new java.util.LinkedHashMap<>();
            calls.put("tameableSit", () -> wolf.setInSittingPose(false));
            calls.put("foxSit", () -> fox.setSitting(false));
            calls.put("pandaSit", () -> panda.sit(false));
            calls.put("horseFed", () -> booleanSink = horse.fedFood(player, stick) == null);
            java.util.List<String> failures = new java.util.ArrayList<>();
            for (var entry : calls.entrySet()) {
                long idle = smallestRound(entry.getValue());
                System.out.println(
                        "ERIS-ALLOC animals "
                                + entry.getKey()
                                + " idle bytes="
                                + idle
                                + "/"
                                + PER_CALL_SAMPLES);
                if (idle != 0) {
                    failures.add(entry.getKey() + " allocates " + idle + " B with no plugin");
                }
            }
            if (!failures.isEmpty()) {
                helper.fail(String.join("; ", failures));
            }
        } finally {
            wolf.discard();
            fox.discard();
            panda.discard();
            horse.discard();
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /** ADR-071 track I3: the arrow lookup and the arrow count are passed through untouched. */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void shotHooksAllocateNothingWithoutPlugins(GameTestHelper helper)
            throws Throwable {
        if (dev.brms.eris.mc1211.platform.ShotMixinSupport.ready() != null
                || dev.brms.eris.mc1211.platform.ShotMixinSupport.arrows() != null) {
            helper.fail("a plugin listens: the measurement needs none");
        }
        ServerPlayer player = player(helper);
        try {
            var count = merged(net.minecraft.world.entity.LivingEntity.class, "eris$count");
            var held = merged(net.minecraft.world.entity.player.Player.class, "eris$held");
            var answer = merged(net.minecraft.world.entity.player.Player.class, "eris$answer");
            net.minecraft.world.entity.LivingEntity living = player;
            net.minecraft.world.entity.player.Player looking = player;
            var bow = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BOW);
            java.util.function.Predicate<net.minecraft.world.item.ItemStack> any = stack -> true;
            java.util.Map<String, HookCall> calls = new java.util.LinkedHashMap<>();
            calls.put("arrowCount", () -> intSink = (int) count.invokeExact(living, 3));
            calls.put(
                    "heldArrow",
                    () -> {
                        java.util.function.Predicate<net.minecraft.world.item.ItemStack> same =
                                (java.util.function.Predicate<net.minecraft.world.item.ItemStack>)
                                        held.invoke(looking, any, bow);
                        intSink = same == any ? 1 : 0;
                    });
            var starting = merged(net.minecraft.world.entity.player.Player.class, "eris$starting");
            calls.put(
                    "lookupStart",
                    () -> {
                        var same =
                                (net.minecraft.world.item.ItemStack) starting.invoke(looking, bow);
                        intSink = same == bow ? 1 : 0;
                    });
            var item = merged(net.minecraft.world.entity.player.Player.class, "eris$item");
            calls.put(
                    "weaponItem",
                    () -> {
                        var same =
                                (net.minecraft.world.item.Item)
                                        item.invoke(
                                                looking, net.minecraft.world.item.Items.BOW, bow);
                        intSink = same == net.minecraft.world.item.Items.BOW ? 1 : 0;
                    });
            calls.put(
                    "arrowAnswer",
                    () -> {
                        net.minecraft.world.item.ItemStack same =
                                (net.minecraft.world.item.ItemStack)
                                        answer.invoke(looking, bow, bow);
                        intSink = same == bow ? 1 : 0;
                    });
            java.util.List<String> failures = new java.util.ArrayList<>();
            for (var entry : calls.entrySet()) {
                long idle = smallestRound(entry.getValue());
                System.out.println(
                        "ERIS-ALLOC shots "
                                + entry.getKey()
                                + " idle bytes="
                                + idle
                                + "/"
                                + PER_CALL_SAMPLES);
                if (idle != 0) {
                    failures.add(entry.getKey() + " allocates " + idle + " B with no plugin");
                }
            }
            if (!failures.isEmpty()) {
                helper.fail(String.join("; ", failures));
            }
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /**
     * ADR-071 track I4: the drop condition runs for every item an entity drops outside its death.
     * The other hooks of the track run only on a player's use.
     */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void entityDropHookAllocatesNothingWithoutPlugins(GameTestHelper helper)
            throws Throwable {
        if (dev.brms.eris.mc1211.platform.ItemUseMixinSupport.drop() != null) {
            helper.fail("a plugin listens: the measurement needs none");
        }
        var drop = merged(net.minecraft.world.entity.Entity.class, "eris$entityDrop");
        net.minecraft.world.level.Level level = helper.getLevel();
        net.minecraft.world.entity.Entity item =
                new net.minecraft.world.entity.item.ItemEntity(
                        level,
                        0,
                        0,
                        0,
                        new net.minecraft.world.item.ItemStack(
                                net.minecraft.world.item.Items.WHEAT));
        net.minecraft.world.entity.Entity dropper = item;
        long idle =
                smallestRound(
                        () -> intSink = (boolean) drop.invokeExact(dropper, level, item) ? 1 : 0);
        System.out.println("ERIS-ALLOC entity drop idle bytes=" + idle + "/" + PER_CALL_SAMPLES);
        if (idle != 0) {
            helper.fail("the drop condition allocates " + idle + " B with no plugin");
        }
        helper.succeed();
    }

    /** A subscriber that never cancels, for the active-hook measurements. */
    private static final dev.brms.eris.mc1211.platform.TrackerMixinSupport.Handler NO_HIDE =
            (viewer, entity) -> false;

    private static final dev.brms.eris.mc1211.platform.InventoryMixinSupport.Handler NO_CANCEL =
            new dev.brms.eris.mc1211.platform.InventoryMixinSupport.Handler() {
                @Override
                public boolean click(
                        ServerPlayer player,
                        net.minecraft.world.inventory.AbstractContainerMenu menu,
                        int slot,
                        int button,
                        ClickType type) {
                    return false;
                }

                @Override
                public boolean held(ServerPlayer player, int next) {
                    return false;
                }

                @Override
                public boolean drag(
                        ServerPlayer player,
                        net.minecraft.world.inventory.AbstractContainerMenu menu,
                        java.util.List<net.minecraft.world.inventory.Slot> slots,
                        int dragType) {
                    return false;
                }

                @Override
                public boolean creative(
                        ServerPlayer player, int slot, net.minecraft.world.item.ItemStack stack) {
                    return false;
                }
            };

    /**
     * The click with a subscriber that cancels nothing: the slow path runs on every call, and the
     * {@code CallbackInfo} must not escape into it (it did before the slow path returned a boolean:
     * +24 B per call). The same budget as without a subscriber.
     */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void containerClickWithIdleSubscriberAddsNoAllocation(GameTestHelper helper) {
        Runnable restore = suspendPlugins();
        dev.brms.eris.mc1211.platform.InventoryMixinSupport.handler(NO_CANCEL);
        ServerPlayer player = player(helper);
        try {
            Runnable call = () -> player.containerMenu.clicked(0, 0, ClickType.PICKUP, player);
            long bytes = bytesPerCall(call);
            System.out.println("ERIS-ALLOC clicked(subscriber) bytes/call=" + bytes);
            System.out.println("ERIS-ALLOC-CALL clicked(subscriber) " + describe(perCall(call)));
            if (bytes > CLICK_BUDGET_BYTES) {
                helper.fail(
                        "clicked with a subscriber allocates "
                                + bytes
                                + " B/call, budget "
                                + CLICK_BUDGET_BYTES);
            }
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
            restore.run();
        }
        helper.succeed();
    }

    /**
     * {@code updatePlayer} with a handler that hides nobody: vanilla is 416 B/call; the budget
     * allows less than one {@code CallbackInfo} on top.
     */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void trackerUpdateWithIdleSubscriberAddsNoAllocation(GameTestHelper helper)
            throws ReflectiveOperationException {
        Runnable restore = suspendPlugins();
        dev.brms.eris.mc1211.platform.TrackerMixinSupport.handler(NO_HIDE);
        ServerPlayer viewer = player(helper);
        ServerPlayer other = player(helper);
        try {
            net.minecraft.server.level.ChunkMap map = helper.getLevel().getChunkSource().chunkMap;
            java.lang.reflect.Field field =
                    net.minecraft.server.level.ChunkMap.class.getDeclaredField("entityMap");
            field.setAccessible(true);
            @SuppressWarnings("unchecked")
            it.unimi.dsi.fastutil.ints.Int2ObjectMap<Object> tracked =
                    (it.unimi.dsi.fastutil.ints.Int2ObjectMap<Object>) field.get(map);
            Object entry = tracked.get(other.getId());
            if (entry == null) {
                helper.fail("no tracker entry for the second player");
                return;
            }
            java.lang.reflect.Method update =
                    entry.getClass().getDeclaredMethod("updatePlayer", ServerPlayer.class);
            update.setAccessible(true);
            java.lang.invoke.MethodHandle handle =
                    java.lang.invoke.MethodHandles.lookup().unreflect(update);
            Runnable call =
                    () -> {
                        try {
                            handle.invoke(entry, viewer);
                        } catch (Throwable t) {
                            throw new IllegalStateException(t);
                        }
                    };
            long bytes = bytesPerCall(call);
            System.out.println("ERIS-ALLOC updatePlayer(subscriber) bytes/call=" + bytes);
            System.out.println(
                    "ERIS-ALLOC-CALL updatePlayer(subscriber) " + describe(perCall(call)));
            if (bytes > UPDATE_PLAYER_BUDGET_BYTES) {
                helper.fail(
                        "updatePlayer with a subscriber allocates "
                                + bytes
                                + " B/call, budget "
                                + UPDATE_PLAYER_BUDGET_BYTES);
            }
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(other);
            helper.getLevel().getServer().getPlayerList().remove(viewer);
            restore.run();
        }
        helper.succeed();
    }

    /**
     * ADR-070 track K: the two chunk lookups that carry an Eris injection allocate nothing without
     * plugins, for a chunk that is there and for one that is not.
     */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void chunkLookupsAllocateNothingWithoutPlugins(GameTestHelper helper) {
        if (dev.brms.eris.mc1211.platform.ChunkMixinSupport.handler() != null) {
            helper.fail("a plugin listens: the measurement needs none");
        }
        var cache = helper.getLevel().getChunkSource();
        var here = new net.minecraft.world.level.ChunkPos(helper.absolutePos(BlockPos.ZERO));
        long bytes =
                bytesPerCall(() -> {
                    booleanSink = cache.hasChunk(here.x, here.z);
                    booleanSink = cache.hasChunk(here.x + 9_000, here.z);
                    sink = cache.getChunkNow(here.x + 9_000, here.z);
                });
        System.out.println("ERIS-ALLOC chunk lookups: " + bytes + " B/call");
        if (bytes != 0) {
            helper.fail("chunk lookups allocate " + bytes + " B/call without plugins");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eris_alloc")
    public static void standingInAPortalAllocatesNothingWithoutPlugins(GameTestHelper helper) {
        if (dev.brms.eris.mc1211.platform.PortalMixinSupport.entering() != null) {
            helper.fail("a plugin listens: the measurement needs none");
        }
        var level = helper.getLevel();
        var pig = helper.spawn(net.minecraft.world.entity.EntityType.PIG, 2, 2, 2);
        var at = pig.blockPosition();
        var portal = net.minecraft.world.level.block.Blocks.NETHER_PORTAL.defaultBlockState();
        long bytes = bytesPerCall(() -> portal.entityInside(level, at, pig));
        pig.discard();
        System.out.println("ERIS-ALLOC nether portal entityInside: " + bytes + " B/call");
        if (bytes != 0) {
            helper.fail("standing in a portal allocates " + bytes + " B/call without plugins");
        }
        helper.succeed();
    }

    /**
     * ADR-071 track A1: the packet handlers a client hits every tick. Without a listener the
     * handlers must allocate what they did before; with one that does nothing, the payload.
     */
    private static final dev.brms.eris.mc1211.platform.InputMixinSupport.Toggles NO_TOGGLES =
            new dev.brms.eris.mc1211.platform.InputMixinSupport.Toggles() {
                @Override
                public boolean command(
                        ServerPlayer player,
                        net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket.Action
                                action) {
                    return false;
                }

                @Override
                public boolean riderSneak(ServerPlayer player, boolean sneaking) {
                    return false;
                }

                @Override
                public boolean flight(ServerPlayer player, boolean flying) {
                    return false;
                }
            };

    @GameTest(template = "empty", batch = "eris_alloc")
    public static void inputPacketsAllocateNothingWithoutPlugins(GameTestHelper helper) {
        Runnable restore = suspendPlugins();
        ServerPlayer player = player(helper);
        var boat = net.minecraft.world.entity.EntityType.BOAT.create(helper.getLevel());
        try {
            boat.moveTo(player.getX(), player.getY(), player.getZ());
            helper.getLevel().addFreshEntity(boat);
            player.startRiding(boat, true);
            var input =
                    new net.minecraft.network.protocol.game.ServerboundPlayerInputPacket(
                            0, 0, false, false);
            var release =
                    new net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket(
                            player,
                            net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket
                                    .Action.RELEASE_SHIFT_KEY);
            var swing =
                    new net.minecraft.network.protocol.game.ServerboundSwingPacket(
                            net.minecraft.world.InteractionHand.MAIN_HAND);
            long inputIdle = bytesPerCall(() -> player.connection.handlePlayerInput(input));
            long commandIdle = bytesPerCall(() -> player.connection.handlePlayerCommand(release));
            long swingIdle = bytesPerCall(() -> player.connection.handleAnimate(swing));
            long commandHeard;
            long swingHeard;
            // This server has no plugin bridge: the Mixins' own cost with a handler installed. The
            // payloads are measured by InputGameTests.
            dev.brms.eris.mc1211.platform.InputMixinSupport.toggles(NO_TOGGLES);
            dev.brms.eris.mc1211.platform.InputMixinSupport.swings((swinger, hand) -> false);
            try {
                commandHeard = bytesPerCall(() -> player.connection.handlePlayerCommand(release));
                swingHeard = bytesPerCall(() -> player.connection.handleAnimate(swing));
            } finally {
                dev.brms.eris.mc1211.platform.InputMixinSupport.toggles(null);
                dev.brms.eris.mc1211.platform.InputMixinSupport.swings(null);
            }
            System.out.println(
                    "ERIS-ALLOC input idle: handlePlayerInput="
                            + inputIdle
                            + " handlePlayerCommand="
                            + commandIdle
                            + " handleAnimate="
                            + swingIdle
                            + "; with a handler: handlePlayerCommand="
                            + commandHeard
                            + " handleAnimate="
                            + swingHeard);
            if (inputIdle != 0 || commandIdle != 0 || swingIdle != 0) {
                helper.fail("An input packet allocated without plugins");
            }
        } finally {
            player.stopRiding();
            boat.discard();
            helper.getLevel().getServer().getPlayerList().remove(player);
            restore.run();
        }
        helper.succeed();
    }

    private static void requireBudget(GameTestHelper helper, String name, long bytes, long budget) {
        System.out.println("ERIS-ALLOC " + name + " bytes/call=" + bytes);
        if (bytes > budget) {
            helper.fail(name + " allocates " + bytes + " B/call, budget " + budget);
        }
    }

    private static void requireNoVerdict(GameTestHelper helper) {
        if (FinalVerdicts.pending != 0) {
            FinalVerdicts.reset();
        }
        if (PluginService.bridge() != null
                && (PluginService.bridge().blocks().gameplay().damage().hasSubscribers()
                        || PluginService.bridge().inventoryHooks().pickup().hasSubscribers()
                        || PluginService.bridge()
                                .blocks()
                                .gameplay()
                                .interact()
                                .hasSubscribers())) {
            helper.fail("a plugin listens: the measurement needs none");
        }
    }

    @GameTest(template = "empty", batch = "eris_alloc")
    public static void damageHookAddsNoAllocationWithoutPlugins(GameTestHelper helper) {
        requireNoVerdict(helper);
        var pig = helper.spawn(net.minecraft.world.entity.EntityType.PIG, 2, 2, 2);
        var source = helper.getLevel().damageSources().generic();
        var container =
                new net.neoforged.neoforge.common.damagesource.DamageContainer(source, 1.0F);
        requireBudget(
                helper,
                "onEntityIncomingDamage",
                bytesPerCall(() ->
                        net.neoforged.neoforge.common.CommonHooks.onEntityIncomingDamage(
                                pig, container)),
                DAMAGE_BUDGET_BYTES);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eris_alloc")
    public static void pickupHookAddsNoAllocationWithoutPlugins(GameTestHelper helper) {
        requireNoVerdict(helper);
        ServerPlayer player = player(helper);
        try {
            var item =
                    new net.minecraft.world.entity.item.ItemEntity(
                            helper.getLevel(),
                            player.getX(),
                            player.getY(),
                            player.getZ(),
                            new net.minecraft.world.item.ItemStack(
                                    net.minecraft.world.item.Items.APPLE));
            requireBudget(
                    helper,
                    "fireItemPickupPre",
                    bytesPerCall(() ->
                            net.neoforged.neoforge.event.EventHooks.fireItemPickupPre(
                                    item, player)),
                    PICKUP_BUDGET_BYTES);
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eris_alloc")
    public static void rightClickItemHookAddsNoAllocationWithoutPlugins(GameTestHelper helper) {
        requireNoVerdict(helper);
        ServerPlayer player = player(helper);
        try {
            requireBudget(
                    helper,
                    "onItemRightClick",
                    bytesPerCall(() ->
                            net.neoforged.neoforge.common.CommonHooks.onItemRightClick(
                                    player, net.minecraft.world.InteractionHand.MAIN_HAND)),
                    RIGHT_CLICK_ITEM_BUDGET_BYTES);
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /**
     * ADR-067: the hooks of {@code LevelDestroyBlockMixin} as merged into {@code Level} allocate 0
     * B when no plugin listens, measured on the merged methods; the control, a handler that
     * allocates one object, reads through the same path.
     */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void destroyBlockHooksAllocateNothingWithoutPlugins(GameTestHelper helper)
            throws Throwable {
        Runnable restore = suspendPlugins();
        var previous = dev.brms.eris.mc1211.platform.BlockDestroyMixinSupport.handler();
        dev.brms.eris.mc1211.platform.BlockDestroyMixinSupport.handler(null);
        try {
            net.minecraft.world.level.Level level = helper.getLevel();
            net.minecraft.core.BlockPos pos =
                    helper.absolutePos(new net.minecraft.core.BlockPos(2, 3, 2));
            var stone = net.minecraft.world.level.block.Blocks.STONE.defaultBlockState();
            var ask = merged(net.minecraft.world.level.Level.class, "eris$ask");
            var block = merged(net.minecraft.world.level.Level.class, "eris$effectBlock");
            var id = merged(net.minecraft.world.level.Level.class, "eris$effectId");
            var play = merged(net.minecraft.world.level.Level.class, "eris$playEffect");
            var drop = merged(net.minecraft.world.level.Level.class, "eris$drop");
            var done = merged(net.minecraft.world.level.Level.class, "eris$done");
            HookCall all =
                    () -> {
                        boolean air =
                                (boolean)
                                        ask.invoke(
                                                level,
                                                false,
                                                pos,
                                                true,
                                                (net.minecraft.world.entity.Entity) null,
                                                stone);
                        var same =
                                (net.minecraft.world.level.block.Block)
                                        block.invoke(level, stone.getBlock(), pos);
                        int seven = (int) id.invoke(level, 7, pos);
                        boolean played = (boolean) play.invoke(level, level, 2001, pos, 7);
                        boolean dropped = (boolean) drop.invoke(level, true, pos);
                        boolean destroyed =
                                (boolean)
                                        done.invoke(
                                                level,
                                                true,
                                                pos,
                                                true,
                                                (net.minecraft.world.entity.Entity) null,
                                                512);
                        if (air
                                || same != stone.getBlock()
                                || seven != 7
                                || !played
                                || !dropped
                                || !destroyed) {
                            throw new IllegalStateException("a hook changed a value");
                        }
                    };
            long own = smallestRound(all);
            System.out.println(
                    "ERIS-ALLOC destroyBlock level hooks bytes=" + own + "/" + PER_CALL_SAMPLES);
            if (own != 0) {
                helper.fail("the Level#destroyBlock hooks allocate " + own + " B with no plugin");
            }
            dev.brms.eris.mc1211.platform.BlockDestroyMixinSupport.handler(
                    (serverLevel, at, state, willDrop, entity) -> {
                        sink = new Object();
                        return false;
                    });
            long control = smallestRound(all);
            if (control < 16L * PER_CALL_SAMPLES) {
                helper.fail("the control saw only " + control + " B");
            }
        } finally {
            dev.brms.eris.mc1211.platform.BlockDestroyMixinSupport.handler(previous);
            restore.run();
        }
        helper.succeed();
    }

    /**
     * The {@code destroyBlock} return hook of {@code ServerPlayerGameModeDestroyMixin} as Mixin
     * merged it into {@code ServerPlayerGameMode}, or null when the run leaves the Mixin out. The
     * exact signature is part of the assertion: the merged method receives the returned boolean and
     * the position and nothing else, so the call site builds no {@code Operation} or {@code
     * CallbackInfo} for it. Any other injector changes the signature and fails here.
     */
    private static java.lang.invoke.MethodHandle destroyHook() throws ReflectiveOperationException {
        if (System.getProperty("eris.test.skipMixins", "")
                .contains("ServerPlayerGameModeDestroyMixin")) {
            return null;
        }
        java.util.List<java.lang.reflect.Method> found =
                java.util.Arrays.stream(
                                net.minecraft.server.level.ServerPlayerGameMode.class
                                        .getDeclaredMethods())
                        .filter(method -> method.getName().endsWith("eris$destroyBlock"))
                        .toList();
        if (found.size() != 1) {
            throw new IllegalStateException("expected one merged destroyBlock hook: " + found);
        }
        java.lang.reflect.Method method = found.get(0);
        if (method.getReturnType() != boolean.class
                || !java.util.Arrays.equals(
                        method.getParameterTypes(),
                        new Class<?>[] {boolean.class, net.minecraft.core.BlockPos.class})) {
            throw new IllegalStateException("the destroyBlock hook changed its form: " + method);
        }
        method.setAccessible(true);
        return java.lang.invoke.MethodHandles.lookup().unreflect(method);
    }

    /**
     * The bytes this thread allocates over {@link #PER_CALL_SAMPLES} calls of the hook alone,
     * smallest of {@link #ROUNDS} rounds. {@code invokeExact} neither boxes nor builds an argument
     * array, so the harness adds nothing: a hook that allocates nothing reads exactly 0.
     */
    private static long hookBytes(
            java.lang.invoke.MethodHandle hook,
            net.minecraft.server.level.ServerPlayerGameMode gameMode,
            net.minecraft.core.BlockPos pos)
            throws Throwable {
        com.sun.management.ThreadMXBean bean =
                (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        boolean returned = true;
        for (int i = 0; i < WARM_UP; i++) {
            returned &= (boolean) hook.invokeExact(gameMode, true, pos);
        }
        long best = Long.MAX_VALUE;
        for (int round = 0; round < ROUNDS; round++) {
            long before = bean.getCurrentThreadAllocatedBytes();
            for (int i = 0; i < PER_CALL_SAMPLES; i++) {
                returned &= (boolean) hook.invokeExact(gameMode, true, pos);
            }
            best = Math.min(best, bean.getCurrentThreadAllocatedBytes() - before);
        }
        if (!returned) {
            throw new IllegalStateException("the hook changed the returned value");
        }
        return best;
    }

    /**
     * ADR-031 Amendment B: the {@code destroyBlock} return hook. With no plugin the hook alone must
     * allocate 0 B, measured on the merged method, and the control (a handler that allocates one 16
     * B object) must read 16 B per call through the same path. The whole call is only held under a
     * loose ceiling, because the game's own allocation varies between JVMs (see {@link
     * #DESTROY_BLOCK_CEILING_BYTES}). {@code
     * -Peris.gametest.skipMixins=ServerPlayerGameModeDestroyMixin} is the comparison run.
     */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void blockBreakHookAllocatesNothingWithoutPlugins(GameTestHelper helper)
            throws Throwable {
        Runnable restore = suspendPlugins();
        ServerPlayer player = player(helper);
        try {
            player.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            net.minecraft.core.BlockPos pos =
                    helper.absolutePos(new net.minecraft.core.BlockPos(2, 3, 2));
            var dirt = net.minecraft.world.level.block.Blocks.DIRT.defaultBlockState();
            Runnable call =
                    () -> {
                        helper.getLevel().setBlock(pos, dirt, 2);
                        player.gameMode.destroyBlock(pos);
                    };
            long whole = bytesPerCall(call);
            System.out.println("ERIS-ALLOC destroyBlock bytes/call=" + whole);
            System.out.println("ERIS-ALLOC-CALL destroyBlock " + describe(perCall(call)));
            java.lang.invoke.MethodHandle hook = destroyHook();
            if (hook != null) {
                long own = hookBytes(hook, player.gameMode, pos);
                System.out.println(
                        "ERIS-ALLOC destroyBlock hook bytes=" + own + "/" + PER_CALL_SAMPLES);
                if (own != 0) {
                    helper.fail(
                            "the destroyBlock hook allocates "
                                    + own
                                    + " B in "
                                    + PER_CALL_SAMPLES
                                    + " calls with no plugin");
                }
                // Control: the same measurement must see one 16 B object per call.
                dev.brms.eris.mc1211.platform.BlockDropMixinSupport.handler(
                        (blockPos, broken) -> sink = new Object());
                long control = hookBytes(hook, player.gameMode, pos) / PER_CALL_SAMPLES;
                System.out.println("ERIS-ALLOC destroyBlock hook control bytes/call=" + control);
                if (control != 16) {
                    helper.fail("the control handler reads " + control + " B/call, not 16");
                }
            }
            // Last, so that a high reading of the game's own call never hides the exact gate.
            if (whole > DESTROY_BLOCK_CEILING_BYTES) {
                helper.fail(
                        "destroyBlock allocates "
                                + whole
                                + " B/call, ceiling "
                                + DESTROY_BLOCK_CEILING_BYTES);
            }
        } finally {
            dev.brms.eris.mc1211.platform.BlockDropMixinSupport.handler(null);
            helper.getLevel().getServer().getPlayerList().remove(player);
            restore.run();
        }
        helper.succeed();
    }

    /** One call of a merged hook, kept exact so that the harness boxes and allocates nothing. */
    private interface HookCall {
        void run() throws Throwable;
    }

    private static java.lang.invoke.MethodHandle merged(Class<?> target, String name)
            throws ReflectiveOperationException {
        var found =
                java.util.Arrays.stream(target.getDeclaredMethods())
                        .filter(method -> method.getName().endsWith(name))
                        .toList();
        if (found.size() != 1) {
            throw new IllegalStateException("expected one merged " + name + ": " + found);
        }
        found.get(0).setAccessible(true);
        return java.lang.invoke.MethodHandles.lookup().unreflect(found.get(0));
    }

    private static long smallestRound(HookCall call) throws Throwable {
        com.sun.management.ThreadMXBean bean =
                (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        for (int i = 0; i < WARM_UP; i++) {
            call.run();
        }
        long best = Long.MAX_VALUE;
        for (int round = 0; round < ROUNDS; round++) {
            long before = bean.getCurrentThreadAllocatedBytes();
            for (int i = 0; i < PER_CALL_SAMPLES; i++) {
                call.run();
            }
            best = Math.min(best, bean.getCurrentThreadAllocatedBytes() - before);
        }
        return best;
    }

    private static volatile int intSink;

    private static volatile net.minecraft.world.InteractionResult placement;

    private static volatile net.minecraft.core.Direction face;

    /**
     * ADR-039 section 9: every fire hook, measured on the merged method alone (ADR-031 B.5), with
     * no plugin allocates 0 B. The control installs a handler that allocates one 16 B object, which
     * must be seen through every hook. Run also with C1 only ({@code
     * -Peris.gametest.jvmArgs=-XX:TieredStopAtLevel=1}).
     */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void fireHooksAllocateNothingWithoutPlugins(GameTestHelper helper)
            throws Throwable {
        Runnable restore = suspendPlugins();
        ServerPlayer player = player(helper);
        try {
            var level = helper.getLevel();
            var pos = helper.absolutePos(new net.minecraft.core.BlockPos(2, 3, 2));
            var other = pos.east();
            var fire = net.minecraft.world.level.block.Blocks.FIRE.defaultBlockState();
            var face = net.minecraft.core.Direction.WEST;
            var fireBlock =
                    (net.minecraft.world.level.block.FireBlock)
                            net.minecraft.world.level.block.Blocks.FIRE;
            var ball =
                    new net.minecraft.world.entity.projectile.SmallFireball(
                            level, 0, 0, 0, net.minecraft.world.phys.Vec3.ZERO);
            var bolt = net.minecraft.world.entity.EntityType.LIGHTNING_BOLT.create(level);
            var explosion =
                    new net.minecraft.world.level.Explosion(
                            level,
                            null,
                            0,
                            0,
                            0,
                            1.0f,
                            true,
                            net.minecraft.world.level.Explosion.BlockInteraction.KEEP);
            var flint =
                    (net.minecraft.world.item.FlintAndSteelItem)
                            net.minecraft.world.item.Items.FLINT_AND_STEEL;
            var charge =
                    (net.minecraft.world.item.FireChargeItem)
                            net.minecraft.world.item.Items.FIRE_CHARGE;
            var context =
                    new net.minecraft.world.item.context.UseOnContext(
                            player,
                            net.minecraft.world.InteractionHand.MAIN_HAND,
                            new net.minecraft.world.phys.BlockHitResult(
                                    net.minecraft.world.phys.Vec3.atCenterOf(pos),
                                    net.minecraft.core.Direction.UP,
                                    pos,
                                    false));

            var spread = merged(net.minecraft.world.level.block.FireBlock.class, "eris$spread");
            var burn = merged(net.minecraft.world.level.block.FireBlock.class, "eris$burn");
            var fireball =
                    merged(
                            net.minecraft.world.entity.projectile.SmallFireball.class,
                            "eris$ignite");
            var strike = merged(net.minecraft.world.entity.LightningBolt.class, "eris$strike");
            var around = merged(net.minecraft.world.entity.LightningBolt.class, "eris$around");
            var blast = merged(net.minecraft.world.level.Explosion.class, "eris$ignite");
            var light = merged(net.minecraft.world.item.FlintAndSteelItem.class, "eris$ignite");
            var fireCharge = merged(net.minecraft.world.item.FireChargeItem.class, "eris$ignite");

            java.util.Map<String, HookCall> calls = new java.util.LinkedHashMap<>();
            calls.put(
                    "spread",
                    () -> {
                        intSink =
                                (boolean) spread.invokeExact(fireBlock, level, pos, fire, 3, other)
                                        ? 1
                                        : 0;
                    });
            calls.put(
                    "burn",
                    () -> {
                        intSink =
                                (int)
                                        burn.invokeExact(
                                                fireBlock,
                                                0,
                                                (net.minecraft.world.level.Level) level,
                                                pos,
                                                face,
                                                20);
                    });
            calls.put(
                    "fireball",
                    () -> {
                        intSink = (boolean) fireball.invokeExact(ball, true, pos) ? 1 : 0;
                    });
            calls.put(
                    "lightning strike",
                    () -> {
                        intSink = (boolean) strike.invokeExact(bolt, true, pos) ? 1 : 0;
                    });
            calls.put(
                    "lightning around",
                    () -> {
                        intSink = (boolean) around.invokeExact(bolt, true, pos) ? 1 : 0;
                    });
            calls.put(
                    "explosion",
                    () -> {
                        intSink = (boolean) blast.invokeExact(explosion, true, pos) ? 1 : 0;
                    });
            calls.put(
                    "flint and steel",
                    () -> {
                        intSink = (boolean) light.invokeExact(flint, true, context) ? 1 : 0;
                    });
            calls.put(
                    "fire charge",
                    () -> {
                        intSink = (boolean) fireCharge.invokeExact(charge, true, context) ? 1 : 0;
                    });

            java.util.List<String> failures = new java.util.ArrayList<>();
            for (var entry : calls.entrySet()) {
                long idle = smallestRound(entry.getValue());
                System.out.println(
                        "ERIS-ALLOC fire "
                                + entry.getKey()
                                + " idle bytes="
                                + idle
                                + "/"
                                + PER_CALL_SAMPLES);
                if (idle != 0) {
                    failures.add(entry.getKey() + " allocates " + idle + " B with no plugin");
                }
            }
            var control = new AllocatingFireHandler();
            FireMixinSupport.set(control, control, control);
            for (var entry : calls.entrySet()) {
                long read = smallestRound(entry.getValue()) / PER_CALL_SAMPLES;
                System.out.println(
                        "ERIS-ALLOC fire " + entry.getKey() + " control bytes/call=" + read);
                // The lighter hooks also build the target position once the switch is on.
                boolean lighter =
                        entry.getKey().contains("fl") || entry.getKey().contains("charge");
                if (lighter ? read < 16 : read != 16) {
                    failures.add(entry.getKey() + " control reads " + read + " B/call");
                }
            }
            if (!failures.isEmpty()) {
                helper.fail(String.join("; ", failures));
            }
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
            restore.run();
        }
        helper.succeed();
    }

    /**
     * ADR-050: the weather wraps and the lightning cause notes, measured on the merged method
     * alone, with no plugin allocate 0 B. The control installs a weather handler that allocates one
     * 16 B object, which must be seen through all six wraps.
     */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void weatherAndLightningHooksAllocateNothingWithoutPlugins(GameTestHelper helper)
            throws Throwable {
        Runnable restore = suspendPlugins();
        var weatherBefore = dev.brms.eris.mc1211.platform.WeatherMixinSupport.handler();
        boolean lightningBefore = dev.brms.eris.mc1211.platform.LightningMixinSupport.active();
        dev.brms.eris.mc1211.platform.WeatherMixinSupport.set(null);
        dev.brms.eris.mc1211.platform.LightningMixinSupport.setActive(false);
        try {
            var level = helper.getLevel();
            var data = (net.minecraft.world.level.storage.ServerLevelData) level.getLevelData();
            var bolt = net.minecraft.world.entity.EntityType.LIGHTNING_BOLT.create(level);
            var type = net.minecraft.world.entity.EntityType.LIGHTNING_BOLT;
            var spawnType = net.minecraft.world.entity.MobSpawnType.TRIGGERED;
            var pos = helper.absolutePos(new net.minecraft.core.BlockPos(2, 3, 2));
            var trap =
                    new net.minecraft.world.entity.animal.horse.SkeletonTrapGoal(
                            net.minecraft.world.entity.EntityType.SKELETON_HORSE.create(level));
            var effect =
                    new net.minecraft.world.item.enchantment.effects.SummonEntityEffect(
                            net.minecraft.core.HolderSet.direct(
                                    net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE
                                            .wrapAsHolder(type)),
                            false);
            var used =
                    new net.minecraft.world.item.enchantment.EnchantedItemInUse(
                            new net.minecraft.world.item.ItemStack(
                                    net.minecraft.world.item.Items.TRIDENT),
                            null,
                            null,
                            item -> {});

            java.util.Map<String, HookCall> calls = new java.util.LinkedHashMap<>();
            for (String name :
                    java.util.List.of(
                            "eris$naturalRain",
                            "eris$naturalThunder",
                            "eris$commandRain",
                            "eris$commandThunder",
                            "eris$sleepRain",
                            "eris$sleepThunder")) {
                var wrap = merged(net.minecraft.server.level.ServerLevel.class, name);
                calls.put(
                        name,
                        () -> {
                            intSink = (boolean) wrap.invokeExact(level, data, true) ? 1 : 0;
                        });
            }
            var tick = merged(net.minecraft.server.level.ServerLevel.class, "eris$cause");
            var trapped =
                    merged(
                            net.minecraft.world.entity.animal.horse.SkeletonTrapGoal.class,
                            "eris$cause");
            var summon = merged(net.minecraft.server.commands.SummonCommand.class, "eris$cause");
            var open =
                    merged(
                            net.minecraft.world.item.enchantment.effects.SummonEntityEffect.class,
                            "eris$open");
            var close =
                    merged(
                            net.minecraft.world.item.enchantment.effects.SummonEntityEffect.class,
                            "eris$close");
            calls.put(
                    "thunderstorm note",
                    () -> {
                        sink =
                                (net.minecraft.server.level.ServerLevel)
                                        tick.invokeExact(
                                                level,
                                                level,
                                                (net.minecraft.world.entity.Entity) bolt);
                    });
            calls.put(
                    "trap note",
                    () -> {
                        sink =
                                (net.minecraft.server.level.ServerLevel)
                                        trapped.invokeExact(
                                                trap,
                                                level,
                                                (net.minecraft.world.entity.Entity) bolt);
                    });
            calls.put(
                    "summon note",
                    () -> {
                        sink =
                                (net.minecraft.server.level.ServerLevel)
                                        summon.invokeExact(
                                                level, (net.minecraft.world.entity.Entity) bolt);
                    });
            calls.put(
                    "enchantment open",
                    () -> {
                        sink =
                                (net.minecraft.world.entity.EntityType<?>)
                                        open.invokeExact(
                                                effect,
                                                (net.minecraft.world.entity.EntityType<?>) type,
                                                level,
                                                pos,
                                                spawnType,
                                                used);
                    });
            calls.put(
                    "enchantment close",
                    () -> {
                        sink =
                                (net.minecraft.world.entity.Entity)
                                        close.invokeExact(
                                                effect, (net.minecraft.world.entity.Entity) bolt);
                    });

            java.util.List<String> failures = new java.util.ArrayList<>();
            for (var entry : calls.entrySet()) {
                long idle = smallestRound(entry.getValue());
                System.out.println(
                        "ERIS-ALLOC weather "
                                + entry.getKey()
                                + " idle bytes="
                                + idle
                                + "/"
                                + PER_CALL_SAMPLES);
                if (idle != 0) {
                    failures.add(entry.getKey() + " allocates " + idle + " B with no plugin");
                }
            }
            dev.brms.eris.mc1211.platform.WeatherMixinSupport.set(
                    (where, written, kind, state, cause) -> {
                        sink = new Object();
                        return true;
                    });
            for (var entry : calls.entrySet()) {
                if (!entry.getKey().startsWith("eris$")) {
                    continue;
                }
                long read = smallestRound(entry.getValue()) / PER_CALL_SAMPLES;
                System.out.println(
                        "ERIS-ALLOC weather " + entry.getKey() + " control bytes/call=" + read);
                if (read != 16) {
                    failures.add(entry.getKey() + " control reads " + read + " B/call");
                }
            }
            if (!failures.isEmpty()) {
                helper.fail(String.join("; ", failures));
            }
        } finally {
            dev.brms.eris.mc1211.platform.WeatherMixinSupport.set(weatherBefore);
            dev.brms.eris.mc1211.platform.LightningMixinSupport.setActive(lightningBefore);
            restore.run();
        }
        helper.succeed();
    }

    /**
     * ADR-070 track W: the one hook of the group that runs every tick, the end of the tick of a
     * world border, allocates nothing on a border that stands still.
     */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void borderTickAllocatesNothing(GameTestHelper helper) throws Throwable {
        var border = new net.minecraft.world.level.border.WorldBorder();
        long bytes = smallestRound(border::tick);
        System.out.println("ERIS-ALLOC border tick bytes=" + bytes + "/" + PER_CALL_SAMPLES);
        if (bytes != 0) {
            helper.fail("the border tick allocates " + bytes + " B");
        }
        helper.succeed();
    }

    /**
     * ADR-058: the scoreboard hooks, measured on the merged methods alone, with no private viewer
     * and no private criterion allocate 0 B. The control only shows that the measurement sees one
     * 16 B object per call; {@code ScoreboardGameTests} shows that the hooks reach their code.
     */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void scoreboardHooksAllocateNothingWithoutPlugins(GameTestHelper helper)
            throws Throwable {
        Runnable restore = suspendPlugins();
        try {
            var server = helper.getLevel().getServer();
            var board = server.getScoreboard();
            var player = player(helper);
            var players = server.getPlayerList();
            var packet =
                    new net.minecraft.network.protocol.game.ClientboundResetScorePacket("x", null);
            var holder = net.minecraft.world.scores.ScoreHolder.forNameOnly("x");
            var criteria = net.minecraft.world.scores.criteria.ObjectiveCriteria.DEATH_COUNT;
            java.util.List<net.minecraft.world.scores.Objective> objectives = java.util.List.of();
            java.util.function.Consumer<net.minecraft.world.scores.Objective> each = o -> {};
            java.util.function.Consumer<net.minecraft.world.scores.ScoreAccess> action = a -> {};
            var broadcast = merged(net.minecraft.server.ServerScoreboard.class, "eris$broadcast");
            var send = merged(net.minecraft.server.ServerScoreboard.class, "eris$send");
            var update =
                    merged(net.minecraft.world.scores.Scoreboard.class, "eris$privateCriteria");

            java.util.Map<String, HookCall> calls = new java.util.LinkedHashMap<>();
            calls.put(
                    "broadcast",
                    () ->
                            intSink =
                                    (boolean)
                                                    broadcast.invokeExact(
                                                            board,
                                                            players,
                                                            (net.minecraft.network.protocol.Packet<
                                                                            ?>)
                                                                    packet)
                                            ? 1
                                            : 0);
            calls.put(
                    "send",
                    () ->
                            intSink =
                                    (boolean)
                                                    send.invokeExact(
                                                            board,
                                                            player.connection,
                                                            (net.minecraft.network.protocol.Packet<
                                                                            ?>)
                                                                    packet)
                                            ? 1
                                            : 0);
            calls.put(
                    "criteria",
                    () ->
                            intSink =
                                    (boolean)
                                                    update.invokeExact(
                                                            (net.minecraft.world.scores.Scoreboard)
                                                                    board,
                                                            objectives,
                                                            each,
                                                            criteria,
                                                            holder,
                                                            action)
                                            ? 1
                                            : 0);

            java.util.List<String> failures = new java.util.ArrayList<>();
            if (dev.brms.eris.mc1211.platform.ScoreboardMixinSupport.viewing()) {
                failures.add("a private viewer is left over: the idle path is not measured");
            }
            if (dev.brms.eris.mc1211.platform.ScoreboardMixinSupport.counting()) {
                failures.add("a private criterion is left over: the idle path is not measured");
            }
            for (var entry : calls.entrySet()) {
                long idle = smallestRound(entry.getValue());
                System.out.println(
                        "ERIS-ALLOC scoreboard "
                                + entry.getKey()
                                + " idle bytes="
                                + idle
                                + "/"
                                + PER_CALL_SAMPLES);
                if (idle != 0) {
                    failures.add(entry.getKey() + " allocates " + idle + " B with no plugin");
                }
            }
            long control = smallestRound(() -> sink = new Object()) / PER_CALL_SAMPLES;
            if (control != 16) {
                failures.add("the control reads " + control + " B/call");
            }
            if (!failures.isEmpty()) {
                helper.fail(String.join("; ", failures));
            }
        } finally {
            restore.run();
        }
        helper.succeed();
    }

    /** The merged tame hook, named by a real call of its site (see {@link #placeHook}). */
    private static java.lang.invoke.MethodHandle tameHook(
            net.minecraft.world.entity.animal.Animal animal) throws ReflectiveOperationException {
        String[] name = {null};
        dev.brms.eris.mc1211.platform.EntityStateMixinSupport.set(
                null,
                (tamed, tamer) -> {
                    name[0] = frameEndingWith("eris$tame", name[0]);
                    return false;
                },
                null,
                null);
        net.neoforged.neoforge.event.EventHooks.onAnimalTame(animal, null);
        dev.brms.eris.mc1211.platform.EntityStateMixinSupport.set(null, null, null, null);
        return eventHook(
                name[0],
                java.lang.invoke.MethodType.methodType(
                        boolean.class,
                        boolean.class,
                        net.minecraft.world.entity.animal.Animal.class,
                        net.minecraft.world.entity.player.Player.class));
    }

    /**
     * The merged conversion timer hook. It asks no handler, so its name is read where it looks at
     * the level of the entity, which it does only while a conversion handler is installed.
     */
    private static java.lang.invoke.MethodHandle timerHook(net.minecraft.world.level.Level level)
            throws ReflectiveOperationException {
        String[] name = {null};
        var probe =
                new net.minecraft.world.entity.monster.Zombie(level) {
                    @Override
                    public net.minecraft.world.level.Level level() {
                        name[0] = frameEndingWith("eris$timer", name[0]);
                        return super.level();
                    }
                };
        dev.brms.eris.mc1211.platform.EntityStateMixinSupport.set(
                null,
                null,
                new dev.brms.eris.mc1211.platform.EntityStateMixinSupport.Conversion() {
                    @Override
                    public boolean allows(
                            net.minecraft.world.entity.Mob original,
                            net.minecraft.world.entity.Mob replacement) {
                        return true;
                    }

                    @Override
                    public boolean allowsZap(
                            net.minecraft.world.entity.LivingEntity original,
                            net.minecraft.world.entity.LivingEntity replacement,
                            net.minecraft.world.entity.LightningBolt strike) {
                        return true;
                    }
                },
                null);
        net.neoforged.neoforge.event.EventHooks.canLivingConvert(
                probe, net.minecraft.world.entity.EntityType.DROWNED, ticks -> {});
        dev.brms.eris.mc1211.platform.EntityStateMixinSupport.set(null, null, null, null);
        dev.brms.eris.mc1211.platform.EntityStateMixinSupport.clearNotes();
        return eventHook(
                name[0],
                java.lang.invoke.MethodType.methodType(
                        boolean.class,
                        boolean.class,
                        net.minecraft.world.entity.LivingEntity.class,
                        java.util.function.Consumer.class));
    }

    private static String frameEndingWith(String suffix, String otherwise) {
        return StackWalker.getInstance()
                .walk(frames ->
                        frames.map(StackWalker.StackFrame::getMethodName)
                                .filter(method -> method.endsWith(suffix))
                                .findFirst()
                                .orElse(otherwise));
    }

    /** A static merged method of {@code EventHooks}, which cannot be listed (a client type). */
    private static java.lang.invoke.MethodHandle eventHook(
            String name, java.lang.invoke.MethodType type) throws ReflectiveOperationException {
        if (name == null) {
            throw new IllegalStateException("the EventHooks hook did not run: " + type);
        }
        Class<?> events = net.neoforged.neoforge.event.EventHooks.class;
        return java.lang.invoke.MethodHandles.privateLookupIn(
                        events, java.lang.invoke.MethodHandles.lookup())
                .findStatic(events, name, type);
    }

    /**
     * ADR-050: the entity state hooks, measured on the merged method alone, with no plugin allocate
     * 0 B. The control installs handlers that allocate one 16 B object, which must be seen through
     * the five decisions.
     */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void entityStateHooksAllocateNothingWithoutPlugins(GameTestHelper helper)
            throws Throwable {
        Runnable restore = suspendPlugins();
        var combustBefore = dev.brms.eris.mc1211.platform.EntityStateMixinSupport.combust();
        var tameBefore = dev.brms.eris.mc1211.platform.EntityStateMixinSupport.tame();
        var conversionBefore = dev.brms.eris.mc1211.platform.EntityStateMixinSupport.conversion();
        var powerBefore = dev.brms.eris.mc1211.platform.EntityStateMixinSupport.power();
        dev.brms.eris.mc1211.platform.EntityStateMixinSupport.set(null, null, null, null);
        try {
            var level = helper.getLevel();
            var cow = net.minecraft.world.entity.EntityType.COW.create(level);
            var wolf = net.minecraft.world.entity.EntityType.WOLF.create(level);
            var pig = net.minecraft.world.entity.EntityType.PIG.create(level);
            var zombie = net.minecraft.world.entity.EntityType.ZOMBIE.create(level);
            var creeper = net.minecraft.world.entity.EntityType.CREEPER.create(level);
            var bolt = net.minecraft.world.entity.EntityType.LIGHTNING_BOLT.create(level);
            java.util.function.Consumer<Integer> timer = ticks -> {};
            com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef refused =
                    new com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef() {
                        @Override
                        public boolean get() {
                            return false;
                        }

                        @Override
                        public void set(boolean value) {}
                    };

            var burn = merged(net.minecraft.world.entity.Entity.class, "eris$combust");
            var lava = merged(net.minecraft.world.entity.Entity.class, "eris$lava");
            var tame = tameHook(wolf);
            var time = timerHook(level);
            var convert = merged(net.minecraft.world.entity.Mob.class, "eris$convert");
            var zap = merged(net.minecraft.world.entity.animal.Pig.class, "eris$zap");
            var power = merged(net.minecraft.world.entity.monster.Creeper.class, "eris$power");

            java.util.Map<String, HookCall> decisions = new java.util.LinkedHashMap<>();
            decisions.put(
                    "combust",
                    () -> {
                        intSink =
                                (boolean)
                                                burn.invokeExact(
                                                        (net.minecraft.world.entity.Entity) cow,
                                                        (net.minecraft.world.entity.Entity) cow,
                                                        160,
                                                        8.0f)
                                        ? 1
                                        : 0;
                    });
            decisions.put(
                    "tame",
                    () -> {
                        intSink =
                                (boolean)
                                                tame.invokeExact(
                                                        false,
                                                        (net.minecraft.world.entity.animal.Animal)
                                                                wolf,
                                                        (net.minecraft.world.entity.player.Player)
                                                                null)
                                        ? 1
                                        : 0;
                    });
            decisions.put(
                    "convert",
                    () -> {
                        sink =
                                (net.minecraft.world.entity.Entity)
                                        convert.invokeExact(
                                                (net.minecraft.world.entity.Mob) zombie,
                                                (net.minecraft.world.entity.Entity) zombie);
                    });
            decisions.put(
                    "zap",
                    () -> {
                        intSink =
                                (boolean)
                                                zap.invokeExact(
                                                        pig,
                                                        (net.minecraft.world.entity.LivingEntity)
                                                                pig,
                                                        (net.minecraft.world.entity.LivingEntity)
                                                                zombie,
                                                        bolt,
                                                        refused)
                                        ? 1
                                        : 0;
                    });
            decisions.put(
                    "creeper power",
                    () -> {
                        intSink =
                                (boolean)
                                                power.invokeExact(
                                                        creeper,
                                                        creeper.getEntityData(),
                                                        (net.minecraft.network.syncher
                                                                                .EntityDataAccessor<
                                                                        ?>)
                                                                null,
                                                        (Object) Boolean.TRUE,
                                                        bolt)
                                        ? 1
                                        : 0;
                    });
            java.util.Map<String, HookCall> calls = new java.util.LinkedHashMap<>(decisions);
            calls.put(
                    "lava note",
                    () -> {
                        sink =
                                (net.minecraft.world.entity.Entity)
                                        lava.invokeExact(
                                                (net.minecraft.world.entity.Entity) cow,
                                                (net.minecraft.world.entity.Entity) cow,
                                                15.0f);
                    });
            calls.put(
                    "timer note",
                    () -> {
                        intSink =
                                (boolean)
                                                time.invokeExact(
                                                        true,
                                                        (net.minecraft.world.entity.LivingEntity)
                                                                zombie,
                                                        timer)
                                        ? 1
                                        : 0;
                    });

            java.util.List<String> failures = new java.util.ArrayList<>();
            for (var entry : calls.entrySet()) {
                long idle = smallestRound(entry.getValue());
                System.out.println(
                        "ERIS-ALLOC entity state "
                                + entry.getKey()
                                + " idle bytes="
                                + idle
                                + "/"
                                + PER_CALL_SAMPLES);
                if (idle != 0) {
                    failures.add(entry.getKey() + " allocates " + idle + " B with no plugin");
                }
            }
            dev.brms.eris.mc1211.platform.EntityStateMixinSupport.set(
                    (entity, seconds) -> {
                        sink = new Object();
                        return true;
                    },
                    (animal, tamer) -> {
                        sink = new Object();
                        return false;
                    },
                    new dev.brms.eris.mc1211.platform.EntityStateMixinSupport.Conversion() {
                        @Override
                        public boolean allows(
                                net.minecraft.world.entity.Mob original,
                                net.minecraft.world.entity.Mob replacement) {
                            sink = new Object();
                            return true;
                        }

                        @Override
                        public boolean allowsZap(
                                net.minecraft.world.entity.LivingEntity original,
                                net.minecraft.world.entity.LivingEntity replacement,
                                net.minecraft.world.entity.LightningBolt strike) {
                            sink = new Object();
                            return true;
                        }
                    },
                    (charged, strike) -> {
                        sink = new Object();
                        return true;
                    });
            for (var entry : decisions.entrySet()) {
                long read = smallestRound(entry.getValue()) / PER_CALL_SAMPLES;
                System.out.println(
                        "ERIS-ALLOC entity state "
                                + entry.getKey()
                                + " control bytes/call="
                                + read);
                if (read != 16) {
                    failures.add(entry.getKey() + " control reads " + read + " B/call");
                }
            }
            if (!failures.isEmpty()) {
                helper.fail(String.join("; ", failures));
            }
        } finally {
            dev.brms.eris.mc1211.platform.EntityStateMixinSupport.set(
                    combustBefore, tameBefore, conversionBefore, powerBefore);
            dev.brms.eris.mc1211.platform.EntityStateMixinSupport.clearNotes();
            restore.run();
        }
        helper.succeed();
    }

    /**
     * ADR-039 section 9: both typed-command hooks, measured on the merged method alone, with no
     * plugin allocate 0 B. The control installs a handler that allocates one 16 B object, which
     * must be seen through both. Run also with C1 only.
     */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void commandHooksAllocateNothingWithoutPlugins(GameTestHelper helper)
            throws Throwable {
        Runnable restore = suspendPlugins();
        ServerPlayer player = player(helper);
        try {
            var listener = player.connection;
            var commands = helper.getLevel().getServer().getCommands();
            var parsed = commands.getDispatcher().parse("help", player.createCommandSourceStack());
            var target = net.minecraft.server.network.ServerGamePacketListenerImpl.class;
            var unsigned = merged(target, "eris$unsignedCommand");
            var signed = merged(target, "eris$signedCommand");
            java.util.Map<String, HookCall> calls = new java.util.LinkedHashMap<>();
            calls.put(
                    "unsigned",
                    () -> {
                        intSink =
                                (boolean) unsigned.invokeExact(listener, commands, parsed, "help")
                                        ? 1
                                        : 0;
                    });
            calls.put(
                    "signed",
                    () -> {
                        intSink =
                                (boolean) signed.invokeExact(listener, commands, parsed, "help")
                                        ? 1
                                        : 0;
                    });
            java.util.List<String> failures = new java.util.ArrayList<>();
            for (var entry : calls.entrySet()) {
                long idle = smallestRound(entry.getValue());
                System.out.println(
                        "ERIS-ALLOC command "
                                + entry.getKey()
                                + " idle bytes="
                                + idle
                                + "/"
                                + PER_CALL_SAMPLES);
                if (idle != 0) {
                    failures.add(entry.getKey() + " allocates " + idle + " B with no plugin");
                }
            }
            CommandMixinSupport.set((who, command, chain) -> {
                sink = new Object();
                return true;
            });
            for (var entry : calls.entrySet()) {
                long read = smallestRound(entry.getValue()) / PER_CALL_SAMPLES;
                System.out.println(
                        "ERIS-ALLOC command " + entry.getKey() + " control bytes/call=" + read);
                if (read != 16) {
                    failures.add(entry.getKey() + " control reads " + read + " B/call");
                }
            }
            if (!failures.isEmpty()) {
                helper.fail(String.join("; ", failures));
            }
        } finally {
            CommandMixinSupport.set(null);
            helper.getLevel().getServer().getPlayerList().remove(player);
            restore.run();
        }
        helper.succeed();
    }

    /**
     * ADR-067: a command block may run every tick, so the site of {@code ServerCommandEvent},
     * measured on the merged method alone, with no plugin allocates 0 B. The control installs a
     * handler that allocates one 16 B object. Run also with C1 only.
     */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void serverCommandHookAllocatesNothingWithoutPlugins(GameTestHelper helper)
            throws Throwable {
        Runnable restore = suspendPlugins();
        try {
            var commands = helper.getLevel().getServer().getCommands();
            var source = helper.getLevel().getServer().createCommandSourceStack();
            var block =
                    new net.minecraft.world.level.block.entity.CommandBlockEntity(
                                    helper.absolutePos(new net.minecraft.core.BlockPos(1, 2, 1)),
                                    net.minecraft.world.level.block.Blocks.COMMAND_BLOCK
                                            .defaultBlockState())
                            .getCommandBlock();
            var hook =
                    merged(net.minecraft.world.level.BaseCommandBlock.class, "eris$blockCommand");
            HookCall call =
                    () -> {
                        intSink = (boolean) hook.invoke(block, commands, source, "/help") ? 1 : 0;
                    };
            long idle = smallestRound(call);
            System.out.println(
                    "ERIS-ALLOC command block idle bytes=" + idle + "/" + PER_CALL_SAMPLES);
            CommandMixinSupport.setServer((runner, who, command, commandBlock) -> {
                sink = new Object();
                return true;
            });
            long control = smallestRound(call) / PER_CALL_SAMPLES;
            System.out.println("ERIS-ALLOC command block control bytes/call=" + control);
            if (idle != 0 || control != 16) {
                helper.fail("command block: idle " + idle + " B, control " + control + " B/call");
            }
        } finally {
            CommandMixinSupport.setServer(null);
            restore.run();
        }
        helper.succeed();
    }

    /**
     * ADR-039 section 9: every hopper hook, measured on the merged method alone, with no plugin
     * allocates 0 B. The control installs handlers that allocate one 16 B object, which must be
     * seen through every hook that asks. Run also with C1 only.
     */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void hopperHooksAllocateNothingWithoutPlugins(GameTestHelper helper)
            throws Throwable {
        Runnable restore = suspendPlugins();
        try {
            var level = helper.getLevel();
            var pos = helper.absolutePos(new net.minecraft.core.BlockPos(2, 3, 2));
            var state = net.minecraft.world.level.block.Blocks.HOPPER.defaultBlockState();
            var hopper = new net.minecraft.world.level.block.entity.HopperBlockEntity(pos, state);
            hopper.setLevel(level);
            var cart = new net.minecraft.world.entity.vehicle.MinecartHopper(level, 0, 0, 0);
            var item =
                    new net.minecraft.world.entity.item.ItemEntity(
                            level,
                            0,
                            0,
                            0,
                            new net.minecraft.world.item.ItemStack(
                                    net.minecraft.world.item.Items.STONE));
            var stack =
                    new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STONE);
            var handler = new net.neoforged.neoforge.items.ItemStackHandler(1);
            var pair = org.apache.commons.lang3.tuple.Pair.of(handler, hopper);
            java.util.List<net.minecraft.world.entity.item.ItemEntity> items =
                    java.util.List.of(item);
            var hooks = net.neoforged.neoforge.items.VanillaInventoryCodeHooks.class;
            var type = net.minecraft.world.level.block.entity.HopperBlockEntity.class;
            var push = merged(hooks, "eris$push");
            var pull = merged(hooks, "eris$pull");
            var move = merged(type, "eris$move");
            var found = merged(type, "eris$items");
            var fallingIn = merged(type, "eris$fallingIn");
            var fallen = merged(type, "eris$fallenItem");
            var beside =
                    merged(
                            net.minecraft.world.entity.vehicle.MinecartHopper.class,
                            "eris$besideItems");

            java.util.Map<String, HookCall> calls = new java.util.LinkedHashMap<>();
            calls.put(
                    "push",
                    () -> {
                        intSink =
                                (boolean)
                                                push.invokeExact(
                                                        true,
                                                        (net.minecraft.world.level.block.entity
                                                                        .BlockEntity)
                                                                hopper,
                                                        (Object) null,
                                                        (net.neoforged.neoforge.items.IItemHandler)
                                                                handler,
                                                        stack,
                                                        0)
                                        ? 1
                                        : 0;
                    });
            calls.put(
                    "pull",
                    () -> {
                        intSink =
                                (boolean)
                                                pull.invokeExact(
                                                        true,
                                                        (net.minecraft.world.level.block.entity
                                                                        .Hopper)
                                                                hopper,
                                                        (org.apache.commons.lang3.tuple.Pair<?, ?>)
                                                                pair,
                                                        0,
                                                        0,
                                                        stack)
                                        ? 1
                                        : 0;
                    });
            calls.put(
                    "move",
                    () -> {
                        intSink =
                                (boolean)
                                                move.invokeExact(
                                                        true,
                                                        (net.minecraft.world.Container) hopper,
                                                        (net.minecraft.world.Container) cart,
                                                        stack,
                                                        0,
                                                        net.minecraft.core.Direction.UP)
                                        ? 1
                                        : 0;
                    });
            calls.put(
                    "items",
                    () -> {
                        intSink =
                                ((java.util.List<?>)
                                                found.invokeExact(
                                                        items,
                                                        (net.minecraft.world.level.block.entity
                                                                        .Hopper)
                                                                hopper))
                                        .size();
                    });
            calls.put(
                    "minecart items",
                    () -> {
                        intSink = ((java.util.List<?>) beside.invokeExact(cart, items)).size();
                    });
            calls.put(
                    "falling in",
                    () -> {
                        intSink =
                                (boolean)
                                                fallingIn.invokeExact(
                                                        true,
                                                        (net.minecraft.world.level.Level) level,
                                                        state,
                                                        (net.minecraft.world.entity.Entity) item,
                                                        hopper)
                                        ? 1
                                        : 0;
                    });
            calls.put(
                    "fallen item",
                    () -> {
                        intSink = (boolean) fallen.invokeExact(false, hopper) ? 1 : 0;
                    });

            java.util.List<String> failures = new java.util.ArrayList<>();
            for (var entry : calls.entrySet()) {
                long idle = smallestRound(entry.getValue());
                System.out.println(
                        "ERIS-ALLOC hopper "
                                + entry.getKey()
                                + " idle bytes="
                                + idle
                                + "/"
                                + PER_CALL_SAMPLES);
                if (idle != 0) {
                    failures.add(entry.getKey() + " allocates " + idle + " B with no plugin");
                }
            }
            var control = new AllocatingHopperHandler();
            dev.brms.eris.mc1211.platform.HopperMixinSupport.set(control, control);
            // The two falling hooks only hand the item over; the others ask at once.
            for (String name :
                    java.util.List.of("push", "pull", "move", "items", "minecart items")) {
                long read = smallestRound(calls.get(name)) / PER_CALL_SAMPLES;
                System.out.println("ERIS-ALLOC hopper " + name + " control bytes/call=" + read);
                if (read != 16) {
                    failures.add(name + " control reads " + read + " B/call");
                }
            }
            dev.brms.eris.mc1211.platform.HopperMixinSupport.set(null, null);
            if (!failures.isEmpty()) {
                helper.fail(String.join("; ", failures));
            }
        } finally {
            restore.run();
        }
        helper.succeed();
    }

    /** One 16 B object per question, the control of the hopper measurement. */
    private static final class AllocatingHopperHandler
            implements dev.brms.eris.mc1211.platform.HopperMixinSupport.Move,
                    dev.brms.eris.mc1211.platform.HopperMixinSupport.Pickup {
        static volatile Object sink;

        private boolean allocate() {
            sink = new Object();
            return false;
        }

        @Override
        public boolean pushRefused(
                net.minecraft.world.level.block.entity.BlockEntity source,
                Object destination,
                net.neoforged.neoforge.items.IItemHandler handler,
                net.minecraft.world.item.ItemStack stack,
                int slot) {
            return allocate();
        }

        @Override
        public boolean pullRefused(
                net.minecraft.world.level.block.entity.Hopper hopper,
                Object sourceOwner,
                net.neoforged.neoforge.items.IItemHandler handler,
                int handlerSlot,
                int hopperSlot,
                net.minecraft.world.item.ItemStack simulated) {
            return allocate();
        }

        @Override
        public boolean containerRefused(
                net.minecraft.world.Container source,
                net.minecraft.world.Container destination,
                net.minecraft.world.item.ItemStack stack,
                int slot,
                net.minecraft.core.Direction direction) {
            return allocate();
        }

        @Override
        public boolean pickupRefused(
                net.minecraft.world.level.block.entity.Hopper hopper,
                net.minecraft.world.entity.item.ItemEntity item) {
            return allocate();
        }

        @Override
        public java.util.List<net.minecraft.world.entity.item.ItemEntity> asked(
                net.minecraft.world.level.block.entity.Hopper hopper,
                java.util.List<net.minecraft.world.entity.item.ItemEntity> found) {
            allocate();
            return found;
        }
    }

    /**
     * The merged fluid placement hook. {@code EventHooks} cannot be reflected over on a dedicated
     * server (one of its methods names a client class), so the hook's name is read from the stack
     * while it asks.
     */
    private static java.lang.invoke.MethodHandle placeHook(
            net.minecraft.server.level.ServerLevel level,
            net.minecraft.core.BlockPos pos,
            net.minecraft.core.BlockPos other)
            throws ReflectiveOperationException {
        String[] name = {null};
        FluidMixinSupport.Place probe =
                (l, p, liquid, placed) -> {
                    StackWalker.getInstance()
                            .walk(frames ->
                                    frames.map(StackWalker.StackFrame::getMethodName)
                                            .filter(n -> n.endsWith("eris$fluidPlace"))
                                            .findFirst())
                            .ifPresent(found -> name[0] = found);
                    return placed;
                };
        FluidMixinSupport.set(probe, null, null);
        net.neoforged.neoforge.event.EventHooks.fireFluidPlaceBlockEvent(
                level,
                pos,
                other,
                net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
        FluidMixinSupport.set(null, null, null);
        if (name[0] == null) {
            throw new IllegalStateException("the fluid placement hook did not ask");
        }
        var state = net.minecraft.world.level.block.state.BlockState.class;
        var type =
                java.lang.invoke.MethodType.methodType(
                        state,
                        state,
                        net.minecraft.world.level.LevelAccessor.class,
                        net.minecraft.core.BlockPos.class,
                        net.minecraft.core.BlockPos.class,
                        state);
        return java.lang.invoke.MethodHandles.privateLookupIn(
                        net.neoforged.neoforge.event.EventHooks.class,
                        java.lang.invoke.MethodHandles.lookup())
                .findStatic(net.neoforged.neoforge.event.EventHooks.class, name[0], type);
    }

    /**
     * ADR-039 section 9: the fluid and bucket hooks, measured on the merged method alone, with no
     * plugin allocate 0 B. The control installs handlers that allocate one 16 B object, which must
     * be seen through every hook that has a switch. Run also with C1 only.
     */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void fluidHooksAllocateNothingWithoutPlugins(GameTestHelper helper)
            throws Throwable {
        Runnable restore = suspendPlugins();
        ServerPlayer player = player(helper);
        try {
            var level = helper.getLevel();
            var pos = helper.absolutePos(new net.minecraft.core.BlockPos(2, 3, 2));
            var other = pos.east();
            var stone = net.minecraft.world.level.block.Blocks.STONE.defaultBlockState();
            var down = net.minecraft.core.Direction.DOWN;
            var side = net.minecraft.core.Direction.EAST;
            var water = net.minecraft.world.level.material.Fluids.WATER;
            var state = water.defaultFluidState();
            var bucket =
                    (net.minecraft.world.item.BucketItem)
                            net.minecraft.world.item.Items.WATER_BUCKET;
            var hand = net.minecraft.world.InteractionHand.MAIN_HAND;
            var hit =
                    new net.minecraft.world.phys.BlockHitResult(
                            net.minecraft.world.phys.Vec3.atCenterOf(pos), side, pos, false);
            var type = net.minecraft.world.level.material.FlowingFluid.class;
            var flowDown = merged(type, "eris$flowDown");
            var flowSide = merged(type, "eris$flowSide");
            var after = merged(type, "eris$afterRefusedFlow");
            var use = merged(net.minecraft.world.item.BucketItem.class, "eris$bucket");
            var place = placeHook(level, pos, other);
            var enter =
                    merged(net.neoforged.neoforge.common.CommonHooks.class, "eris$enterPlacement");
            var exit =
                    merged(net.neoforged.neoforge.common.CommonHooks.class, "eris$exitPlacement");
            var context = new net.minecraft.world.item.context.UseOnContext(player, hand, hit);
            java.util.List<net.neoforged.neoforge.common.util.BlockSnapshot> snapshots =
                    java.util.List.of();
            // The game's copy of the used stack, made outside the measured call.
            var stackBeforeUse = new net.minecraft.world.item.ItemStack(bucket);

            java.util.Map<String, HookCall> calls = new java.util.LinkedHashMap<>();
            calls.put(
                    "flow down",
                    () -> {
                        intSink =
                                (boolean)
                                                flowDown.invokeExact(
                                                        water,
                                                        water,
                                                        (net.minecraft.world.level.LevelAccessor)
                                                                level,
                                                        pos,
                                                        stone,
                                                        down,
                                                        state,
                                                        other)
                                        ? 1
                                        : 0;
                    });
            calls.put(
                    "flow side",
                    () -> {
                        intSink =
                                (boolean)
                                                flowSide.invokeExact(
                                                        water,
                                                        water,
                                                        (net.minecraft.world.level.LevelAccessor)
                                                                level,
                                                        pos,
                                                        stone,
                                                        side,
                                                        state,
                                                        other)
                                        ? 1
                                        : 0;
                    });
            calls.put(
                    "place",
                    () -> {
                        sink =
                                (net.minecraft.world.level.block.state.BlockState)
                                        place.invokeExact(
                                                stone,
                                                (net.minecraft.world.level.LevelAccessor) level,
                                                pos,
                                                other,
                                                stone);
                    });
            calls.put(
                    "bucket",
                    () -> {
                        intSink =
                                (boolean)
                                                use.invokeExact(
                                                        bucket,
                                                        true,
                                                        (net.minecraft.world.level.Level) level,
                                                        (net.minecraft.world.entity.player.Player)
                                                                player,
                                                        hand,
                                                        hit)
                                        ? 1
                                        : 0;
                    });

            java.util.List<String> failures = new java.util.ArrayList<>();
            // The source count hook has no switch: it reads one flag the flow hook set.
            long count =
                    smallestRound(() ->
                            intSink =
                                    (int)
                                            after.invokeExact(
                                                    water,
                                                    3,
                                                    (net.minecraft.world.level.Level) level));
            System.out.println("ERIS-ALLOC fluid source count idle bytes=" + count);
            if (count != 0) {
                failures.add("source count allocates " + count + " B with no plugin");
            }
            calls.put(
                    "placement enter",
                    () -> {
                        face =
                                (net.minecraft.core.Direction)
                                        enter.invokeExact(side, context, snapshots, stackBeforeUse);
                    });
            calls.put(
                    "placement exit",
                    () -> {
                        placement =
                                (net.minecraft.world.InteractionResult)
                                        exit.invokeExact(
                                                net.minecraft.world.InteractionResult.SUCCESS,
                                                context);
                    });
            for (var entry : calls.entrySet()) {
                long idle = smallestRound(entry.getValue());
                System.out.println(
                        "ERIS-ALLOC fluid "
                                + entry.getKey()
                                + " idle bytes="
                                + idle
                                + "/"
                                + PER_CALL_SAMPLES);
                if (idle != 0) {
                    failures.add(entry.getKey() + " allocates " + idle + " B with no plugin");
                }
            }
            FluidMixinSupport.set(
                    (l, p, liquid, placed) -> {
                        sink = new Object();
                        return placed;
                    },
                    (l, source, direction) -> {
                        sink = new Object();
                        return false;
                    },
                    (p, l, h, result, holds) -> {
                        sink = new Object();
                        return false;
                    });
            PlacementFrames.listen(helper, true);
            for (var entry : calls.entrySet()) {
                if (entry.getKey().equals("placement exit")) {
                    continue;
                }
                long read = smallestRound(entry.getValue()) / PER_CALL_SAMPLES;
                System.out.println(
                        "ERIS-ALLOC fluid " + entry.getKey() + " control bytes/call=" + read);
                if (read < 16) {
                    failures.add(entry.getKey() + " control reads " + read + " B/call");
                }
            }
            if (!failures.isEmpty()) {
                helper.fail(String.join("; ", failures));
            }
        } finally {
            // Drops the control's listener and the frames it pushed and never popped.
            PlacementFrames.close(helper);
            helper.getLevel().getServer().getPlayerList().remove(player);
            restore.run();
        }
        helper.succeed();
    }

    /**
     * ADR-039 section 9: the hanging and object damage hooks, measured on the merged method alone,
     * with no plugin allocate 0 B. The control installs handlers that allocate one 16 B object,
     * which must be seen through every hook. Run also with C1 only.
     */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void hangingHooksAllocateNothingWithoutPlugins(GameTestHelper helper)
            throws Throwable {
        Runnable restore = suspendPlugins();
        ServerPlayer player = player(helper);
        var level = helper.getLevel();
        var support = helper.absolutePos(new net.minecraft.core.BlockPos(2, 3, 2));
        var front = support.south();
        var frame =
                new net.minecraft.world.entity.decoration.ItemFrame(
                        level, front, net.minecraft.core.Direction.SOUTH);
        var crystal =
                new net.minecraft.world.entity.boss.enderdragon.EndCrystal(
                        level, front.getX() + 0.5, front.getY(), front.getZ() + 0.5);
        var stand =
                new net.minecraft.world.entity.decoration.ArmorStand(
                        level, front.getX() + 0.5, front.getY(), front.getZ() + 0.5);
        try {
            var source = level.damageSources().playerAttack(player);
            var item =
                    (net.minecraft.world.item.HangingEntityItem)
                            net.minecraft.world.item.Items.ITEM_FRAME;
            var context =
                    new net.minecraft.world.item.context.UseOnContext(
                            player,
                            net.minecraft.world.InteractionHand.MAIN_HAND,
                            new net.minecraft.world.phys.BlockHitResult(
                                    net.minecraft.world.phys.Vec3.atCenterOf(support),
                                    net.minecraft.core.Direction.SOUTH,
                                    support,
                                    false));
            var attached = net.minecraft.world.entity.decoration.BlockAttachedEntity.class;
            var place =
                    merged(net.minecraft.world.item.HangingEntityItem.class, "eris$hangingPlace");
            var hurt = merged(attached, "eris$hangingHurt");
            var unsupported = merged(attached, "eris$hangingUnsupported");
            var moved = merged(attached, "eris$hangingMoved");
            var frameItem =
                    merged(net.minecraft.world.entity.decoration.ItemFrame.class, "eris$frameItem");
            var crystalDamage =
                    merged(
                            net.minecraft.world.entity.boss.enderdragon.EndCrystal.class,
                            "eris$crystalDamage");
            var standDamage =
                    merged(
                            net.minecraft.world.entity.decoration.ArmorStand.class,
                            "eris$standDamage");

            java.util.Map<String, HookCall> calls = new java.util.LinkedHashMap<>();
            calls.put(
                    "place",
                    () ->
                            intSink =
                                    (boolean)
                                                    place.invokeExact(
                                                            item,
                                                            true,
                                                            context,
                                                            (net.minecraft.world.entity.decoration
                                                                            .HangingEntity)
                                                                    frame)
                                            ? 1
                                            : 0);
            calls.put(
                    "hurt",
                    () ->
                            intSink =
                                    (boolean)
                                                    hurt.invokeExact(
                                                            (net.minecraft.world.entity.decoration
                                                                            .BlockAttachedEntity)
                                                                    frame,
                                                            false,
                                                            source)
                                            ? 1
                                            : 0);
            calls.put(
                    "tick",
                    () ->
                            intSink =
                                    (boolean)
                                                    unsupported.invokeExact(
                                                            (net.minecraft.world.entity.decoration
                                                                            .BlockAttachedEntity)
                                                                    frame,
                                                            false)
                                            ? 1
                                            : 0);
            calls.put(
                    "move",
                    () ->
                            intSink =
                                    (int)
                                            (double)
                                                    moved.invokeExact(
                                                            (net.minecraft.world.entity.decoration
                                                                            .BlockAttachedEntity)
                                                                    frame,
                                                            1.0));
            calls.put(
                    "frame item",
                    () ->
                            intSink =
                                    (boolean) frameItem.invokeExact(frame, false, source, 1f)
                                            ? 1
                                            : 0);
            calls.put(
                    "crystal",
                    () ->
                            intSink =
                                    (boolean) crystalDamage.invokeExact(crystal, false, source, 1f)
                                            ? 1
                                            : 0);
            calls.put(
                    "stand",
                    () ->
                            intSink =
                                    (boolean) standDamage.invokeExact(stand, false, source, 1f)
                                            ? 1
                                            : 0);

            java.util.List<String> failures = new java.util.ArrayList<>();
            for (var entry : calls.entrySet()) {
                long idle = smallestRound(entry.getValue());
                System.out.println(
                        "ERIS-ALLOC hanging "
                                + entry.getKey()
                                + " idle bytes="
                                + idle
                                + "/"
                                + PER_CALL_SAMPLES);
                if (idle != 0) {
                    failures.add(entry.getKey() + " allocates " + idle + " B with no plugin");
                }
            }
            dev.brms.eris.mc1211.platform.HangingMixinSupport.set(
                    (p, hanging, pos, face, hand) -> {
                        sink = new Object();
                        return false;
                    },
                    (entity, cause, remover) -> {
                        sink = new Object();
                        return false;
                    },
                    (victim, damage, amount) -> {
                        sink = new Object();
                        return false;
                    });
            for (var entry : calls.entrySet()) {
                long read = smallestRound(entry.getValue()) / PER_CALL_SAMPLES;
                System.out.println(
                        "ERIS-ALLOC hanging " + entry.getKey() + " control bytes/call=" + read);
                if (read < 16) {
                    failures.add(entry.getKey() + " control reads " + read + " B/call");
                }
            }
            if (!failures.isEmpty()) {
                helper.fail(String.join("; ", failures));
            }
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
            restore.run();
        }
        helper.succeed();
    }

    /**
     * ADR-045 section 4: the entity world hooks on hot paths (the wither and mod bosses, farmland,
     * the snow golem, the ravager and frost walker), measured on the merged method alone (ADR-031
     * B.5), with no plugin allocate 0 B. The control installs a handler that allocates one 16 B
     * object, which must be seen through every hook. Run also with C1 only.
     */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void entityWorldHooksAllocateNothingWithoutPlugins(GameTestHelper helper)
            throws Throwable {
        Runnable restore = suspendPlugins();
        try {
            var level = helper.getLevel();
            var pos = helper.absolutePos(new net.minecraft.core.BlockPos(2, 3, 2));
            var dirt = net.minecraft.world.level.block.Blocks.DIRT.defaultBlockState();
            var ice = net.minecraft.world.level.block.Blocks.FROSTED_ICE.defaultBlockState();
            var leaves = net.minecraft.world.level.block.Blocks.OAK_LEAVES.defaultBlockState();
            var leavesBlock = leaves.getBlock();
            var cow = net.minecraft.world.entity.EntityType.COW.create(level);
            var golem = net.minecraft.world.entity.EntityType.SNOW_GOLEM.create(level);
            var ravager = net.minecraft.world.entity.EntityType.RAVAGER.create(level);
            var crop =
                    (net.minecraft.world.level.block.CropBlock)
                            net.minecraft.world.level.block.Blocks.WHEAT;
            var disk =
                    new net.minecraft.world.item.enchantment.effects.ReplaceDisk(
                            net.minecraft.world.item.enchantment.LevelBasedValue.constant(1),
                            net.minecraft.world.item.enchantment.LevelBasedValue.constant(1),
                            net.minecraft.core.Vec3i.ZERO,
                            java.util.Optional.empty(),
                            net.minecraft.world.level.levelgen.feature.stateproviders
                                    .BlockStateProvider.simple(ice.getBlock()),
                            java.util.Optional.empty());

            var destroy = destroyHook(cow, pos, dirt);
            var trample = merged(net.neoforged.neoforge.common.CommonHooks.class, "eris$trample");
            var snow = merged(net.minecraft.world.entity.animal.SnowGolem.class, "eris$snowTrail");
            var eat = merged(net.minecraft.world.level.block.CropBlock.class, "eris$ravagerCrop");
            var break_ =
                    merged(net.minecraft.world.entity.monster.Ravager.class, "eris$ravagerLeaves");
            var form =
                    merged(
                            net.minecraft.world.item.enchantment.effects.ReplaceDisk.class,
                            "eris$form");

            java.util.Map<String, HookCall> calls = new java.util.LinkedHashMap<>();
            calls.put(
                    "destroy",
                    () -> {
                        intSink =
                                (boolean)
                                                destroy.invokeExact(
                                                        true,
                                                        (net.minecraft.world.entity.LivingEntity)
                                                                cow,
                                                        pos,
                                                        dirt)
                                        ? 1
                                        : 0;
                    });
            calls.put(
                    "trample",
                    () -> {
                        intSink =
                                (boolean)
                                                trample.invokeExact(
                                                        true,
                                                        (net.minecraft.world.level.Level) level,
                                                        pos,
                                                        dirt,
                                                        2.0f,
                                                        (net.minecraft.world.entity.Entity) cow)
                                        ? 1
                                        : 0;
                    });
            calls.put(
                    "snow",
                    () -> {
                        intSink = (boolean) snow.invokeExact(golem, true, pos, dirt) ? 1 : 0;
                    });
            calls.put(
                    "crop",
                    () -> {
                        intSink =
                                (boolean)
                                                eat.invokeExact(
                                                        crop,
                                                        true,
                                                        (net.minecraft.world.level.Level) level,
                                                        pos,
                                                        (net.minecraft.world.entity.Entity) ravager)
                                        ? 1
                                        : 0;
                    });
            calls.put(
                    "leaves",
                    () -> {
                        net.minecraft.world.level.block.Block answer =
                                (net.minecraft.world.level.block.Block)
                                        break_.invokeExact(ravager, leavesBlock, pos, leaves);
                        intSink = answer == leavesBlock ? 1 : 0;
                    });
            calls.put(
                    "frost",
                    () -> {
                        net.minecraft.world.level.block.state.BlockState answer =
                                (net.minecraft.world.level.block.state.BlockState)
                                        form.invokeExact(
                                                disk,
                                                ice,
                                                level,
                                                (net.minecraft.world.entity.Entity) cow,
                                                pos);
                        intSink = answer == ice ? 1 : 0;
                    });

            java.util.List<String> failures = new java.util.ArrayList<>();
            for (var entry : calls.entrySet()) {
                long idle = smallestRound(entry.getValue());
                System.out.println(
                        "ERIS-ALLOC entity-world "
                                + entry.getKey()
                                + " idle bytes="
                                + idle
                                + "/"
                                + PER_CALL_SAMPLES);
                if (idle != 0) {
                    failures.add(entry.getKey() + " allocates " + idle + " B with no plugin");
                }
            }
            var control = new AllocatingEntityWorldHandler();
            EntityWorldMixinSupport.set(control, control, control);
            for (var entry : calls.entrySet()) {
                long read = smallestRound(entry.getValue()) / PER_CALL_SAMPLES;
                System.out.println(
                        "ERIS-ALLOC entity-world "
                                + entry.getKey()
                                + " control bytes/call="
                                + read);
                if (read < 16) {
                    failures.add(entry.getKey() + " control reads " + read + " B/call");
                }
            }
            if (!failures.isEmpty()) {
                helper.fail(String.join("; ", failures));
            }
        } finally {
            EntityWorldMixinSupport.set(null, null, null);
            restore.run();
        }
        helper.succeed();
    }

    /** The falling block, egg and draw hooks: 0 B with no plugin. */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void projectileAndFallingHooksAllocateNothingWithoutPlugins(GameTestHelper helper)
            throws Throwable {
        Runnable restore = suspendPlugins();
        var egg = dev.brms.eris.mc1211.platform.EggMixinSupport.egg();
        dev.brms.eris.mc1211.platform.EggMixinSupport.set(null);
        boolean armed = dev.brms.eris.mc1211.platform.PluginSpawnRefusal.armed();
        dev.brms.eris.mc1211.platform.PluginSpawnRefusal.armed(false);
        try {
            net.minecraft.world.level.Level level = helper.getLevel();
            var pos = helper.absolutePos(new net.minecraft.core.BlockPos(2, 3, 2));
            var sand = net.minecraft.world.level.block.Blocks.SAND.defaultBlockState();
            var falling =
                    net.minecraft.world.entity.EntityType.FALLING_BLOCK.create(helper.getLevel());
            var thrown = net.minecraft.world.entity.EntityType.EGG.create(helper.getLevel());
            var stack =
                    new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.ARROW);
            net.minecraft.world.entity.LivingEntity cow =
                    net.minecraft.world.entity.EntityType.COW.create(helper.getLevel());

            var fallingClass = net.minecraft.world.entity.item.FallingBlockEntity.class;
            var takeOff = merged(fallingClass, "eris$takeOff");
            var land = merged(fallingClass, "eris$land");
            var roll =
                    merged(net.minecraft.world.entity.projectile.ThrownEgg.class, "eris$firstRoll");
            var drawn = merged(net.minecraft.world.item.ProjectileWeaponItem.class, "eris$drawn");

            java.util.Map<String, HookCall> calls = new java.util.LinkedHashMap<>();
            calls.put(
                    "take-off",
                    () -> {
                        boolean goes = (boolean) takeOff.invokeExact(level, pos, sand, 3, falling);
                        intSink = goes ? 1 : 0;
                    });
            calls.put(
                    "land",
                    () -> {
                        boolean dropped =
                                (boolean) land.invokeExact(falling, false, pos, sand, false, false);
                        intSink = dropped ? 1 : 0;
                    });
            calls.put(
                    "egg",
                    () -> {
                        intSink = (int) roll.invokeExact(thrown, 3);
                    });
            calls.put(
                    "draw",
                    () -> {
                        boolean empty = (boolean) drawn.invokeExact(false, stack, cow);
                        intSink = empty ? 1 : 0;
                    });

            java.util.List<String> failures = new java.util.ArrayList<>();
            for (var entry : calls.entrySet()) {
                long idle = smallestRound(entry.getValue());
                System.out.println(
                        "ERIS-ALLOC projectile "
                                + entry.getKey()
                                + " idle bytes="
                                + idle
                                + "/"
                                + PER_CALL_SAMPLES);
                if (idle != 0) {
                    failures.add(entry.getKey() + " allocates " + idle + " B with no plugin");
                }
            }
            if (!failures.isEmpty()) {
                helper.fail(String.join("; ", failures));
            }
        } finally {
            dev.brms.eris.mc1211.platform.EggMixinSupport.set(egg);
            dev.brms.eris.mc1211.platform.PluginSpawnRefusal.armed(armed);
            restore.run();
        }
        helper.succeed();
    }

    /**
     * The merged destroy-block hook. {@code EventHooks} cannot be reflected over on a dedicated
     * server (see {@code placeHook}), so the hook's name is read from the stack while it asks.
     */
    private static java.lang.invoke.MethodHandle destroyHook(
            net.minecraft.world.entity.LivingEntity entity,
            net.minecraft.core.BlockPos pos,
            net.minecraft.world.level.block.state.BlockState state)
            throws ReflectiveOperationException {
        String[] name = new String[1];
        var probe =
                new AllocatingEntityWorldHandler() {
                    @Override
                    public boolean changeRefused(
                            net.minecraft.server.level.ServerLevel level,
                            net.minecraft.world.entity.Entity actor,
                            net.minecraft.core.BlockPos at,
                            net.minecraft.world.level.block.state.BlockState newState,
                            dev.brms.eris.bridge.EntityBlockChange.Kind kind) {
                        StackWalker.getInstance()
                                .walk(frames ->
                                        frames.map(StackWalker.StackFrame::getMethodName)
                                                .filter(n -> n.endsWith("eris$entityDestroy"))
                                                .findFirst())
                                .ifPresent(found -> name[0] = found);
                        return false;
                    }
                };
        EntityWorldMixinSupport.set(probe, null, null);
        net.neoforged.neoforge.event.EventHooks.onEntityDestroyBlock(entity, pos, state);
        EntityWorldMixinSupport.set(null, null, null);
        if (name[0] == null) {
            throw new IllegalStateException("The destroy hook never asked");
        }
        var type =
                java.lang.invoke.MethodType.methodType(
                        boolean.class,
                        boolean.class,
                        net.minecraft.world.entity.LivingEntity.class,
                        net.minecraft.core.BlockPos.class,
                        net.minecraft.world.level.block.state.BlockState.class);
        return java.lang.invoke.MethodHandles.privateLookupIn(
                        net.neoforged.neoforge.event.EventHooks.class,
                        java.lang.invoke.MethodHandles.lookup())
                .findStatic(net.neoforged.neoforge.event.EventHooks.class, name[0], type);
    }

    /** The control of the entity world measurement: one 16 B object per question, no refusal. */
    private static class AllocatingEntityWorldHandler implements EntityWorldMixinSupport.Handler {
        @Override
        public boolean changeRefused(
                net.minecraft.server.level.ServerLevel level,
                net.minecraft.world.entity.Entity entity,
                net.minecraft.core.BlockPos pos,
                net.minecraft.world.level.block.state.BlockState newState,
                dev.brms.eris.bridge.EntityBlockChange.Kind kind) {
            sink = new Object();
            return false;
        }

        @Override
        public boolean useRefused(
                net.minecraft.server.level.ServerLevel level,
                net.minecraft.world.entity.Entity entity,
                net.minecraft.core.BlockPos pos) {
            sink = new Object();
            return false;
        }

        @Override
        public net.minecraft.world.level.block.state.BlockState formed(
                net.minecraft.server.level.ServerLevel level,
                net.minecraft.world.entity.Entity entity,
                net.minecraft.core.BlockPos pos,
                net.minecraft.world.level.block.state.BlockState proposed) {
            sink = new Object();
            return proposed;
        }
    }

    /** The control of the fire measurement: one 16 B object per question, and no refusal. */
    private static class AllocatingFireHandler implements FireMixinSupport.Handler {
        @Override
        public boolean igniteRefused(
                net.minecraft.server.level.ServerLevel level,
                net.minecraft.core.BlockPos pos,
                dev.brms.eris.bridge.BlockIgnite.Cause cause,
                net.minecraft.core.BlockPos source,
                net.minecraft.world.entity.Entity entity) {
            sink = new Object();
            return false;
        }

        @Override
        public boolean spread(
                net.minecraft.server.level.ServerLevel level,
                net.minecraft.core.BlockPos target,
                net.minecraft.world.level.block.state.BlockState state,
                int flags,
                net.minecraft.core.BlockPos source) {
            sink = new Object();
            return true;
        }

        @Override
        public boolean burnRefused(
                net.minecraft.server.level.ServerLevel level,
                net.minecraft.core.BlockPos pos,
                net.minecraft.core.Direction face) {
            sink = new Object();
            return false;
        }
    }

    /**
     * ADR-037: with no plugin messaging, the custom payload codec Mixin, the {@code
     * isModdedPayload} value hook and the registration tails must add nothing to what the game
     * allocates. Measured against the same calls with {@code CustomPayloadCodecMixin}, {@code
     * NetworkRegistryMixin} and {@code ServerCommonPacketListenerImplPayloadMixin} left out of the
     * run.
     */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void pluginMessagingAllocatesNothingWithoutPlugins(GameTestHelper helper) {
        Runnable restore = suspendPlugins();
        boolean messaging = PlatformHooks.MESSAGING.active();
        PlatformHooks.MESSAGING.setActive(false);
        ServerPlayer player = player(helper);
        try {
            net.minecraft.resources.ResourceLocation id =
                    net.neoforged.neoforge.network.payload.MinecraftRegisterPayload.ID;
            Runnable codec =
                    () ->
                            net.neoforged.neoforge.network.registration.NetworkRegistry.getCodec(
                                    id,
                                    net.minecraft.network.ConnectionProtocol.PLAY,
                                    PacketFlow.SERVERBOUND);
            long[] codecStats = perCall(codec);
            System.out.println("ERIS-ALLOC-CALL getCodec " + describe(codecStats));

            // The encode of a custom payload, into one buffer that is cleared each time.
            var encoded =
                    new net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket(
                            new net.minecraft.network.protocol.common.custom.BrandPayload("eris"));
            var buffer =
                    new net.minecraft.network.RegistryFriendlyByteBuf(
                            io.netty.buffer.Unpooled.buffer(256),
                            helper.getLevel().registryAccess(),
                            net.neoforged.neoforge.network.connection.ConnectionType.OTHER);
            Runnable encode =
                    () -> {
                        buffer.clear();
                        net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket
                                .GAMEPLAY_STREAM_CODEC
                                .encode(buffer, encoded);
                    };
            long[] encodeStats = perCall(encode);
            System.out.println("ERIS-ALLOC-CALL encode " + describe(encodeStats));

            var brand =
                    new net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket(
                            new net.minecraft.network.protocol.common.custom.BrandPayload("x"));
            long[] payloadStats = perCall(() -> player.connection.handleCustomPayload(brand));
            System.out.println("ERIS-ALLOC-CALL handleCustomPayload " + describe(payloadStats));

            java.util.Set<net.minecraft.resources.ResourceLocation> none = java.util.Set.of(id);
            var connection = player.connection.getConnection();
            long[] registerStats =
                    perCall(() ->
                            net.neoforged.neoforge.network.registration.NetworkRegistry
                                    .onMinecraftRegister(connection, none));
            System.out.println("ERIS-ALLOC-CALL onMinecraftRegister " + describe(registerStats));
            // The register hook reads 0 or 24 B/call from run to run WITH and WITHOUT the Mixin
            // (NeoForge's HashSet.addAll iterator is scalar-replaced or not depending on the JIT),
            // so
            // the budget is that one iterator; the empty set is printed for the record.
            System.out.println(
                    "ERIS-ALLOC-CALL onMinecraftRegister(empty) "
                            + describe(
                                    perCall(() ->
                                            net.neoforged.neoforge.network.registration
                                                    .NetworkRegistry.onMinecraftRegister(
                                                    connection, java.util.Set.of()))));
            if (codecStats[2] > MESSAGING_CODEC_BUDGET_BYTES) {
                helper.fail("getCodec allocates " + codecStats[2] + " B/call");
            }
            if (encodeStats[2] > MESSAGING_ENCODE_BUDGET_BYTES) {
                helper.fail("encoding a custom payload allocates " + encodeStats[2] + " B/call");
            }
            if (payloadStats[2] > MESSAGING_PAYLOAD_BUDGET_BYTES) {
                helper.fail("handleCustomPayload allocates " + payloadStats[2] + " B/call");
            }
            if (registerStats[2] > MESSAGING_REGISTER_BUDGET_BYTES) {
                helper.fail("onMinecraftRegister allocates " + registerStats[2] + " B/call");
            }
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
            PlatformHooks.MESSAGING.setActive(messaging);
            restore.run();
        }
        helper.succeed();
    }

    /** ADR-037: the codec and payload hooks add nothing (0 B/call with and without the Mixin). */
    static final long MESSAGING_CODEC_BUDGET_BYTES = 0;

    static final long MESSAGING_PAYLOAD_BUDGET_BYTES = 0;
    static final long MESSAGING_ENCODE_BUDGET_BYTES = 480;
    static final long MESSAGING_REGISTER_BUDGET_BYTES = 24;

    /** A handle on a merged handler with the receiver and reference types widened to these. */
    private static java.lang.invoke.MethodHandle widened(
            Class<?> target, String name, Class<?> returns, Class<?>... parameters)
            throws ReflectiveOperationException {
        return merged(target, name)
                .asType(java.lang.invoke.MethodType.methodType(returns, parameters));
    }

    /** Every game mode, food and health handler, each allocating one 16 B object. */
    private static class AllocatingStateHandler
            implements dev.brms.eris.mc1211.platform.PlayerStateMixinSupport.GameModes,
                    dev.brms.eris.mc1211.platform.PlayerStateMixinSupport.Food,
                    dev.brms.eris.mc1211.platform.PlayerStateMixinSupport.Heals {

        @Override
        public void cause(ServerPlayer player, dev.brms.eris.bridge.GameModeChange.Cause cause) {
            sink = new Object();
        }

        @Override
        public void claim(
                net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerChangeGameModeEvent e,
                ServerPlayer player) {
            sink = new Object();
        }

        @Override
        public boolean refused(
                net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerChangeGameModeEvent e,
                ServerPlayer player,
                net.minecraft.world.level.GameType result) {
            sink = new Object();
            return false;
        }

        @Override
        public void unchanged() {
            sink = new Object();
        }

        @Override
        public void claim(net.neoforged.neoforge.event.entity.living.LivingHealEvent event) {
            sink = new Object();
        }

        @Override
        public void forget(net.minecraft.world.entity.LivingEntity entity) {
            sink = new Object();
        }

        @Override
        public int decide(ServerPlayer player, int proposed, net.minecraft.world.item.ItemStack i) {
            sink = new Object();
            return UNCHANGED;
        }

        @Override
        public void cause(
                net.minecraft.world.entity.LivingEntity entity,
                dev.brms.eris.bridge.HealthRegain.Cause cause,
                boolean fast) {
            sink = new Object();
        }

        @Override
        public float amount(
                net.neoforged.neoforge.event.entity.living.LivingHealEvent event, float amount) {
            sink = new Object();
            return amount;
        }
    }

    /** The name of the merged {@code Player} handler on the stack while {@code site} asks. */
    private static String mergedName(String suffix, Runnable site) {
        String[] found = new String[1];
        Runnable look =
                () ->
                        found[0] =
                                StackWalker.getInstance()
                                        .walk(frames ->
                                                frames.map(StackWalker.StackFrame::getMethodName)
                                                        .filter(n -> n.endsWith(suffix))
                                                        .findFirst()
                                                        .orElse(found[0]));
        var handler =
                new AllocatingStateHandler() {
                    @Override
                    public int decide(
                            ServerPlayer player,
                            int proposed,
                            net.minecraft.world.item.ItemStack item) {
                        look.run();
                        return UNCHANGED;
                    }

                    @Override
                    public void cause(
                            net.minecraft.world.entity.LivingEntity entity,
                            dev.brms.eris.bridge.HealthRegain.Cause cause,
                            boolean fast) {
                        look.run();
                    }

                    @Override
                    public float amount(
                            net.neoforged.neoforge.event.entity.living.LivingHealEvent event,
                            float amount) {
                        look.run();
                        return amount;
                    }

                    @Override
                    public void claim(
                            net.neoforged.neoforge.event.entity.living.LivingHealEvent event) {
                        look.run();
                    }

                    @Override
                    public void forget(net.minecraft.world.entity.LivingEntity entity) {}
                };
        dev.brms.eris.mc1211.platform.PlayerStateMixinSupport.set(null, handler, handler);
        try {
            site.run();
        } finally {
            dev.brms.eris.mc1211.platform.PlayerStateMixinSupport.set(null, null, null);
        }
        if (found[0] == null) {
            throw new IllegalStateException("no merged " + suffix + " was called");
        }
        return found[0];
    }

    private static java.lang.invoke.MethodHandle ofPlayer(
            String name, Class<?> returns, Class<?>... parameters)
            throws ReflectiveOperationException {
        Class<?> player = net.minecraft.world.entity.player.Player.class;
        return java.lang.invoke.MethodHandles.privateLookupIn(
                        player, java.lang.invoke.MethodHandles.lookup())
                .findVirtual(
                        player, name, java.lang.invoke.MethodType.methodType(returns, parameters));
    }

    private static Class<?> effectClass(String simpleName) throws ClassNotFoundException {
        return Class.forName("net.minecraft.world.effect." + simpleName);
    }

    /**
     * ADR-043 section 10: every game mode, food and health hook, measured on the merged method
     * alone, with no plugin allocates 0 B. The control installs a handler that allocates one 16 B
     * object, which must be seen through every hook. Run also with C1 only.
     */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void playerStateHooksAllocateNothingWithoutPlugins(GameTestHelper helper)
            throws Throwable {
        Runnable restore = suspendPlugins();
        ServerPlayer player = player(helper);
        try {
            var playerType = net.minecraft.world.entity.player.Player.class;
            var livingType = net.minecraft.world.entity.LivingEntity.class;
            var dataType = net.minecraft.world.food.FoodData.class;
            var modeType = net.minecraft.world.level.GameType.class;
            var foodType = net.minecraft.world.food.FoodProperties.class;
            var stackType = net.minecraft.world.item.ItemStack.class;
            var effectType = net.minecraft.world.effect.MobEffect.class;
            var data = player.getFoodData();
            var creative = net.minecraft.world.level.GameType.CREATIVE;
            var survival = net.minecraft.world.level.GameType.SURVIVAL;
            var bread =
                    new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BREAD);
            var breadFood = bread.getFoodProperties(player);
            var listener = player.connection;
            var wither = net.minecraft.world.entity.EntityType.WITHER.create(helper.getLevel());
            var skull =
                    new net.minecraft.world.entity.projectile.WitherSkull(
                            net.minecraft.world.entity.EntityType.WITHER_SKULL, helper.getLevel());
            var regeneration = net.minecraft.world.effect.MobEffects.REGENERATION.value();
            var instant = net.minecraft.world.effect.MobEffects.HEAL.value();
            var saturation = net.minecraft.world.effect.MobEffects.SATURATION.value();

            java.util.Map<String, HookCall> calls = new java.util.LinkedHashMap<>();

            var modeEventType =
                    net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerChangeGameModeEvent
                            .class;
            var modeEvent =
                    new net.neoforged.neoforge.event.entity.player.PlayerEvent
                            .PlayerChangeGameModeEvent(player, survival, creative);
            var common = net.neoforged.neoforge.common.CommonHooks.class;
            var modeAsked = widened(common, "eris$modeAsked", modeEventType, modeEventType);
            calls.put(
                    "game mode asked",
                    () -> {
                        var got =
                                (net.neoforged.neoforge.event.entity.player.PlayerEvent
                                                .PlayerChangeGameModeEvent)
                                        modeAsked.invokeExact(modeEvent);
                        intSink = got.getNewGameMode().getId();
                    });
            var mode = widened(common, "eris$gameMode", modeType, modeType, modeEventType);
            calls.put(
                    "game mode",
                    () -> {
                        var got =
                                (net.minecraft.world.level.GameType)
                                        mode.invokeExact(creative, modeEvent);
                        intSink = got.getId();
                    });
            var same = widened(common, "eris$modeUnchanged", modeType, modeType, playerType);
            calls.put(
                    "game mode unchanged",
                    () -> {
                        var got =
                                (net.minecraft.world.level.GameType)
                                        same.invokeExact(
                                                creative,
                                                (net.minecraft.world.entity.player.Player) player);
                        intSink = got.getId();
                    });
            for (String[] command :
                    new String[][] {
                        {"net.minecraft.server.commands.GameModeCommand", "eris$commandCause"},
                        {
                            "net.minecraft.server.commands.DefaultGameModeCommands",
                            "eris$defaultCause"
                        }
                    }) {
                var cause =
                        widened(
                                Class.forName(command[0]),
                                command[1],
                                ServerPlayer.class,
                                ServerPlayer.class,
                                modeType);
                calls.put(
                        command[1],
                        () -> {
                            var got = (ServerPlayer) cause.invokeExact(player, creative);
                            intSink = got.getId();
                        });
            }
            var hardcore =
                    widened(
                            net.minecraft.server.network.ServerGamePacketListenerImpl.class,
                            "eris$hardcoreCause",
                            ServerPlayer.class,
                            Object.class,
                            ServerPlayer.class,
                            modeType);
            calls.put(
                    "hardcore",
                    () -> {
                        var got =
                                (ServerPlayer)
                                        hardcore.invokeExact((Object) listener, player, creative);
                        intSink = got.getId();
                    });

            // Player cannot be listed with getDeclaredMethods on a dedicated server (a client
            // type in one signature): the merged names are read from a real call of each site.
            var meal =
                    ofPlayer(
                            mergedName(
                                    "eris$itemMeal",
                                    () -> player.eat(helper.getLevel(), bread.copy(), breadFood)),
                            boolean.class,
                            dataType,
                            foodType,
                            stackType);
            calls.put(
                    "item meal",
                    () -> {
                        intSink =
                                (boolean)
                                                meal.invokeExact(
                                                        (net.minecraft.world.entity.player.Player)
                                                                player,
                                                        data,
                                                        breadFood,
                                                        bread)
                                        ? 1
                                        : 0;
                    });
            var cake =
                    widened(
                            net.minecraft.world.level.block.CakeBlock.class,
                            "eris$cake",
                            boolean.class,
                            dataType,
                            int.class,
                            float.class,
                            playerType);
            calls.put(
                    "cake",
                    () -> {
                        intSink =
                                (boolean)
                                                cake.invokeExact(
                                                        data,
                                                        2,
                                                        0.1f,
                                                        (net.minecraft.world.entity.player.Player)
                                                                player)
                                        ? 1
                                        : 0;
                    });
            var effect =
                    widened(
                            effectClass("SaturationMobEffect"),
                            "eris$saturation",
                            boolean.class,
                            effectType,
                            dataType,
                            int.class,
                            float.class,
                            livingType);
            calls.put(
                    "saturation",
                    () -> {
                        intSink =
                                (boolean)
                                                effect.invokeExact(
                                                        saturation,
                                                        data,
                                                        1,
                                                        1.0f,
                                                        (net.minecraft.world.entity.LivingEntity)
                                                                player)
                                        ? 1
                                        : 0;
                    });
            var exhaustion =
                    widened(
                            dataType,
                            "eris$exhaustion",
                            int.class,
                            dataType,
                            int.class,
                            playerType);
            calls.put(
                    "exhaustion",
                    () -> {
                        intSink =
                                (int)
                                        exhaustion.invokeExact(
                                                data,
                                                9,
                                                (net.minecraft.world.entity.player.Player) player);
                    });

            // EventHooks cannot be listed either: the name comes from a real heal.
            var events = net.neoforged.neoforge.event.EventHooks.class;
            var healEventType = net.neoforged.neoforge.event.entity.living.LivingHealEvent.class;
            var healEvent =
                    new net.neoforged.neoforge.event.entity.living.LivingHealEvent(player, 1.0f);
            var heal =
                    java.lang.invoke.MethodHandles.privateLookupIn(
                                    events, java.lang.invoke.MethodHandles.lookup())
                            .findStatic(
                                    events,
                                    mergedName("eris$regain", () -> player.heal(1.0f)),
                                    java.lang.invoke.MethodType.methodType(
                                            float.class, float.class, healEventType));
            var healAsked =
                    java.lang.invoke.MethodHandles.privateLookupIn(
                                    events, java.lang.invoke.MethodHandles.lookup())
                            .findStatic(
                                    events,
                                    mergedName("eris$healAsked", () -> player.heal(1.0f)),
                                    java.lang.invoke.MethodType.methodType(
                                            healEventType, healEventType));
            calls.put(
                    "heal",
                    () -> {
                        intSink = (int) (float) heal.invokeExact(1.0f, healEvent);
                    });
            calls.put(
                    "heal asked",
                    () -> {
                        var got =
                                (net.neoforged.neoforge.event.entity.living.LivingHealEvent)
                                        healAsked.invokeExact(healEvent);
                        intSink = (int) got.getAmount();
                    });
            for (String name : new String[] {"eris$saturatedCause", "eris$satiatedCause"}) {
                var cause = widened(dataType, name, playerType, dataType, playerType, float.class);
                calls.put(
                        name,
                        () -> {
                            var got =
                                    (net.minecraft.world.entity.player.Player)
                                            cause.invokeExact(
                                                    data,
                                                    (net.minecraft.world.entity.player.Player)
                                                            player,
                                                    1.0f);
                            intSink = got.getId();
                        });
            }
            var server = helper.getLevel().getServer();
            var difficulty = helper.getLevel().getDifficulty();
            String peacefulName;
            try {
                server.setDifficulty(net.minecraft.world.Difficulty.PEACEFUL, true);
                peacefulName =
                        mergedName(
                                "eris$peacefulCause",
                                () -> {
                                    player.setHealth(10);
                                    player.tickCount = 20;
                                    player.aiStep();
                                });
            } finally {
                server.setDifficulty(difficulty, true);
            }
            var peaceful = ofPlayer(peacefulName, playerType, playerType, float.class);
            calls.put(
                    "peaceful",
                    () -> {
                        var got =
                                (net.minecraft.world.entity.player.Player)
                                        peaceful.invokeExact(
                                                (net.minecraft.world.entity.player.Player) player,
                                                (net.minecraft.world.entity.player.Player) player,
                                                1.0f);
                        intSink = got.getId();
                    });
            Object[][] effects = {
                {"RegenerationMobEffect", "eris$regenerationCause", regeneration},
                {"HealOrHarmMobEffect", "eris$appliedCause", instant},
                {"HealOrHarmMobEffect", "eris$instantCause", instant}
            };
            for (Object[] row : effects) {
                var cause =
                        widened(
                                effectClass((String) row[0]),
                                (String) row[1],
                                livingType,
                                effectType,
                                livingType,
                                float.class);
                var self = (net.minecraft.world.effect.MobEffect) row[2];
                calls.put(
                        (String) row[1],
                        () -> {
                            var got =
                                    (net.minecraft.world.entity.LivingEntity)
                                            cause.invokeExact(
                                                    self,
                                                    (net.minecraft.world.entity.LivingEntity)
                                                            player,
                                                    1.0f);
                            intSink = got.getId();
                        });
            }
            var witherType = net.minecraft.world.entity.boss.wither.WitherBoss.class;
            for (String name : new String[] {"eris$chargeCause", "eris$regenerationCause"}) {
                var cause =
                        widened(witherType, name, witherType, witherType, witherType, float.class);
                calls.put(
                        "wither " + name,
                        () -> {
                            var got =
                                    (net.minecraft.world.entity.boss.wither.WitherBoss)
                                            cause.invokeExact(wither, wither, 1.0f);
                            intSink = got.getId();
                        });
            }
            var skullType = net.minecraft.world.entity.projectile.WitherSkull.class;
            var kill =
                    widened(
                            skullType,
                            "eris$killCause",
                            livingType,
                            skullType,
                            livingType,
                            float.class);
            calls.put(
                    "skull",
                    () -> {
                        var got =
                                (net.minecraft.world.entity.LivingEntity)
                                        kill.invokeExact(
                                                skull,
                                                (net.minecraft.world.entity.LivingEntity) player,
                                                1.0f);
                        intSink = got.getId();
                    });

            java.util.List<String> failures = new java.util.ArrayList<>();
            for (var entry : calls.entrySet()) {
                long idle = smallestRound(entry.getValue());
                System.out.println(
                        "ERIS-ALLOC state "
                                + entry.getKey()
                                + " idle bytes="
                                + idle
                                + "/"
                                + PER_CALL_SAMPLES);
                if (idle != 0) {
                    failures.add(entry.getKey() + " allocates " + idle + " B with no plugin");
                }
            }
            var control = new AllocatingStateHandler();
            dev.brms.eris.mc1211.platform.PlayerStateMixinSupport.set(control, control, control);
            for (var entry : calls.entrySet()) {
                long read = smallestRound(entry.getValue()) / PER_CALL_SAMPLES;
                System.out.println(
                        "ERIS-ALLOC state " + entry.getKey() + " control bytes/call=" + read);
                if (read != 16) {
                    failures.add(entry.getKey() + " control reads " + read + " B/call");
                }
            }
            if (!failures.isEmpty()) {
                helper.fail(String.join("; ", failures));
            }
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
            restore.run();
        }
        helper.succeed();
    }

    /**
     * ADR-052: the target hooks, measured on the merged method alone, with no plugin allocate 0 B;
     * with a listener, a note and a decision on an unchanged target allocate 0 B too ({@code
     * TargetGoal#canContinueToUse} asks all the time). The control handler allocates 16 B.
     */
    @GameTest(template = "empty", batch = "eris_alloc")
    @SuppressWarnings("try") // a subscription is held open, not called
    public static void mobTargetHooksAllocateNothingWithoutPlugins(GameTestHelper helper)
            throws Throwable {
        Runnable restore = suspendPlugins();
        var before = dev.brms.eris.mc1211.platform.TargetMixinSupport.handler();
        dev.brms.eris.mc1211.platform.TargetMixinSupport.set(null);
        ErisGameBridge bridge = null;
        try {
            var level = helper.getLevel();
            var zombie = net.minecraft.world.entity.EntityType.ZOMBIE.create(level);
            var cow = net.minecraft.world.entity.EntityType.COW.create(level);
            var goat = net.minecraft.world.entity.EntityType.GOAT.create(level);
            var goal = new net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal(zombie);
            var tempt =
                    new net.minecraft.world.entity.ai.goal.TemptGoal(
                            cow, 1.0, stack -> false, false);
            var sensor = new net.minecraft.world.entity.ai.sensing.TemptingSensor(stack -> false);
            var event =
                    new net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent(
                            zombie,
                            null,
                            net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent
                                    .LivingTargetType.MOB_TARGET);

            var decide = changeTargetHook(zombie);
            var note =
                    merged(
                            net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal.class,
                            "eris$hurtBy");
            var goalTempt =
                    merged(net.minecraft.world.entity.ai.goal.TemptGoal.class, "eris$tempt");
            var sensorTempt =
                    merged(
                            net.minecraft.world.entity.ai.sensing.TemptingSensor.class,
                            "eris$tempt");

            java.util.Map<String, HookCall> calls = new java.util.LinkedHashMap<>();
            calls.put(
                    "change",
                    () -> {
                        sink =
                                (net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent)
                                        decide.invokeExact(event);
                    });
            calls.put(
                    "goal note",
                    () -> {
                        sink =
                                (net.minecraft.world.entity.Mob)
                                        note.invokeExact(
                                                goal,
                                                (net.minecraft.world.entity.Mob) zombie,
                                                (net.minecraft.world.entity.LivingEntity) cow);
                    });
            calls.put(
                    "tempt goal",
                    () -> {
                        sink =
                                (net.minecraft.world.entity.player.Player)
                                        goalTempt.invokeExact(
                                                tempt,
                                                (net.minecraft.world.entity.player.Player) null);
                    });
            calls.put(
                    "tempting sensor",
                    () -> {
                        intSink =
                                (boolean)
                                                sensorTempt.invokeExact(
                                                        sensor,
                                                        goat.getBrain(),
                                                        (net.minecraft.world.entity.ai.memory
                                                                                .MemoryModuleType<
                                                                        ?>)
                                                                null,
                                                        (Object) Boolean.TRUE,
                                                        (net.minecraft.world.entity.PathfinderMob)
                                                                goat)
                                        ? 1
                                        : 0;
                    });

            java.util.List<String> failures = new java.util.ArrayList<>();
            for (var entry : calls.entrySet()) {
                long idle = smallestRound(entry.getValue());
                System.out.println(
                        "ERIS-ALLOC mob target "
                                + entry.getKey()
                                + " idle bytes="
                                + idle
                                + "/"
                                + PER_CALL_SAMPLES);
                if (idle != 0) {
                    failures.add(entry.getKey() + " allocates " + idle + " B with no plugin");
                }
            }

            // With a listener: the real bridge handler, a note and an unchanged target.
            bridge = new ErisGameBridge(level.getServer(), System.getLogger("eris-alloc"));
            try (var listening =
                    bridge.entityHooks()
                            .entityState()
                            .target()
                            .subscribe((dev.brms.eris.bridge.EntityTarget e) -> {})) {
                var handler = dev.brms.eris.mc1211.platform.TargetMixinSupport.handler();
                HookCall unchanged =
                        () -> {
                            dev.brms.eris.mc1211.platform.TargetMixinSupport.note(
                                    zombie,
                                    null,
                                    dev.brms.eris.bridge.EntityTarget.Reason.CLOSEST_ENTITY);
                            handler.decide(event);
                        };
                long kept = smallestRound(unchanged);
                System.out.println(
                        "ERIS-ALLOC mob target unchanged with a listener bytes="
                                + kept
                                + "/"
                                + PER_CALL_SAMPLES);
                if (kept != 0) {
                    failures.add("an unchanged target allocates " + kept + " B");
                }
                // A change: measured and printed, the baseline of ADR-052.
                helper.getLevel().addFreshEntity(cow);
                helper.getLevel().addFreshEntity(zombie);
                var changed =
                        new net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent(
                                zombie,
                                cow,
                                net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent
                                        .LivingTargetType.MOB_TARGET);
                HookCall change = () -> handler.decide(changed);
                long bytes = smallestRound(change) / PER_CALL_SAMPLES;
                long start = System.nanoTime();
                for (int i = 0; i < PER_CALL_SAMPLES; i++) {
                    change.run();
                }
                System.out.println(
                        "ERIS-ALLOC mob target change with an empty listener bytes/call="
                                + bytes
                                + " ns/call="
                                + (System.nanoTime() - start) / PER_CALL_SAMPLES);
                cow.discard();
                zombie.discard();
                // TEMPT repeats while an animal follows a player.
                ServerPlayer tempter = player(helper);
                try {
                    HookCall follow = () -> sink = handler.tempted(cow, tempter);
                    long temptBytes = smallestRound(follow) / PER_CALL_SAMPLES;
                    long temptStart = System.nanoTime();
                    for (int j = 0; j < PER_CALL_SAMPLES; j++) {
                        follow.run();
                    }
                    System.out.println(
                            "ERIS-ALLOC mob target tempt with an empty listener bytes/call="
                                    + temptBytes
                                    + " ns/call="
                                    + (System.nanoTime() - temptStart) / PER_CALL_SAMPLES);
                    if (temptBytes > 400) {
                        failures.add("a temptation allocates " + temptBytes + " B");
                    }
                } finally {
                    helper.getLevel().getServer().getPlayerList().remove(tempter);
                }
                if (bytes > 400) {
                    failures.add("a target event allocates " + bytes + " B");
                }
            }

            dev.brms.eris.mc1211.platform.TargetMixinSupport.set(new AllocatingTargetHandler());
            long control = smallestRound(calls.get("change")) / PER_CALL_SAMPLES;
            System.out.println("ERIS-ALLOC mob target control bytes/call=" + control);
            if (control != 16) {
                failures.add("the control reads " + control + " B/call");
            }
            if (!failures.isEmpty()) {
                helper.fail(String.join("; ", failures));
            }
        } finally {
            dev.brms.eris.mc1211.platform.TargetMixinSupport.set(before);
            dev.brms.eris.mc1211.platform.TargetMixinSupport.clearNotes();
            if (bridge != null) {
                bridge.close();
            }
            restore.run();
        }
        helper.succeed();
    }

    private static class AllocatingTargetHandler
            implements dev.brms.eris.mc1211.platform.TargetMixinSupport.Handler {
        @Override
        public void decide(
                net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent event) {
            sink = new Object();
        }

        @Override
        public net.minecraft.world.entity.player.Player tempted(
                net.minecraft.world.entity.Mob mob,
                net.minecraft.world.entity.player.Player player) {
            return player;
        }

        @Override
        public boolean remembers(
                net.minecraft.world.entity.Mob mob,
                net.minecraft.world.entity.ai.Brain<?> brain,
                net.minecraft.world.entity.player.Player player) {
            return true;
        }
    }

    /** The merged hook of {@code CommonHooks}, named by a real call of its site. */
    private static java.lang.invoke.MethodHandle changeTargetHook(
            net.minecraft.world.entity.LivingEntity entity) throws ReflectiveOperationException {
        String[] name = {null};
        dev.brms.eris.mc1211.platform.TargetMixinSupport.set(
                new AllocatingTargetHandler() {
                    @Override
                    public void decide(
                            net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent
                                    event) {
                        name[0] = frameEndingWith("eris$target", name[0]);
                    }
                });
        net.neoforged.neoforge.common.CommonHooks.onLivingChangeTarget(
                entity,
                null,
                net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent.LivingTargetType
                        .MOB_TARGET);
        dev.brms.eris.mc1211.platform.TargetMixinSupport.set(null);
        if (name[0] == null) {
            throw new IllegalStateException("the CommonHooks hook did not run");
        }
        Class<?> hooks = net.neoforged.neoforge.common.CommonHooks.class;
        Class<?> event = net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent.class;
        return java.lang.invoke.MethodHandles.privateLookupIn(
                        hooks, java.lang.invoke.MethodHandles.lookup())
                .findStatic(hooks, name[0], java.lang.invoke.MethodType.methodType(event, event));
    }

    /**
     * ADR-071 track B2: the effect tick of a living entity, a refresh of an effect it has (beacons
     * repeat that) and a tick of a lingering cloud with its victim noted, without plugins. The
     * budgets are the game's own figures, measured with the effect Mixins left out.
     */
    @GameTest(template = "empty", batch = "eris_alloc")
    public static void effectHooksAllocateNothingWithoutPlugins(GameTestHelper helper)
            throws Throwable {
        var saved = dev.brms.eris.mc1211.platform.EffectMixinSupport.handler();
        dev.brms.eris.mc1211.platform.EffectMixinSupport.set(null);
        var cow = helper.spawn(net.minecraft.world.entity.EntityType.COW, 2, 2, 2);
        cow.setNoAi(true);
        var cloud =
                new net.minecraft.world.entity.AreaEffectCloud(
                        helper.getLevel(), cow.getX(), cow.getY(), cow.getZ());
        try {
            cloud.setRadius(2.0F);
            cloud.setWaitTime(0);
            cloud.addEffect(
                    new net.minecraft.world.effect.MobEffectInstance(
                            net.minecraft.world.effect.MobEffects.GLOWING, 2_000_000));
            cloud.tickCount = 5;
            cow.addEffect(
                    new net.minecraft.world.effect.MobEffectInstance(
                            net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED,
                            net.minecraft.world.effect.MobEffectInstance.INFINITE_DURATION));
            cloud.tick();
            var tick = merged(net.minecraft.world.entity.LivingEntity.class, "tickEffects");
            var refresh =
                    new net.minecraft.world.effect.MobEffectInstance(
                            net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED, 100);
            long ticked =
                    bytesPerCall(() -> {
                        try {
                            tick.invokeExact((net.minecraft.world.entity.LivingEntity) cow);
                        } catch (Throwable t) {
                            throw new AssertionError(t);
                        }
                    });
            requireBudget(helper, "effect tick", ticked, EFFECT_TICK_BUDGET_BYTES);
            requireBudget(
                    helper,
                    "effect refresh",
                    bytesPerCall(() -> booleanSink = cow.addEffect(refresh)),
                    EFFECT_REFRESH_BUDGET_BYTES);
            requireBudget(helper, "cloud tick", bytesPerCall(cloud::tick), CLOUD_TICK_BUDGET_BYTES);
        } finally {
            dev.brms.eris.mc1211.platform.EffectMixinSupport.set(saved);
            cloud.discard();
            cow.discard();
        }
        helper.succeed();
    }
}
