// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockHooks;
import dev.brms.eris.bridge.BlockSpread;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.OrderProbe;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.ScriptedRandom;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * In-game tests of the fire hooks of ADR-039: ignite, burn and spread, at every ignition source.
 * Hooks are global, so the tests run in their own batch, keep to their own blocks and take the fire
 * away again before they return.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FireGameTests {

    private static final String BATCH = "eris_fire";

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

    private static void tickFire(GameTestHelper helper, BlockPos fire) {
        ServerLevel level = helper.getLevel();
        boolean before = fireTick(level, true);
        try {
            level.getBlockState(fire).tick(level, fire, new ScriptedRandom());
        } finally {
            fireTick(level, before);
        }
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
                        .subscribe(
                                (BlockSpread event) -> {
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
}
