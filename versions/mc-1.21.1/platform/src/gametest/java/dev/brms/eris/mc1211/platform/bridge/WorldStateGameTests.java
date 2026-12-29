// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.BorderCenter;
import dev.brms.eris.bridge.BorderFinish;
import dev.brms.eris.bridge.BorderSize;
import dev.brms.eris.bridge.GameRuleChange;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.SpawnChanged;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.TimeSkip;
import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.bridge.WorldSaving;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.border.WorldBorder;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * In-game tests of the world state and border hooks of ADR-070 track W. The border, the time, the
 * spawn and the rules are global, so each test restores what it changes and they run in a batch of
 * their own.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class WorldStateGameTests {

    private static final String BATCH = "eris_worldstate";
    // These two wait for ticks, so their subscriptions must not see other tests' changes.
    private static final String FINISH_BATCH = "eris_worldstate_finish";
    private static final String NIGHT_BATCH = "eris_worldstate_night";

    private WorldStateGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge;
    }

    private static ServerLevel overworld(GameTestHelper helper) {
        return helper.getLevel().getServer().overworld();
    }

    private static ServerLevel nether(GameTestHelper helper) {
        return helper.getLevel().getServer().getLevel(Level.NETHER);
    }

    private static WorldBridge world(GameTestHelper helper, ServerLevel level) {
        return bridge(helper).worlds().byKey(level.dimension().location().toString()).orElseThrow();
    }

    private static void command(GameTestHelper helper, ServerLevel level, String command) {
        var server = level.getServer();
        server.getCommands()
                .performPrefixedCommand(
                        server.createCommandSourceStack().withLevel(level).withSuppressedOutput(),
                        command);
    }

    // --- save and spawn ----------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void saveIsAnnouncedOnceAndNotWhenSavingIsOff(GameTestHelper helper) {
        ServerLevel level = overworld(helper);
        WorldBridge world = world(helper, level);
        List<String> seen = new ArrayList<>();
        try (Subscription save =
                bridge(helper)
                        .worldHooks()
                        .save()
                        .subscribe((WorldSaving e) -> {
                            seen.add(e.world().key());
                            // A handler that saves again is not asked again.
                            level.save(null, false, false);
                        })) {
            level.save(null, false, false);
            level.save(null, false, true);
            require(helper, seen.equals(List.of(world.key())), "saves: " + seen);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void spawnChangeReportsThePreviousSpawnOfARealChange(GameTestHelper helper) {
        ServerLevel level = overworld(helper);
        BlockPos before = level.getSharedSpawnPos();
        float angle = level.getSharedSpawnAngle();
        List<SpawnChanged> seen = new ArrayList<>();
        try (Subscription spawn =
                bridge(helper)
                        .worldHooks()
                        .spawnChange()
                        .subscribe((SpawnChanged e) -> seen.add(e))) {
            level.setDefaultSpawnPos(before, angle);
            require(helper, seen.isEmpty(), "the same spawn: " + seen);
            level.setDefaultSpawnPos(before.above(), 30);
            require(helper, seen.size() == 1, "one change: " + seen);
            LocationRecord previous = seen.get(0).previous();
            require(
                    helper,
                    previous.x() == before.getX()
                            && previous.y() == before.getY()
                            && previous.z() == before.getZ()
                            && previous.yaw() == angle,
                    "previous: " + previous);
            seen.clear();
            // The nether's data is derived: nothing is stored there, so nothing is announced.
            nether(helper).setDefaultSpawnPos(before.above(7), 90);
            require(helper, seen.isEmpty(), "a derived world: " + seen);
        } finally {
            level.setDefaultSpawnPos(before, angle);
        }
        helper.succeed();
    }

    // --- game rules --------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void gameRuleChangeIsAskedOncePerChangeAndMayBeEdited(GameTestHelper helper) {
        ServerLevel level = overworld(helper);
        GameRules rules = level.getGameRules();
        int before = rules.getInt(GameRules.RULE_RANDOMTICKING);
        WorldBridge world = world(helper, level);
        List<String> seen = new ArrayList<>();
        GameRuleChange[] next = new GameRuleChange[1];
        String[] edit = new String[1];
        boolean[] cancel = new boolean[1];
        try (Subscription hook =
                bridge(helper)
                        .worldHooks()
                        .gameRule()
                        .subscribe((GameRuleChange e) -> {
                            next[0] = e;
                            seen.add(
                                    e.rule()
                                            + "="
                                            + e.value()
                                            + " "
                                            + e.world().key()
                                            + " "
                                            + e.sender().isPresent());
                            // Changing the same rule from the handler asks nobody.
                            world.setGameRule("randomTickSpeed", "99");
                            if (edit[0] != null) {
                                e.value(edit[0]);
                            }
                            e.cancelled(cancel[0]);
                        })) {
            command(helper, level, "gamerule randomTickSpeed 5");
            require(
                    helper,
                    rules.getInt(GameRules.RULE_RANDOMTICKING) == 5
                            && seen.equals(List.of("randomTickSpeed=5 minecraft:overworld true")),
                    "command: " + seen);
            seen.clear();
            edit[0] = "8";
            command(helper, level, "gamerule randomTickSpeed 6");
            require(helper, rules.getInt(GameRules.RULE_RANDOMTICKING) == 8, "edited command");
            require(helper, seen.size() == 1, "once: " + seen);
            edit[0] = "not a number";
            command(helper, level, "gamerule randomTickSpeed 6");
            require(helper, rules.getInt(GameRules.RULE_RANDOMTICKING) == 99, "bad value");
            edit[0] = null;
            cancel[0] = true;
            command(helper, level, "gamerule randomTickSpeed 2");
            require(helper, rules.getInt(GameRules.RULE_RANDOMTICKING) == 99, "refused command");
            seen.clear();
            require(helper, !world.setGameRule("randomTickSpeed", "4"), "refused write");
            require(
                    helper,
                    seen.equals(List.of("randomTickSpeed=4 minecraft:overworld false")),
                    "plugin: " + seen);
            cancel[0] = false;
            edit[0] = "12";
            require(helper, world.setGameRule("randomTickSpeed", "4"), "edited write");
            require(helper, rules.getInt(GameRules.RULE_RANDOMTICKING) == 12, "plugin value");
        } finally {
            rules.getRule(GameRules.RULE_RANDOMTICKING).set(before, level.getServer());
        }
        helper.succeed();
    }

    // --- time --------------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void commandAndPluginTimeSkipsMayBeEditedAndRefused(GameTestHelper helper) {
        ServerLevel level = overworld(helper);
        long before = level.getDayTime();
        WorldBridge world = world(helper, level);
        List<String> seen = new ArrayList<>();
        long[] edit = {-1};
        boolean[] cancel = new boolean[1];
        try (Subscription hook =
                bridge(helper)
                        .worldHooks()
                        .timeSkip()
                        .subscribe((TimeSkip e) -> {
                            if (!e.world().key().equals("minecraft:overworld")) {
                                return;
                            }
                            seen.add(e.cause() + " " + e.amount());
                            if (edit[0] >= 0) {
                                e.amount(edit[0]);
                            }
                            e.cancelled(cancel[0]);
                        })) {
            level.setDayTime(1000);
            command(helper, level, "time add 50");
            require(helper, level.getDayTime() == 1050, "add: " + level.getDayTime());
            command(helper, level, "time set 3000");
            require(helper, level.getDayTime() == 3000, "set: " + level.getDayTime());
            edit[0] = 7;
            command(helper, level, "time add 500");
            require(helper, level.getDayTime() == 3007, "edited: " + level.getDayTime());
            cancel[0] = true;
            command(helper, level, "time set 9000");
            require(helper, level.getDayTime() == 3007, "refused: " + level.getDayTime());
            require(
                    helper,
                    seen.equals(
                            List.of("COMMAND 50", "COMMAND 1950", "COMMAND 500", "COMMAND 5993")),
                    "command events: " + seen);

            seen.clear();
            edit[0] = -1;
            cancel[0] = false;
            world.setDayTime(4000);
            require(helper, level.getDayTime() % 24000 == 4000, "setTime");
            world.dayTimeTotal(48_010);
            require(helper, level.getDayTime() == 48_010, "setFullTime");
            require(
                    helper,
                    seen.equals(List.of("CUSTOM 993", "CUSTOM 44010")),
                    "plugin events: " + seen);
            cancel[0] = true;
            world.dayTimeTotal(1);
            require(helper, level.getDayTime() == 48_010, "refused plugin write");
        } finally {
            level.setDayTime(before);
        }
        helper.succeed();
    }

    // --- border ------------------------------------------------------------------------------

    private static void restore(WorldBorder border, WorldBorder.Settings before) {
        border.applySettings(before);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void borderChangeIsOneEventForAllDimensions(GameTestHelper helper) {
        WorldBorder border = overworld(helper).getWorldBorder();
        WorldBorder other = nether(helper).getWorldBorder();
        WorldBorder.Settings before = border.createSettings();
        List<String> seen = new ArrayList<>();
        double[] newSize = {-1};
        long[] newMillis = {-1};
        boolean[] cancel = new boolean[1];
        try (Subscription center =
                        bridge(helper)
                                .worldHooks()
                                .border()
                                .center()
                                .subscribe((BorderCenter e) -> {
                                    seen.add(
                                            "center "
                                                    + e.world().key()
                                                    + " "
                                                    + e.newX()
                                                    + " "
                                                    + e.newZ());
                                    e.newX(e.newX() + 1);
                                    e.cancelled(cancel[0]);
                                });
                Subscription size =
                        bridge(helper)
                                .worldHooks()
                                .border()
                                .size()
                                .subscribe((BorderSize e) -> {
                                    seen.add(
                                            (e.moving() ? "move " : "size ")
                                                    + e.world().key()
                                                    + " "
                                                    + e.to()
                                                    + " "
                                                    + e.millis());
                                    if (newSize[0] >= 0) {
                                        e.to(newSize[0]);
                                    }
                                    if (newMillis[0] >= 0) {
                                        e.millis(newMillis[0]);
                                    }
                                    e.cancelled(cancel[0]);
                                })) {
            border.setCenter(4, 5);
            require(
                    helper,
                    seen.equals(List.of("center minecraft:overworld 4.0 5.0")),
                    "center: " + seen);
            // The nether's border reports its center divided by its scale, as in the game.
            require(
                    helper,
                    border.getCenterX() == 5 && other.getCenterX() == 5 / 8.0,
                    "edited center " + border.getCenterX() + " " + other.getCenterX());

            seen.clear();
            newSize[0] = 2_000_000;
            border.setSize(1_000_000);
            require(
                    helper,
                    seen.equals(List.of("size minecraft:overworld 1000000.0 0")),
                    "size: " + seen);
            require(
                    helper,
                    border.getSize() == 2_000_000 && other.getSize() == 2_000_000,
                    "edited size");

            // An instant change given a duration is a move, and is asked about again.
            seen.clear();
            newSize[0] = -1;
            newMillis[0] = 60_000;
            border.setSize(3_000_000);
            require(
                    helper,
                    seen.equals(
                            List.of(
                                    "size minecraft:overworld 3000000.0 0",
                                    "move minecraft:overworld 3000000.0 60000")),
                    "instant to move: " + seen);
            require(helper, border.getLerpTarget() == 3_000_000, "moving");

            seen.clear();
            newMillis[0] = -1;
            cancel[0] = true;
            border.setSize(10);
            border.lerpSizeBetween(100, 200, 1000);
            border.setCenter(9, 9);
            require(helper, seen.size() == 3, "refused events: " + seen);
            require(
                    helper,
                    border.getLerpTarget() == 3_000_000 && border.getCenterX() == 5,
                    "refused changes");

            seen.clear();
            cancel[0] = false;
            world(helper, nether(helper)).border().setSize(500_000);
            require(
                    helper,
                    seen.equals(List.of("size minecraft:the_nether 500000.0 0")),
                    "a border of its own: " + seen);

            seen.clear();
            border.applySettings(before);
            require(helper, seen.isEmpty(), "loading settings asks nobody: " + seen);
        } finally {
            restore(border, before);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = FINISH_BATCH, timeoutTicks = 4000)
    public static void movingBorderFinishesOnceAndAZeroMillisMoveToo(GameTestHelper helper) {
        WorldBorder border = overworld(helper).getWorldBorder();
        WorldBorder.Settings before = border.createSettings();
        List<BorderFinish> seen = new ArrayList<>();
        Subscription finish =
                bridge(helper)
                        .worldHooks()
                        .border()
                        .finish()
                        .subscribe((BorderFinish e) -> seen.add(e));
        border.lerpSizeBetween(2_000_000, 1_000_000, 0);
        helper.runAfterDelay(
                3,
                () -> {
                    try {
                        require(helper, seen.size() == 1, "0 ms move: " + seen);
                        BorderFinish e = seen.get(0);
                        require(
                                helper,
                                e.world().key().equals("minecraft:overworld")
                                        && e.from() == 2_000_000
                                        && e.to() == 1_000_000
                                        && e.millis() == 0,
                                "finish: " + e);
                        seen.clear();
                        border.lerpSizeBetween(1_000_000, 900_000, 100);
                    } catch (RuntimeException failed) {
                        finish.close();
                        restore(border, before);
                        throw failed;
                    }
                });
        // The server does not wait between ticks here, so the move is waited for, not counted.
        helper.startSequence()
                .thenIdle(5)
                .thenWaitUntil(() -> require(helper, !seen.isEmpty(), "the move has not finished"))
                .thenIdle(5)
                .thenExecute(() -> {
                    try {
                        require(helper, seen.size() == 1, "one finish for all dimensions: " + seen);
                    } finally {
                        finish.close();
                        restore(border, before);
                    }
                })
                .thenSucceed();
    }

    // --- the night ---------------------------------------------------------------------------

    private record Sleeper(ServerPlayer player, EmbeddedChannel channel) {}

    private static Sleeper sleeper(GameTestHelper helper) {
        ServerLevel level = overworld(helper);
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-n-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        level.getServer(), level, cookie.gameProfile(), cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        net.neoforged.neoforge.network.registration.NetworkRegistry.configureMockConnection(
                connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.CREATIVE);
        BlockPos foot = helper.absolutePos(new BlockPos(3, 3, 2));
        BlockPos head = foot.relative(Direction.EAST);
        level.setBlock(
                foot,
                Blocks.RED_BED
                        .defaultBlockState()
                        .setValue(BedBlock.FACING, Direction.EAST)
                        .setValue(BedBlock.PART, BedPart.FOOT),
                2 | 16);
        level.setBlock(
                head,
                Blocks.RED_BED
                        .defaultBlockState()
                        .setValue(BedBlock.FACING, Direction.EAST)
                        .setValue(BedBlock.PART, BedPart.HEAD),
                2 | 16);
        player.moveTo(head.getX() + 0.5, head.getY(), head.getZ() + 0.5);
        return new Sleeper(player, channel);
    }

    @GameTest(template = "empty", batch = NIGHT_BATCH, timeoutTicks = 200)
    public static void refusedNightKeepsSleepersAndAnAllowedOneMayBeShortened(
            GameTestHelper helper) {
        ServerLevel level = overworld(helper);
        GameRules rules = level.getGameRules();
        int percentage = rules.getInt(GameRules.RULE_PLAYERS_SLEEPING_PERCENTAGE);
        boolean daylight = rules.getBoolean(GameRules.RULE_DAYLIGHT);
        long before = level.getDayTime();
        rules.getRule(GameRules.RULE_PLAYERS_SLEEPING_PERCENTAGE).set(0, level.getServer());
        rules.getRule(GameRules.RULE_DAYLIGHT).set(true, level.getServer());
        level.setDayTime(18_000);
        level.updateSkyBrightness();
        List<String> seen = new ArrayList<>();
        boolean[] cancel = {true};
        Subscription hook =
                bridge(helper)
                        .worldHooks()
                        .timeSkip()
                        .subscribe((TimeSkip e) -> {
                            seen.add(e.cause() + " " + e.world().key());
                            e.cancelled(cancel[0]);
                            e.amount(100);
                        });
        Sleeper sleeper = sleeper(helper);
        ServerPlayer player = sleeper.player();
        Runnable cleanUp =
                () -> {
                    hook.close();
                    player.stopSleepInBed(true, true);
                    level.getServer().getPlayerList().remove(player);
                    rules.getRule(GameRules.RULE_PLAYERS_SLEEPING_PERCENTAGE)
                            .set(percentage, level.getServer());
                    rules.getRule(GameRules.RULE_DAYLIGHT).set(daylight, level.getServer());
                    level.setDayTime(before);
                };
        player.startSleepInBed(helper.absolutePos(new BlockPos(3, 3, 2)).east());
        for (int i = 0; i < 101; i++) {
            player.doTick();
        }
        helper.runAfterDelay(
                3,
                () -> {
                    try {
                        require(helper, !seen.isEmpty(), "no night skip was asked about");
                        require(
                                helper,
                                seen.get(0).equals("NIGHT_SKIP minecraft:overworld"),
                                "asked: " + seen.get(0));
                        require(helper, player.isSleeping(), "a refused night woke the player");
                        require(helper, level.getDayTime() < 19_000, "the night was skipped");
                        cancel[0] = false;
                    } catch (RuntimeException failed) {
                        cleanUp.run();
                        throw failed;
                    }
                });
        helper.runAfterDelay(
                6,
                () -> {
                    try {
                        require(helper, !player.isSleeping(), "an allowed night kept them asleep");
                        require(
                                helper,
                                level.getDayTime() < 19_000 && level.getDayTime() > 18_100,
                                "edited amount: " + level.getDayTime());
                        helper.succeed();
                    } finally {
                        cleanUp.run();
                    }
                });
    }

    // --- the Mixins were applied --------------------------------------------------------------

    private static void applied(GameTestHelper helper, String mixin) {
        require(helper, MixinAudit.isApplied(mixin), mixin + " was not applied");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void serverLevelWorldEventsMixinApplied(GameTestHelper helper) {
        applied(helper, "ServerLevelWorldEventsMixin");
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void timeCommandMixinApplied(GameTestHelper helper) {
        applied(helper, "TimeCommandMixin");
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void gameRuleCommandMixinApplied(GameTestHelper helper) {
        applied(helper, "GameRuleCommandMixin");
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void worldBorderMixinApplied(GameTestHelper helper) {
        applied(helper, "WorldBorderMixin");
    }
}
