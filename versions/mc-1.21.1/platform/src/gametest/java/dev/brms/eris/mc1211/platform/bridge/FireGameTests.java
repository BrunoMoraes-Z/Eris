// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.BlockBurn;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockHooks;
import dev.brms.eris.bridge.BlockIgnite;
import dev.brms.eris.bridge.BlockSpread;
import dev.brms.eris.bridge.MachineIdentity;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.FireMixinSupport;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.OrderProbe;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.ScriptedRandom;
import dev.brms.eris.mc1211.platform.TestModBlocks;
import io.netty.channel.embedded.EmbeddedChannel;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.projectile.SmallFireball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * In-game tests of the fire hooks of ADR-039: ignite, burn and spread, at every ignition source.
 * Hooks are global, so the tests run in their own batch, keep to their own blocks and take the fire
 * away again before they return.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class FireGameTests {

    private static final String BATCH = "eris_fire";
    private static final String OVERWORLD = "minecraft:overworld";

    private FireGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static BlockHooks hooks(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge.blocks().hooks();
    }

    /** The cells a test may change, all cleared again. */
    private static void clear(GameTestHelper helper, BlockPos origin) {
        ServerLevel level = helper.getLevel();
        for (BlockPos pos :
                BlockPos.betweenClosed(origin.offset(-2, -1, -2), origin.offset(2, 6, 2))) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2 | 16);
        }
    }

    private static boolean fireTick(ServerLevel level, boolean on) {
        var rule = level.getGameRules().getRule(GameRules.RULE_DOFIRETICK);
        boolean before = rule.get();
        rule.set(on, level.getServer());
        return before;
    }

    /**
     * A fire on netherrack with one plank three blocks above: the fire itself stays (netherrack is
     * a fire source), nothing beside it can burn, and the air around the plank can catch.
     */
    private static BlockPos spreadScene(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos fire = helper.absolutePos(new BlockPos(2, 2, 2));
        clear(helper, fire);
        level.setBlock(fire.below(), Blocks.NETHERRACK.defaultBlockState(), 2 | 16);
        level.setBlock(fire.above(3), Blocks.OAK_PLANKS.defaultBlockState(), 2 | 16);
        level.setBlock(fire, Blocks.FIRE.defaultBlockState(), 2 | 16);
        return fire;
    }

    private static ScriptedRandom tickFire(GameTestHelper helper, BlockPos fire) {
        ServerLevel level = helper.getLevel();
        boolean before = fireTick(level, true);
        ScriptedRandom random = new ScriptedRandom();
        try {
            level.getBlockState(fire).tick(level, fire, random);
        } finally {
            fireTick(level, before);
        }
        return random;
    }

    private static List<BlockPos> firesBut(GameTestHelper helper, BlockPos fire) {
        List<BlockPos> found = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(fire.offset(-2, -1, -2), fire.offset(2, 6, 2))) {
            if (!pos.equals(fire) && helper.getLevel().getBlockState(pos).is(Blocks.FIRE)) {
                found.add(pos.immutable());
            }
        }
        return found;
    }

    /**
     * The order against another mod that wraps the same spread {@code setBlock} in the shape
     * Supplementaries uses, at a lower and a higher Mixin priority: the Eris condition is decided
     * before either wrap is entered, so a refused spread runs neither (Supplementaries changes the
     * target before it calls on).
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void spreadWrapOrder(GameTestHelper helper) {
        BlockPos fire = spreadScene(helper);
        boolean[] refuse = {false};
        Subscription subscription =
                hooks(helper)
                        .spread()
                        .subscribe((BlockSpread event) -> {
                            OrderProbe.TRACE.add("plugin");
                            event.cancelled(refuse[0]);
                        });
        try {
            OrderProbe.TRACE.clear();
            OrderProbe.FIRE_ARMED = true;
            tickFire(helper, fire);
            require(helper, !firesBut(helper, fire).isEmpty(), "allowed spread placed no fire");
            List<String> allowed = firstCall(OrderProbe.TRACE);
            require(
                    helper,
                    allowed.equals(
                            List.of(
                                    "plugin",
                                    "FireHigh:enter:true",
                                    "FireLow:enter:true",
                                    "FireLow:exit:true",
                                    "FireHigh:exit:true")),
                    "allowed: " + allowed);

            clear(helper, fire);
            spreadScene(helper);
            refuse[0] = true;
            OrderProbe.TRACE.clear();
            tickFire(helper, fire);
            require(helper, firesBut(helper, fire).isEmpty(), "a refused spread placed fire");
            require(
                    helper,
                    !OrderProbe.TRACE.isEmpty()
                            && OrderProbe.TRACE.stream().allMatch("plugin"::equals),
                    "a mod wrap ran for a refused spread: " + OrderProbe.TRACE);
        } finally {
            OrderProbe.FIRE_ARMED = false;
            OrderProbe.TRACE.clear();
            subscription.close();
            clear(helper, fire);
        }
        helper.succeed();
    }

    /** The marks of the first spread of a tick. */
    private static List<String> firstCall(List<String> trace) {
        return List.copyOf(trace.subList(0, Math.min(5, trace.size())));
    }

    // --- the Mixins were applied ------------------------------------------------------------

    private static void applied(GameTestHelper helper, String mixin) {
        require(helper, MixinAudit.isApplied(mixin), mixin + " was not applied");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void fireBlockMixinApplied(GameTestHelper helper) {
        applied(helper, "FireBlockMixin");
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void fluidPlaceMixinApplied(GameTestHelper helper) {
        applied(helper, "FluidPlaceMixin");
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void smallFireballFireMixinApplied(GameTestHelper helper) {
        applied(helper, "SmallFireballFireMixin");
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void lightningBoltFireMixinApplied(GameTestHelper helper) {
        applied(helper, "LightningBoltFireMixin");
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void explosionFireMixinApplied(GameTestHelper helper) {
        applied(helper, "ExplosionFireMixin");
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void flintAndSteelFireMixinApplied(GameTestHelper helper) {
        applied(helper, "FlintAndSteelFireMixin");
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void fireChargeFireMixinApplied(GameTestHelper helper) {
        applied(helper, "FireChargeFireMixin");
    }

    // --- switches ----------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void eachSiteIsSwitchedOnOnlyByItsOwnListeners(GameTestHelper helper) {
        BlockHooks hooks = hooks(helper);
        requireSwitches(helper, false, false, false, "no listener");
        try (Subscription burn = hooks.burn().subscribe(event -> {})) {
            requireSwitches(helper, false, false, true, "burn only");
        }
        try (Subscription spread = hooks.spread().subscribe(event -> {})) {
            requireSwitches(helper, false, true, false, "spread only");
        }
        try (Subscription ignite = hooks.ignite().subscribe(event -> {})) {
            requireSwitches(helper, true, true, false, "ignite only");
        }
        requireSwitches(helper, false, false, false, "after the listeners left");
        helper.succeed();
    }

    private static void requireSwitches(
            GameTestHelper helper, boolean ignite, boolean spreading, boolean burn, String when) {
        require(
                helper,
                (FireMixinSupport.ignite() != null) == ignite
                        && (FireMixinSupport.spreading() != null) == spreading
                        && (FireMixinSupport.burn() != null) == burn,
                "wrong switches with " + when);
    }

    // --- spread ------------------------------------------------------------------------------

    private static BlockCoord coord(BlockPos pos) {
        return new BlockCoord(pos.getX(), pos.getY(), pos.getZ());
    }

    /** The six air cells around the plank above the fire of {@link #spreadScene}. */
    private static Set<BlockCoord> targets(BlockPos fire) {
        Set<BlockCoord> out = new HashSet<>();
        for (Direction direction : Direction.values()) {
            out.add(coord(fire.above(3).relative(direction)));
        }
        return out;
    }

    private static Map<BlockPos, BlockState> snapshot(GameTestHelper helper, BlockPos fire) {
        Map<BlockPos, BlockState> out = new HashMap<>();
        for (BlockPos pos : BlockPos.betweenClosed(fire.offset(-2, -1, -2), fire.offset(2, 6, 2))) {
            out.put(pos.immutable(), helper.getLevel().getBlockState(pos));
        }
        return out;
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void spreadFiresIgniteThenSpreadOncePerTarget(GameTestHelper helper) {
        BlockPos fire = spreadScene(helper);
        Map<BlockCoord, List<String>> seen = new HashMap<>();
        BlockHooks hooks = hooks(helper);
        try {
            // Without a listener, then with listeners that change nothing: the same world and
            // the same rolls.
            ScriptedRandom plain = tickFire(helper, fire);
            Map<BlockPos, BlockState> vanilla = snapshot(helper, fire);
            require(helper, firesBut(helper, fire).size() == 6, "scene: " + firesBut(helper, fire));
            clear(helper, fire);
            spreadScene(helper);
            try (Subscription ignite =
                            hooks.ignite()
                                    .subscribe((BlockIgnite e) -> {
                                        require(
                                                helper,
                                                e.cause() == BlockIgnite.Cause.SPREAD
                                                        && e.source()
                                                                .equals(Optional.of(coord(fire)))
                                                        && e.entity().isEmpty()
                                                        && e.worldKey().equals(OVERWORLD),
                                                "ignite payload at " + e.position());
                                        seen.computeIfAbsent(e.position(), k -> new ArrayList<>())
                                                .add("ignite");
                                    });
                    Subscription spread =
                            hooks.spread()
                                    .subscribe((BlockSpread e) -> {
                                        require(
                                                helper,
                                                e.source().equals(coord(fire))
                                                        && e.newState()
                                                                .startsWith("minecraft:fire["),
                                                "spread payload " + e.newState());
                                        seen.computeIfAbsent(e.position(), k -> new ArrayList<>())
                                                .add("spread");
                                    })) {
                ScriptedRandom listened = tickFire(helper, fire);
                require(
                        helper,
                        snapshot(helper, fire).equals(vanilla),
                        "a passive listener changed");
                require(helper, listened.rolls == plain.rolls, "a passive listener used rolls");
            }
            require(helper, seen.keySet().equals(targets(fire)), "positions " + seen.keySet());
            require(
                    helper,
                    seen.values().stream().allMatch(List.of("ignite", "spread")::equals),
                    "order per position " + seen);
        } finally {
            clear(helper, fire);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void refusedAndEditedSpreadIsHonoured(GameTestHelper helper) {
        BlockPos fire = spreadScene(helper);
        BlockPos noIgnite = fire.offset(-1, 3, 0);
        BlockPos noSpread = fire.offset(1, 3, 0);
        BlockPos edited = fire.offset(0, 3, -1);
        BlockPos garbled = fire.offset(0, 3, 1);
        List<BlockCoord> spreads = new ArrayList<>();
        BlockHooks hooks = hooks(helper);
        try (Subscription ignite =
                        hooks.ignite()
                                .subscribe((BlockIgnite e) ->
                                        e.cancelled(e.position().equals(coord(noIgnite))));
                Subscription spread =
                        hooks.spread()
                                .subscribe((BlockSpread e) -> {
                                    spreads.add(e.position());
                                    if (e.position().equals(coord(noSpread))) {
                                        e.cancelled(true);
                                    } else if (e.position().equals(coord(edited))) {
                                        e.newState("minecraft:stone");
                                    } else if (e.position().equals(coord(garbled))) {
                                        e.newState("minecraft:no_such_block");
                                    }
                                })) {
            tickFire(helper, fire);
            ServerLevel level = helper.getLevel();
            require(helper, level.getBlockState(noIgnite).isAir(), "refused ignite placed");
            require(helper, !spreads.contains(coord(noIgnite)), "spread after a refused ignite");
            require(helper, level.getBlockState(noSpread).isAir(), "refused spread placed");
            require(helper, level.getBlockState(edited).is(Blocks.STONE), "the edit was not set");
            require(helper, level.getBlockState(garbled).is(Blocks.FIRE), "garbled state");
        } finally {
            clear(helper, fire);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void spreadStateIsReadAfterTheIgniteListeners(GameTestHelper helper) {
        BlockPos fire = spreadScene(helper);
        BlockPos target = fire.offset(1, 3, 0);
        ServerLevel level = helper.getLevel();
        try (Subscription ignite =
                hooks(helper)
                        .ignite()
                        .subscribe((BlockIgnite e) -> {
                            if (e.position().equals(coord(target))) {
                                level.setBlock(
                                        target.east(),
                                        Blocks.OAK_PLANKS.defaultBlockState(),
                                        2 | 16);
                            }
                        })) {
            tickFire(helper, fire);
            BlockState placed = level.getBlockState(target);
            require(
                    helper,
                    placed.is(Blocks.FIRE) && placed.getValue(FireBlock.EAST),
                    "the state was captured before the event: " + placed);
        } finally {
            clear(helper, fire);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void modBlockIsSpreadToAndAThrowingListenerFailsOpen(GameTestHelper helper) {
        BlockPos fire = spreadScene(helper);
        helper.getLevel()
                .setBlock(fire.above(3), TestModBlocks.KINDLING.defaultBlockState(), 2 | 16);
        int[] calls = {0};
        try (Subscription spread =
                hooks(helper)
                        .spread()
                        .subscribe((BlockSpread e) -> {
                            calls[0]++;
                            throw new IllegalStateException("test listener");
                        })) {
            tickFire(helper, fire);
            require(helper, calls[0] == 6, "events " + calls[0]);
            require(helper, firesBut(helper, fire).size() == 6, "a throwing listener refused");
        } finally {
            clear(helper, fire);
        }
        helper.succeed();
    }

    // --- burn --------------------------------------------------------------------------------

    /** A fire on netherrack with {@code fuel} on its east side. */
    private static BlockPos burnScene(GameTestHelper helper, BlockState fuel) {
        ServerLevel level = helper.getLevel();
        BlockPos fire = helper.absolutePos(new BlockPos(2, 2, 2));
        clear(helper, fire);
        level.setBlock(fire.below(), Blocks.NETHERRACK.defaultBlockState(), 2 | 16);
        level.setBlock(fire.east(), fuel, 2 | 16);
        level.setBlock(fire, Blocks.FIRE.defaultBlockState(), 2 | 16);
        return fire;
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void burnFiresOnceAndARefusedBurnKeepsTheBlock(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockState planks = Blocks.OAK_PLANKS.defaultBlockState();
        BlockPos fire = burnScene(helper, planks);
        List<BlockBurn> seen = new ArrayList<>();
        boolean[] refuse = {false};
        try {
            tickFire(helper, fire);
            require(helper, !level.getBlockState(fire.east()).is(Blocks.OAK_PLANKS), "no burn");
            try (Subscription burn =
                    hooks(helper)
                            .burn()
                            .subscribe((BlockBurn e) -> {
                                seen.add(e);
                                e.cancelled(refuse[0]);
                            })) {
                burnScene(helper, planks);
                tickFire(helper, fire);
                require(helper, !level.getBlockState(fire.east()).is(Blocks.OAK_PLANKS), "allowed");
                require(helper, seen.size() == 1, "events " + seen.size());
                require(
                        helper,
                        seen.get(0).position().equals(coord(fire.east()))
                                && seen.get(0).source().equals(coord(fire))
                                && seen.get(0).worldKey().equals(OVERWORLD),
                        "burn payload");
                seen.clear();
                refuse[0] = true;
                burnScene(helper, planks);
                tickFire(helper, fire);
                require(helper, level.getBlockState(fire.east()).is(Blocks.OAK_PLANKS), "burned");
                require(helper, seen.size() == 1, "events " + seen.size());
            }
        } finally {
            clear(helper, fire);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void refusedBurnPrimesNoTntAndTellsNoModBlock(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockState tnt = Blocks.TNT.defaultBlockState();
        BlockPos fire = burnScene(helper, tnt);
        AABB around = new AABB(fire).inflate(3);
        boolean[] refuse = {true};
        try (Subscription burn =
                hooks(helper).burn().subscribe((BlockBurn e) -> e.cancelled(refuse[0]))) {
            tickFire(helper, fire);
            require(helper, level.getBlockState(fire.east()).is(Blocks.TNT), "TNT gone");
            require(
                    helper,
                    level.getEntitiesOfClass(PrimedTnt.class, around).isEmpty(),
                    "a refused burn primed TNT");
            refuse[0] = false;
            burnScene(helper, tnt);
            tickFire(helper, fire);
            List<PrimedTnt> primed = level.getEntitiesOfClass(PrimedTnt.class, around);
            require(helper, !primed.isEmpty(), "control: an allowed burn primes TNT");
            primed.forEach(PrimedTnt::discard);

            refuse[0] = true;
            burnScene(helper, TestModBlocks.KINDLING.defaultBlockState());
            TestModBlocks.CAUGHT.set(0);
            tickFire(helper, fire);
            require(helper, TestModBlocks.CAUGHT.get() == 0, "the mod block reacted");
            refuse[0] = false;
            burnScene(helper, TestModBlocks.KINDLING.defaultBlockState());
            tickFire(helper, fire);
            require(helper, TestModBlocks.CAUGHT.get() == 1, "control: it reacts when allowed");
        } finally {
            level.getEntitiesOfClass(PrimedTnt.class, around).forEach(PrimedTnt::discard);
            clear(helper, fire);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aListenerMayPutOutTheFireDuringABurn(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockState planks = Blocks.OAK_PLANKS.defaultBlockState();
        BlockPos fire = burnScene(helper, planks);
        level.setBlock(fire.west(), planks, 2 | 16);
        try (Subscription burn =
                hooks(helper)
                        .burn()
                        .subscribe((BlockBurn e) -> {
                            level.removeBlock(fire, false);
                            e.cancelled(true);
                        })) {
            tickFire(helper, fire);
            require(helper, level.getBlockState(fire).isAir(), "the removed fire came back");
            require(helper, level.getBlockState(fire.east()).is(Blocks.OAK_PLANKS), "east burned");
            require(helper, level.getBlockState(fire.west()).is(Blocks.OAK_PLANKS), "west burned");
        } finally {
            clear(helper, fire);
        }
        helper.succeed();
    }

    // --- lava and fluid interactions ----------------------------------------------------------

    /** Lava with one fuel block diagonally below its level, where both scripted branches look. */
    private static BlockPos lavaScene(GameTestHelper helper, BlockState fuel) {
        ServerLevel level = helper.getLevel();
        BlockPos lava = helper.absolutePos(new BlockPos(2, 2, 2));
        clear(helper, lava);
        level.setBlock(lava.offset(-1, 0, -1), fuel, 2 | 16);
        level.setBlock(lava, Blocks.LAVA.defaultBlockState(), 2 | 16);
        return lava;
    }

    private static void tickLava(GameTestHelper helper, BlockPos lava, int branch) {
        ServerLevel level = helper.getLevel();
        ScriptedRandom random = new ScriptedRandom();
        random.first = branch;
        boolean before = fireTick(level, true);
        try {
            level.getFluidState(lava).randomTick(level, lava, random);
        } finally {
            fireTick(level, before);
        }
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void lavaFireAsksAndARefusalPlacesNothing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<BlockIgnite> seen = new ArrayList<>();
        boolean[] refuse = {false};
        BlockPos lava = null;
        try {
            // Branch 0 sets fire above the fuel block, branch 1 above and beside the lava.
            for (int branch = 0; branch <= 1; branch++) {
                for (BlockState fuel :
                        List.of(
                                Blocks.OAK_PLANKS.defaultBlockState(),
                                TestModBlocks.KINDLING.defaultBlockState())) {
                    lava = lavaScene(helper, fuel);
                    BlockPos target = lava.offset(-1, 1, -1);
                    tickLava(helper, lava, branch);
                    require(
                            helper,
                            level.getBlockState(target).is(Blocks.FIRE),
                            "no fire " + branch);
                    try (Subscription ignite =
                            hooks(helper)
                                    .ignite()
                                    .subscribe((BlockIgnite e) -> {
                                        seen.add(e);
                                        e.cancelled(refuse[0]);
                                    })) {
                        for (boolean cancel : new boolean[] {false, true}) {
                            refuse[0] = cancel;
                            seen.clear();
                            lavaScene(helper, fuel);
                            tickLava(helper, lava, branch);
                            require(
                                    helper,
                                    level.getBlockState(target).isAir() == cancel,
                                    "branch " + branch + " refused=" + cancel);
                            // Branch 0 makes three attempts at the scripted position.
                            int attempts = branch == 0 && cancel ? 3 : 1;
                            require(helper, seen.size() == attempts, "events " + seen.size());
                            BlockIgnite e = seen.get(0);
                            require(
                                    helper,
                                    e.cause() == BlockIgnite.Cause.LAVA
                                            && e.position().equals(coord(target))
                                            && e.source().equals(Optional.of(coord(lava)))
                                            && e.entity().isEmpty(),
                                    "lava payload " + e.cause());
                        }
                    }
                }
            }
        } finally {
            if (lava != null) {
                clear(helper, lava);
            }
        }
        helper.succeed();
    }

    /**
     * The path every declared fluid interaction takes, a mod fluid's too: only a fire result asks,
     * after every mod listener of NeoForge's event, the lowest included.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void theResultOfTheModListenersDecidesWhatIsAsked(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(2, 2, 2));
        clear(helper, pos);
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState[] modResult = {null};
        Consumer<BlockEvent.FluidPlaceBlockEvent> mod =
                event -> {
                    if (event.getPos().equals(pos) && modResult[0] != null) {
                        event.setNewState(modResult[0]);
                    }
                };
        NeoForge.EVENT_BUS.addListener(
                EventPriority.LOWEST, false, BlockEvent.FluidPlaceBlockEvent.class, mod);
        List<BlockIgnite> seen = new ArrayList<>();
        try (Subscription ignite =
                hooks(helper)
                        .ignite()
                        .subscribe((BlockIgnite e) -> {
                            seen.add(e);
                            e.cancelled(true);
                        })) {
            BlockState fire = Blocks.FIRE.defaultBlockState();
            modResult[0] = Blocks.STONE.defaultBlockState();
            require(helper, place(level, pos, fire).is(Blocks.STONE), "a mod's stone was changed");
            modResult[0] = air;
            require(helper, place(level, pos, fire).isAir(), "a mod's revert was changed");
            require(helper, seen.isEmpty(), "asked although no fire would appear");
            modResult[0] = Blocks.SOUL_FIRE.defaultBlockState();
            require(helper, place(level, pos, air).isAir(), "a mod's fire was not refused");
            require(helper, seen.size() == 1, "events " + seen.size());
            modResult[0] = null;
            level.setBlock(pos.below(), Blocks.NETHERRACK.defaultBlockState(), 2 | 16);
            level.setBlock(pos, fire, 2 | 16);
            require(helper, level.getBlockState(pos).is(Blocks.FIRE), "scene: no fire in place");
            seen.clear();
            place(level, pos, level.getBlockState(pos));
            require(helper, seen.isEmpty(), "asked for fire that is already there");
        } finally {
            NeoForge.EVENT_BUS.unregister(mod);
            clear(helper, pos);
        }
        helper.succeed();
    }

    private static BlockState place(ServerLevel level, BlockPos pos, BlockState proposed) {
        return EventHooks.fireFluidPlaceBlockEvent(level, pos, pos.north(), proposed);
    }

    // --- fireball, lightning, explosion ------------------------------------------------------

    /** A mod's fireball: a subclass that does not override the block hit. */
    private static final class ModFireball extends SmallFireball {
        ModFireball(ServerLevel level, BlockPos at) {
            super(level, at.getX() + 0.5, at.getY() + 2.0, at.getZ() + 0.5, Vec3.ZERO);
        }

        void hit(BlockPos block) {
            onHitBlock(new BlockHitResult(Vec3.atCenterOf(block), Direction.UP, block, false));
        }
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void fireballAsksWithItsOwnerAndCanBeRefused(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos floor = helper.absolutePos(new BlockPos(2, 2, 2));
        clear(helper, floor);
        level.setBlock(floor, Blocks.STONE.defaultBlockState(), 2 | 16);
        FakePlayer fake = FakePlayerFactory.getMinecraft(level);
        List<BlockIgnite> seen = new ArrayList<>();
        boolean[] refuse = {false};
        try {
            new ModFireball(level, floor).hit(floor);
            require(helper, level.getBlockState(floor.above()).is(Blocks.FIRE), "control: no fire");
            try (Subscription ignite =
                    hooks(helper)
                            .ignite()
                            .subscribe((BlockIgnite e) -> {
                                seen.add(e);
                                e.cancelled(refuse[0]);
                            })) {
                for (boolean cancel : new boolean[] {false, true}) {
                    refuse[0] = cancel;
                    seen.clear();
                    level.removeBlock(floor.above(), false);
                    ModFireball ball = new ModFireball(level, floor);
                    ball.hit(floor);
                    require(
                            helper,
                            level.getBlockState(floor.above()).isAir() == cancel,
                            "refused=" + cancel);
                    require(helper, seen.size() == 1, "events " + seen.size());
                    require(
                            helper,
                            seen.get(0).cause() == BlockIgnite.Cause.FIREBALL
                                    && seen.get(0).position().equals(coord(floor.above()))
                                    && seen.get(0).source().isEmpty()
                                    && seen.get(0)
                                            .entity()
                                            .orElseThrow()
                                            .uuid()
                                            .equals(ball.getUUID()),
                            "without an owner the fireball is the entity");
                }
                seen.clear();
                level.removeBlock(floor.above(), false);
                ModFireball owned = new ModFireball(level, floor);
                owned.setOwner(fake);
                owned.hit(floor);
                require(
                        helper,
                        seen.size() == 1
                                // Plugins see the machine, under the identity of ADR-040.
                                && seen.get(0)
                                        .entity()
                                        .orElseThrow()
                                        .uuid()
                                        .equals(
                                                MachineIdentity.shared(
                                                                MachineIdentity.UNKNOWN_MOD,
                                                                fake.getUUID(),
                                                                fake.getGameProfile().getName())
                                                        .uuid()),
                        "a fake player's fireball is judged and carries its owner");
            }
        } finally {
            clear(helper, floor);
        }
        helper.succeed();
    }

    /** An obsidian floor: nothing moves it and fire survives on it. Returns the cell above. */
    private static BlockPos floorScene(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos center = helper.absolutePos(new BlockPos(2, 3, 2));
        clear(helper, center);
        for (BlockPos pos :
                BlockPos.betweenClosed(center.offset(-2, -1, -2), center.offset(2, -1, 2))) {
            level.setBlock(pos, Blocks.OBSIDIAN.defaultBlockState(), 2 | 16);
        }
        return center;
    }

    private static Set<BlockCoord> fires(GameTestHelper helper, BlockPos center) {
        Set<BlockCoord> out = new HashSet<>();
        for (BlockPos pos :
                BlockPos.betweenClosed(center.offset(-6, -1, -6), center.offset(6, 6, 6))) {
            if (helper.getLevel().getBlockState(pos).is(Blocks.FIRE)) {
                out.add(coord(pos));
            }
        }
        return out;
    }

    private static void putOut(GameTestHelper helper, BlockPos center) {
        for (BlockPos pos :
                BlockPos.betweenClosed(center.offset(-6, -1, -6), center.offset(6, 6, 6))) {
            if (helper.getLevel().getBlockState(pos).is(Blocks.FIRE)) {
                helper.getLevel().removeBlock(pos, false);
            }
        }
    }

    /**
     * A hundred bolts: each tries four random cells, so a given neighbour of the strike is missed
     * by all of them once in ten million runs.
     */
    private static void strike(GameTestHelper helper, BlockPos center, boolean visualOnly) {
        ServerLevel level = helper.getLevel();
        boolean before = fireTick(level, true);
        try {
            for (int i = 0; i < 100; i++) {
                LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level);
                bolt.moveTo(Vec3.atBottomCenterOf(center));
                bolt.setVisualOnly(visualOnly);
                bolt.tick();
            }
        } finally {
            fireTick(level, before);
        }
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void lightningAsksAtBothSitesAndCanBeRefused(GameTestHelper helper) {
        BlockPos center = floorScene(helper);
        List<BlockIgnite> seen = new ArrayList<>();
        BlockCoord[] keep = {null};
        try {
            strike(helper, center, false);
            require(helper, fires(helper, center).size() > 1, "control: fire around the strike");
            putOut(helper, center);
            try (Subscription ignite =
                    hooks(helper)
                            .ignite()
                            .subscribe((BlockIgnite e) -> {
                                seen.add(e);
                                e.cancelled(!e.position().equals(keep[0]));
                            })) {
                strike(helper, center, false);
                require(helper, fires(helper, center).isEmpty(), "refused lightning placed fire");
                require(
                        helper,
                        seen.stream().anyMatch(e -> e.position().equals(coord(center)))
                                && seen.stream().anyMatch(e -> !e.position().equals(coord(center))),
                        "both sites ask");
                require(
                        helper,
                        seen.stream()
                                .allMatch(e ->
                                        e.cause() == BlockIgnite.Cause.LIGHTNING
                                                && e.source().isEmpty()
                                                && e.entity()
                                                        .orElseThrow()
                                                        .typeKey()
                                                        .equals("minecraft:lightning_bolt")),
                        "lightning payload");
                // An allowed position is asked once and gets its fire, the strike one first.
                keep[0] = coord(center);
                seen.clear();
                strike(helper, center, false);
                require(helper, fires(helper, center).equals(Set.of(keep[0])), "allowed strike");
                require(
                        helper,
                        seen.stream().filter(e -> e.position().equals(keep[0])).count() == 1,
                        "the allowed position was asked more than once");
                putOut(helper, center);
                seen.clear();
                keep[0] = coord(center.east());
                strike(helper, center, false);
                require(helper, fires(helper, center).equals(Set.of(keep[0])), "allowed beside");
                putOut(helper, center);
                seen.clear();
                strike(helper, center, true);
                require(helper, seen.isEmpty(), "a visual-only bolt asked");
            }
        } finally {
            putOut(helper, center);
            clear(helper, center);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void explosionFireAsksPerPositionAndCanBeRefused(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos center = floorScene(helper);
        Pig pig = EntityType.PIG.create(level);
        List<BlockIgnite> seen = new ArrayList<>();
        boolean[] refuse = {true};
        Runnable explode =
                () ->
                        level.explode(
                                pig,
                                center.getX() + 0.5,
                                center.getY() + 0.5,
                                center.getZ() + 0.5,
                                3.0f,
                                true,
                                Level.ExplosionInteraction.BLOCK);
        try {
            explode.run();
            require(helper, !fires(helper, center).isEmpty(), "control: no explosion fire");
            putOut(helper, center);
            try (Subscription ignite =
                    hooks(helper)
                            .ignite()
                            .subscribe((BlockIgnite e) -> {
                                seen.add(e);
                                e.cancelled(refuse[0]);
                            })) {
                explode.run();
                require(helper, !seen.isEmpty(), "not asked");
                require(helper, fires(helper, center).isEmpty(), "refused explosion placed fire");
                require(
                        helper,
                        seen.stream()
                                .allMatch(e ->
                                        e.cause() == BlockIgnite.Cause.EXPLOSION
                                                && e.entity()
                                                        .orElseThrow()
                                                        .uuid()
                                                        .equals(pig.getUUID())),
                        "explosion payload");
                refuse[0] = false;
                seen.clear();
                explode.run();
                Set<BlockCoord> asked = new HashSet<>();
                seen.forEach(e -> asked.add(e.position()));
                require(helper, asked.size() == seen.size(), "a position was asked twice");
                require(helper, fires(helper, center).equals(asked), "fires and questions differ");
            }
        } finally {
            putOut(helper, center);
            clear(helper, center);
        }
        helper.succeed();
    }

    // --- flint and steel, fire charge ---------------------------------------------------------

    private record Mock(ServerPlayer player, EmbeddedChannel channel) {}

    private static Mock mock(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-f-" + id.toString().substring(0, 8)), false);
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
        return new Mock(player, channel);
    }

    private static InteractionResult use(ServerPlayer player, ItemStack stack, BlockPos floor) {
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        return player.gameMode.useItemOn(
                player,
                player.serverLevel(),
                stack,
                InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(floor), Direction.UP, floor, false));
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPlayersLighterAsksBeforeTheBlockIsPlaced(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos floor = helper.absolutePos(new BlockPos(2, 2, 2));
        clear(helper, floor);
        level.setBlock(floor, Blocks.STONE.defaultBlockState(), 2 | 16);
        BlockPos target = floor.above();
        BlockPos written = floor.above(5);
        Mock mock = mock(helper);
        List<String> seen = new ArrayList<>();
        boolean[] refuse = {false};
        try {
            try (Subscription ignite =
                            hooks(helper)
                                    .ignite()
                                    .subscribe((BlockIgnite e) -> {
                                        seen.add(
                                                e.cause()
                                                        + " "
                                                        + e.position().equals(coord(target))
                                                        + " "
                                                        + e.entity()
                                                                .orElseThrow()
                                                                .uuid()
                                                                .equals(mock.player().getUUID()));
                                        level.setBlock(
                                                written, Blocks.GOLD_BLOCK.defaultBlockState(), 3);
                                        e.cancelled(refuse[0]);
                                    });
                    Subscription place =
                            hooks(helper)
                                    .placeBlock()
                                    .subscribe(e ->
                                            seen.add(
                                                    "place "
                                                            + new BlockCoord(e.x(), e.y(), e.z())
                                                                    .equals(coord(target))))) {
                for (var lighter : List.of(Items.FLINT_AND_STEEL, Items.FIRE_CHARGE)) {
                    String cause = lighter == Items.FIRE_CHARGE ? "FIREBALL" : "FLINT_AND_STEEL";
                    for (boolean cancel : new boolean[] {false, true}) {
                        refuse[0] = cancel;
                        seen.clear();
                        level.removeBlock(target, false);
                        level.removeBlock(written, false);
                        ItemStack stack =
                                new ItemStack(lighter, 1 + (lighter == Items.FIRE_CHARGE ? 3 : 0));
                        mock.channel().runPendingTasks();
                        mock.channel().outboundMessages().clear();
                        InteractionResult result = use(mock.player(), stack, floor);
                        String what = cause + " refused=" + cancel;
                        require(helper, level.getBlockState(target).isAir() == cancel, what);
                        require(helper, result.consumesAction() != cancel, what + " " + result);
                        require(
                                helper,
                                seen.equals(
                                        cancel
                                                ? List.of(cause + " true true")
                                                : List.of(cause + " true true", "place true")),
                                what + " events " + seen);
                        require(
                                helper,
                                level.getBlockState(written).is(Blocks.GOLD_BLOCK),
                                what + ": the listener's own write was lost");
                        boolean used =
                                lighter == Items.FIRE_CHARGE
                                        ? stack.getCount() == 3
                                        : stack.getDamageValue() == 1;
                        require(helper, used != cancel, what + ": the item was used=" + used);
                        boolean resent =
                                mock.channel().outboundMessages().stream()
                                        .anyMatch(packet ->
                                                packet
                                                                instanceof
                                                                ClientboundBlockUpdatePacket update
                                                        && update.getPos().equals(target));
                        boolean inventory =
                                mock.channel().outboundMessages().stream()
                                        .anyMatch(packet ->
                                                packet
                                                        instanceof
                                                        ClientboundContainerSetContentPacket);
                        require(
                                helper,
                                !cancel || (resent && inventory),
                                what + " resent block=" + resent + " inventory=" + inventory);
                    }
                }
                // ADR-016: a fake player keeps the game's behaviour.
                seen.clear();
                level.removeBlock(target, false);
                FakePlayer fake = FakePlayerFactory.getMinecraft(level);
                use(fake, new ItemStack(Items.FLINT_AND_STEEL), floor);
                require(helper, level.getBlockState(target).is(Blocks.FIRE), "the machine's fire");
                require(
                        helper,
                        seen.stream().noneMatch(mark -> mark.startsWith("FLINT")),
                        "asked for a fake player: " + seen);
                fake.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            }
            level.removeBlock(target, false);
            use(mock.player(), new ItemStack(Items.FLINT_AND_STEEL), floor);
            require(helper, level.getBlockState(target).is(Blocks.FIRE), "no listener: no fire");
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(mock.player());
            level.removeBlock(written, false);
            clear(helper, floor);
        }
        helper.succeed();
    }

    /**
     * The value hooks against other mods' hooks of the same value, at a lower and a higher Mixin
     * priority. The {@code @ModifyExpressionValue} hooks run after both, so a refusal is final. The
     * fluid {@code @ModifyReturnValue} runs after a lower priority and before a higher one.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void valueHooksRunInPriorityOrder(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos floor = helper.absolutePos(new BlockPos(2, 2, 2));
        clear(helper, floor);
        level.setBlock(floor, Blocks.STONE.defaultBlockState(), 2 | 16);
        try (Subscription ignite =
                hooks(helper)
                        .ignite()
                        .subscribe((BlockIgnite e) -> {
                            OrderProbe.TRACE.add("plugin");
                            e.cancelled(true);
                        })) {
            OrderProbe.TRACE.clear();
            OrderProbe.FIRE_ARMED = true;
            new ModFireball(level, floor).hit(floor);
            List<String> value = List.copyOf(OrderProbe.TRACE);
            OrderProbe.TRACE.clear();
            place(level, floor.above(), Blocks.FIRE.defaultBlockState());
            List<String> returned = List.copyOf(OrderProbe.TRACE);
            require(
                    helper,
                    value.equals(List.of("ValueHigh:true", "ValueLow:true", "plugin"))
                            && returned.equals(
                                    List.of("ReturnLow:false", "plugin", "ReturnHigh:true")),
                    "value order " + value + " return order " + returned);
        } finally {
            OrderProbe.FIRE_ARMED = false;
            OrderProbe.TRACE.clear();
            clear(helper, floor);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aModsOwnFireStateSurvivesAPassiveListener(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos fire = spreadScene(helper);
        BlockPos target = fire.offset(1, 3, 0);
        // What a mod that changes the state the game built would hand to setBlock.
        BlockState modState = Blocks.FIRE.defaultBlockState().setValue(FireBlock.UP, true);
        try (Subscription ignite = hooks(helper).ignite().subscribe(e -> {})) {
            require(
                    helper,
                    FireMixinSupport.spreading().spread(level, target, modState, 3, fire),
                    "the handler wrote its own state over the mod's");
            require(helper, level.getBlockState(target).isAir(), "the handler wrote a block");
        } finally {
            clear(helper, fire);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPlayerWithoutAConnectionIsRefusedWithoutAnError(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos floor = helper.absolutePos(new BlockPos(2, 2, 2));
        clear(helper, floor);
        level.setBlock(floor, Blocks.STONE.defaultBlockState(), 2 | 16);
        // A mod's own player object: no FakePlayer, and nothing to send to.
        GameProfile profile = new GameProfile(UUID.randomUUID(), "eris-f-noconn");
        ServerPlayer player =
                new ServerPlayer(
                        level.getServer(),
                        level,
                        profile,
                        CommonListenerCookie.createInitial(profile, false).clientInformation());
        try (Subscription ignite =
                hooks(helper).ignite().subscribe((BlockIgnite e) -> e.cancelled(true))) {
            UseOnContext context =
                    new UseOnContext(
                            level,
                            player,
                            InteractionHand.MAIN_HAND,
                            new ItemStack(Items.FLINT_AND_STEEL),
                            new BlockHitResult(Vec3.atCenterOf(floor), Direction.UP, floor, false));
            require(
                    helper,
                    FireMixinSupport.useRefused(context, BlockIgnite.Cause.FLINT_AND_STEEL),
                    "not refused");
        } finally {
            clear(helper, floor);
        }
        helper.succeed();
    }

    // --- cost with a listener (ADR-039 section 9) ---------------------------------------------

    private static final int LOAD_SWEEPS = 30;
    private static final int LOAD_RUNS = 9;

    private record Load(long nanos, long bytes, int events) {}

    /**
     * A 10x10x10 wool cube burning from the top, driven by a seeded random source, so that two runs
     * do the same work. Returns the cost of the fire ticks alone.
     */
    private static Load burnCube(GameTestHelper helper, BlockPos base, AtomicInteger events) {
        ServerLevel level = helper.getLevel();
        for (BlockPos pos :
                BlockPos.betweenClosed(base.offset(-3, -2, -3), base.offset(12, 16, 12))) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2 | 16);
        }
        for (BlockPos pos : BlockPos.betweenClosed(base, base.offset(9, 9, 9))) {
            level.setBlock(pos, Blocks.WHITE_WOOL.defaultBlockState(), 2 | 16);
        }
        for (BlockPos pos : BlockPos.betweenClosed(base.offset(0, 10, 0), base.offset(9, 10, 9))) {
            level.setBlock(pos, Blocks.FIRE.defaultBlockState(), 2 | 16);
        }
        var bean = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        RandomSource random = RandomSource.create(42L);
        long nanos = 0;
        long bytes = 0;
        events.set(0);
        for (int sweep = 0; sweep < LOAD_SWEEPS; sweep++) {
            List<BlockPos> burning = new ArrayList<>();
            for (BlockPos pos :
                    BlockPos.betweenClosed(base.offset(-2, -1, -2), base.offset(11, 14, 11))) {
                if (level.getBlockState(pos).is(Blocks.FIRE)) {
                    burning.add(pos.immutable());
                }
            }
            long allocated = bean.getCurrentThreadAllocatedBytes();
            long start = System.nanoTime();
            for (BlockPos pos : burning) {
                BlockState state = level.getBlockState(pos);
                if (state.is(Blocks.FIRE)) {
                    state.tick(level, pos, random);
                }
            }
            nanos += System.nanoTime() - start;
            bytes += bean.getCurrentThreadAllocatedBytes() - allocated;
        }
        return new Load(nanos, bytes, events.get());
    }

    /** The smallest time and allocation of several identical runs. */
    private static Load best(GameTestHelper helper, BlockPos base, AtomicInteger events) {
        Load best = null;
        for (int run = 0; run < LOAD_RUNS; run++) {
            Load load = burnCube(helper, base, events);
            best =
                    best == null
                            ? load
                            : new Load(
                                    Math.min(best.nanos(), load.nanos()),
                                    Math.min(best.bytes(), load.bytes()),
                                    load.events());
        }
        return best;
    }

    /**
     * The burning cube without a listener and with empty ignite, burn and spread listeners. Only
     * reported: the game's own allocation of the same work (about 29 MB) varies by more than the
     * events cost, which {@link #eachEventStaysInItsBudget} measures on its own.
     */
    @GameTest(template = "empty", batch = "eris_fire_load", timeoutTicks = 1200)
    public static void aBurningWoolCube(GameTestHelper helper) {
        BlockPos base = helper.absolutePos(new BlockPos(0, 40, 0));
        AtomicInteger events = new AtomicInteger();
        BlockHooks hooks = hooks(helper);
        boolean before = fireTick(helper.getLevel(), true);
        try {
            Load none = best(helper, base, events);
            Load listened;
            try (Subscription ignite = hooks.ignite().subscribe(e -> events.incrementAndGet());
                    Subscription burn = hooks.burn().subscribe(e -> events.incrementAndGet());
                    Subscription spread = hooks.spread().subscribe(e -> events.incrementAndGet())) {
                listened = best(helper, base, events);
            }
            require(helper, listened.events() > 300, "too few events: " + listened.events());
            System.out.println(
                    "ERIS-LOAD fire cube sweeps="
                            + LOAD_SWEEPS
                            + " events="
                            + listened.events()
                            + " none[ns="
                            + none.nanos()
                            + " B="
                            + none.bytes()
                            + "] listened[ns="
                            + listened.nanos()
                            + " B="
                            + listened.bytes()
                            + "]");
        } finally {
            fireTick(helper.getLevel(), before);
            for (BlockPos pos :
                    BlockPos.betweenClosed(base.offset(-3, -2, -3), base.offset(12, 16, 12))) {
                helper.getLevel().setBlock(pos, Blocks.AIR.defaultBlockState(), 2 | 16);
            }
        }
        helper.succeed();
    }

    private static final int EVENT_CALLS = 100_000;

    /** Keeps the measured answers alive. */
    private static volatile boolean answer;

    /** Smallest of several rounds of {@code call}, as {@code {bytes, nanos}} per call. */
    private static long[] perEvent(Runnable call) {
        var bean = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        for (int i = 0; i < 3 * EVENT_CALLS; i++) {
            call.run();
        }
        long bytes = Long.MAX_VALUE;
        long nanos = Long.MAX_VALUE;
        for (int round = 0; round < 5; round++) {
            long allocated = bean.getCurrentThreadAllocatedBytes();
            long start = System.nanoTime();
            for (int i = 0; i < EVENT_CALLS; i++) {
                call.run();
            }
            nanos = Math.min(nanos, System.nanoTime() - start);
            bytes = Math.min(bytes, bean.getCurrentThreadAllocatedBytes() - allocated);
        }
        return new long[] {bytes / EVENT_CALLS, nanos / EVENT_CALLS};
    }

    /**
     * Eris's share of one fire event with an empty plugin handler (ADR-039 section 9: 400 B and 1
     * us). The bytes are asserted, the times only reported.
     */
    @GameTest(template = "empty", batch = "eris_fire_load", timeoutTicks = 1200)
    public static void eachEventStaysInItsBudget(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos fire = spreadScene(helper);
        BlockPos target = fire.offset(1, 3, 0);
        BlockState state = BaseFireBlock.getState(level, target);
        LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level);
        BlockHooks hooks = hooks(helper);
        try (Subscription ignite = hooks.ignite().subscribe(e -> {});
                Subscription burn = hooks.burn().subscribe(e -> {});
                Subscription spread = hooks.spread().subscribe(e -> {})) {
            FireMixinSupport.Handler handler = FireMixinSupport.spreading();
            Map<String, Runnable> events = new LinkedHashMap<>();
            events.put(
                    "burn", () -> answer = handler.burnRefused(level, fire.east(), Direction.WEST));
            events.put(
                    "ignite from a block",
                    () ->
                            answer =
                                    handler.igniteRefused(
                                            level, target, BlockIgnite.Cause.LAVA, fire, null));
            events.put(
                    "ignite from an entity",
                    () ->
                            answer =
                                    handler.igniteRefused(
                                            level,
                                            target,
                                            BlockIgnite.Cause.LIGHTNING,
                                            null,
                                            bolt));
            // One spread is two events, ignite and spread.
            events.put(
                    "ignite and spread",
                    () -> answer = handler.spread(level, target, state, 3, fire));
            for (var entry : events.entrySet()) {
                long[] cost = perEvent(entry.getValue());
                System.out.println(
                        "ERIS-LOAD fire event '"
                                + entry.getKey()
                                + "' B="
                                + cost[0]
                                + " ns="
                                + cost[1]);
                long budget = entry.getKey().equals("ignite and spread") ? 800 : 400;
                require(helper, cost[0] <= budget, entry.getKey() + " costs " + cost[0] + " B");
            }
            require(helper, level.getBlockState(target).isAir(), "the measurement changed blocks");
        } finally {
            clear(helper, fire);
        }
        helper.succeed();
    }

    /**
     * A spread attempt with only an ignite listener reads the fire state twice. Its recorded
     * baseline is 520 B, above the 400 B of the other fire events (ADR-039 section 9). Runs measure
     * 472 to 520 B, so what is asserted is the limit that blocks a merge, twice the baseline; the
     * measured value is printed.
     */
    @GameTest(template = "empty", batch = "eris_fire_load", timeoutTicks = 1200)
    public static void anIgniteOnlySpreadStaysAtItsBaseline(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos fire = spreadScene(helper);
        BlockPos target = fire.offset(1, 3, 0);
        BlockState state = BaseFireBlock.getState(level, target);
        try (Subscription ignite = hooks(helper).ignite().subscribe(e -> {})) {
            FireMixinSupport.Handler handler = FireMixinSupport.spreading();
            long[] cost = perEvent(() -> answer = handler.spread(level, target, state, 3, fire));
            System.out.println(
                    "ERIS-LOAD fire event 'ignite-only spread' B=" + cost[0] + " ns=" + cost[1]);
            require(helper, cost[0] <= 1040, "an ignite-only spread costs " + cost[0] + " B");
            require(helper, level.getBlockState(target).isAir(), "the measurement changed blocks");
        } finally {
            clear(helper, fire);
        }
        helper.succeed();
    }
}
