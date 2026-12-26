// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.BedEnter;
import dev.brms.eris.bridge.BedLeave;
import dev.brms.eris.bridge.ItemConsume;
import dev.brms.eris.bridge.PlayerHooks;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.Tri;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PlayerActionMixinSupport;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.player.CanPlayerSleepEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The consume and bed hooks of ADR-043 (sections 4 and 5). */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class ConsumeAndBedGameTests {

    private static final String BATCH = "eris_consume";

    private ConsumeAndBedGameTests() {}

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

    private static final class Seen implements AutoCloseable {
        final List<ItemConsume> consumes = new ArrayList<>();
        final List<BedEnter> enters = new ArrayList<>();
        final List<BedLeave> leaves = new ArrayList<>();
        Consumer<ItemConsume> onConsume = e -> {};
        Consumer<BedEnter> onEnter = e -> {};
        Consumer<BedLeave> onLeave = e -> {};
        private final List<Subscription> subscriptions = new ArrayList<>();

        Seen(ErisGameBridge bridge) {
            PlayerHooks players = bridge.hooks();
            subscriptions.add(
                    players.consume()
                            .subscribe(e -> {
                                consumes.add(e);
                                onConsume.accept(e);
                            }));
            subscriptions.add(
                    players.bedEnter()
                            .subscribe(e -> {
                                enters.add(e);
                                onEnter.accept(e);
                            }));
            subscriptions.add(
                    players.bedLeave()
                            .subscribe(e -> {
                                leaves.add(e);
                                onLeave.accept(e);
                            }));
        }

        @Override
        public void close() {
            subscriptions.forEach(Subscription::close);
        }
    }

    private record Mock(ServerPlayer player, EmbeddedChannel channel) {}

    private static Mock mock(GameTestHelper helper) {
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
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        net.neoforged.neoforge.network.registration.NetworkRegistry.configureMockConnection(
                connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        BlockPos at = helper.absolutePos(new BlockPos(2, 3, 2));
        player.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        return new Mock(player, channel);
    }

    private static void remove(GameTestHelper helper, Mock mock) {
        helper.getLevel().getServer().getPlayerList().remove(mock.player());
    }

    /** Starts a use and finishes it the way the last tick of the use does. */
    private static void use(ServerPlayer player, InteractionHand hand) {
        player.startUsingItem(hand);
        complete(player);
    }

    private static void complete(ServerPlayer player) {
        try {
            Method method = LivingEntity.class.getDeclaredMethod("completeUsingItem");
            method.setAccessible(true);
            method.invoke(player);
        } catch (NoSuchMethodException | IllegalAccessException | InvocationTargetException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean hand(ServerPlayer player, ItemStack expected) {
        ItemStack held = player.getMainHandItem();
        return held.getCount() == expected.getCount()
                && (held.isEmpty() || ItemStack.isSameItemSameComponents(held, expected));
    }

    private static boolean sent(Mock mock, Class<?> type) {
        mock.channel().runPendingTasks();
        boolean found = false;
        Object packet;
        while ((packet = mock.channel().readOutbound()) != null) {
            found |= type.isInstance(packet);
        }
        return found;
    }

    private static void requireSwitches(
            GameTestHelper helper, boolean consume, boolean enter, boolean leave, String when) {
        require(
                helper,
                (PlayerActionMixinSupport.consume() != null) == consume
                        && (PlayerActionMixinSupport.beds() != null) == enter
                        && (PlayerActionMixinSupport.leave() != null) == leave,
                "wrong switches with " + when);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void consumeAndBedMixinsApplied(GameTestHelper helper) {
        for (String mixin :
                List.of(
                        "LivingEntityConsumeMixin",
                        "EventHooksSleepMixin",
                        "ServerPlayerBedLeaveMixin")) {
            require(helper, MixinAudit.isApplied(mixin), mixin + " was not applied");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void eachConsumeAndBedSiteIsSwitchedOnOnlyByItsOwnListeners(
            GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        requireSwitches(helper, false, false, false, "no listener");
        try (Subscription s = bridge.hooks().consume().subscribe(e -> {})) {
            requireSwitches(helper, true, false, false, "consume only");
        }
        try (Subscription s = bridge.hooks().bedEnter().subscribe(e -> {})) {
            requireSwitches(helper, false, true, false, "bed enter only");
        }
        try (Subscription s = bridge.hooks().bedLeave().subscribe(e -> {})) {
            requireSwitches(helper, false, false, true, "bed leave only");
        }
        requireSwitches(helper, false, false, false, "after the listeners left");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void consumeAllowsRefusesAndChanges(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Mock mock = mock(helper);
        ServerPlayer player = mock.player();
        try (Seen seen = new Seen(bridge)) {
            player.getFoodData().setFoodLevel(10);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BREAD, 3));
            // The stack is read while the event runs, as a plugin does; it is copied on demand.
            List<dev.brms.eris.bridge.ItemSnapshot> read = new ArrayList<>();
            seen.onConsume = e -> read.add(e.item());
            use(player, InteractionHand.MAIN_HAND);
            require(helper, seen.consumes.size() == 1, "events " + seen.consumes.size());
            require(helper, !seen.consumes.get(0).offHand(), "hand");
            require(
                    helper,
                    "minecraft:bread".equals(read.get(0).typeKey()) && read.get(0).count() == 3,
                    "the event carries the stack as it was: " + read.get(0));
            require(helper, hand(player, new ItemStack(Items.BREAD, 2)), "eaten");
            require(helper, player.getFoodData().getFoodLevel() == 15, "fed");

            seen.onConsume = e -> e.cancelled(true);
            sent(mock, Object.class);
            use(player, InteractionHand.MAIN_HAND);
            require(helper, hand(player, new ItemStack(Items.BREAD, 2)), "refused keeps the item");
            require(helper, player.getFoodData().getFoodLevel() == 15, "refused feeds nothing");
            require(helper, !player.isUsingItem(), "refused stops the use");
            require(
                    helper,
                    sent(mock, ClientboundContainerSetContentPacket.class),
                    "no inventory resend after a refusal");

            // A changed item acts in place of the real one and its remainder takes the hand.
            seen.onConsume =
                    e -> e.item(bridge.itemCodec().snapshot(new ItemStack(Items.APPLE, 5)));
            use(player, InteractionHand.MAIN_HAND);
            require(
                    helper,
                    hand(player, new ItemStack(Items.APPLE, 4)),
                    "edited item " + player.getMainHandItem());

            player.getFoodData().setFoodLevel(10);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BREAD, 3));
            seen.onConsume =
                    e ->
                            e.replacement(
                                    Optional.of(
                                            bridge.itemCodec()
                                                    .snapshot(new ItemStack(Items.STICK, 7))));
            use(player, InteractionHand.MAIN_HAND);
            require(helper, hand(player, new ItemStack(Items.STICK, 7)), "replacement");
            require(helper, player.getFoodData().getFoodLevel() == 15, "replacement still feeds");

            // The hand ends as it began, which the game would not send by itself: the client
            // predicted one bread less.
            player.getFoodData().setFoodLevel(10);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BREAD, 3));
            seen.onConsume =
                    e ->
                            e.replacement(
                                    Optional.of(
                                            bridge.itemCodec()
                                                    .snapshot(new ItemStack(Items.BREAD, 3))));
            player.containerMenu.broadcastChanges();
            sent(mock, Object.class);
            use(player, InteractionHand.MAIN_HAND);
            require(helper, hand(player, new ItemStack(Items.BREAD, 3)), "same stack back");
            require(
                    helper,
                    sent(mock, ClientboundContainerSetContentPacket.class),
                    "no inventory resend after a completed use");

            // A plugin that stops the use itself: nothing is used up.
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BREAD, 3));
            seen.onConsume = e -> player.stopUsingItem();
            use(player, InteractionHand.MAIN_HAND);
            require(helper, hand(player, new ItemStack(Items.BREAD, 3)), "stopped use");

            // Off hand, a drink.
            seen.onConsume = e -> {};
            seen.consumes.clear();
            player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.MILK_BUCKET));
            use(player, InteractionHand.OFF_HAND);
            require(
                    helper,
                    seen.consumes.size() == 1 && seen.consumes.get(0).offHand(),
                    "off hand");
            require(helper, player.getOffhandItem().is(Items.BUCKET), "milk remainder");
        } finally {
            remove(helper, mock);
        }
        helper.succeed();
    }

    /** Item conservation: every meal ends in exactly the stack the plugin's answer implies. */
    @GameTest(template = "empty", batch = BATCH)
    public static void thousandMealsNeitherLoseNorDoubleItems(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Mock mock = mock(helper);
        ServerPlayer player = mock.player();
        Random random = new Random(42);
        try (Seen seen = new Seen(bridge)) {
            AABB around = player.getBoundingBox().inflate(4);
            int dropsBefore = helper.getLevel().getEntitiesOfClass(ItemEntity.class, around).size();
            for (int i = 0; i < 1000; i++) {
                int count = 2 + random.nextInt(60);
                int choice = random.nextInt(4);
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BREAD, count));
                player.getInventory().setItem(20, new ItemStack(Items.BREAD, 11));
                seen.onConsume =
                        switch (choice) {
                            case 0 -> e -> {};
                            case 1 -> e -> e.cancelled(true);
                            case 2 ->
                                    e ->
                                            e.item(
                                                    bridge.itemCodec()
                                                            .snapshot(
                                                                    new ItemStack(Items.APPLE, 9)));
                            default ->
                                    e ->
                                            e.replacement(
                                                    Optional.of(
                                                            bridge.itemCodec()
                                                                    .snapshot(
                                                                            new ItemStack(
                                                                                    Items.STICK,
                                                                                    3))));
                        };
                use(player, InteractionHand.MAIN_HAND);
                ItemStack expected =
                        switch (choice) {
                            case 0 -> new ItemStack(Items.BREAD, count - 1);
                            case 1 -> new ItemStack(Items.BREAD, count);
                            case 2 -> new ItemStack(Items.APPLE, 8);
                            default -> new ItemStack(Items.STICK, 3);
                        };
                require(
                        helper,
                        hand(player, expected),
                        "meal " + i + " choice " + choice + ": " + player.getMainHandItem());
                require(
                        helper,
                        player.getInventory().getItem(20).getCount() == 11,
                        "another slot changed");
            }
            require(
                    helper,
                    helper.getLevel().getEntitiesOfClass(ItemEntity.class, around).size()
                            == dropsBefore,
                    "items were dropped");
        } finally {
            player.getInventory().clearContent();
            remove(helper, mock);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void fakePlayersConsumeWithoutEvents(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer fake =
                FakePlayerFactory.get(
                        helper.getLevel(), new GameProfile(UUID.randomUUID(), "eris-c-fake"));
        try (Seen seen = new Seen(bridge)) {
            seen.onConsume = e -> e.cancelled(true);
            fake.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BREAD, 2));
            use(fake, InteractionHand.MAIN_HAND);
            require(helper, fake.getMainHandItem().getCount() == 1, "the fake player ate");
            require(helper, seen.consumes.isEmpty(), "a fake player fired");
            fake.getInventory().clearContent();
        }
        helper.succeed();
    }

    private static BlockPos bed(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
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
        return head;
    }

    private static void time(ServerLevel level, long dayTime) {
        level.setDayTime(dayTime);
        level.setWeatherParameters(100_000, 0, false, false);
        level.updateSkyBrightness();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void bedEnterSeesTheResultAndMayChangeIt(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerLevel level = helper.getLevel();
        long before = level.getDayTime();
        Mock mock = mock(helper);
        ServerPlayer player = mock.player();
        BlockPos head = bed(helper);
        // Creative: monsters of neighbouring tests do not make the bed unsafe.
        player.setGameMode(GameType.CREATIVE);
        try (Seen seen = new Seen(bridge)) {
            time(level, 6000);
            var result = player.startSleepInBed(head);
            require(
                    helper,
                    result.left().orElse(null) == Player.BedSleepingProblem.NOT_POSSIBLE_NOW,
                    "day: " + result);
            require(
                    helper,
                    seen.enters.size() == 1
                            && seen.enters.get(0).result() == BedEnter.Result.NOT_POSSIBLE_NOW,
                    "day event");

            seen.onEnter = e -> e.use(Tri.TRUE);
            result = player.startSleepInBed(head);
            require(helper, result.right().isPresent() && player.isSleeping(), "allowed by day");
            player.stopSleepInBed(true, true);

            time(level, 18000);
            seen.onEnter = e -> e.use(Tri.FALSE);
            result = player.startSleepInBed(head);
            require(
                    helper,
                    result.left().orElse(null) == Player.BedSleepingProblem.OTHER_PROBLEM
                            && !player.isSleeping(),
                    "refused: " + result);

            seen.onEnter = e -> e.use(Tri.TRUE);
            Consumer<CanPlayerSleepEvent> mod =
                    e -> {
                        if (e.getEntity() == player) {
                            e.setProblem(Player.BedSleepingProblem.NOT_SAFE);
                        }
                    };
            NeoForge.EVENT_BUS.addListener(mod);
            try {
                result = player.startSleepInBed(head);
                require(
                        helper,
                        result.left().orElse(null) == Player.BedSleepingProblem.NOT_SAFE
                                && !player.isSleeping(),
                        "a mod's refusal beats a plugin's allow: " + result);
            } finally {
                NeoForge.EVENT_BUS.unregister(mod);
            }

            seen.enters.clear();
            seen.onEnter = e -> {};
            result = player.startSleepInBed(head);
            require(helper, result.right().isPresent() && player.isSleeping(), "night: " + result);
            require(helper, seen.enters.size() == 1, "ok event");
            seen.enters.clear();
            player.startSleepInBed(head);
            require(helper, seen.enters.isEmpty(), "asleep already: nothing fires");
        } finally {
            time(level, before);
            player.stopSleepInBed(true, true);
            remove(helper, mock);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void bedLeaveMayKeepThePlayerAsleep(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerLevel level = helper.getLevel();
        long before = level.getDayTime();
        Mock mock = mock(helper);
        ServerPlayer player = mock.player();
        BlockPos head = bed(helper);
        player.setGameMode(GameType.CREATIVE);
        try (Seen seen = new Seen(bridge)) {
            time(level, 18000);
            player.stopSleepInBed(false, true);
            require(helper, seen.leaves.isEmpty(), "awake: nothing fires");
            player.startSleepInBed(head);
            require(helper, player.isSleeping(), "asleep");

            seen.onLeave = e -> e.cancelled(true);
            player.stopSleepInBed(false, true);
            require(helper, player.isSleeping(), "a refused leave keeps the player asleep");
            // Damage and the button both end here.
            player.stopSleeping();
            require(helper, player.isSleeping(), "stopSleeping goes the same way");
            require(helper, seen.leaves.size() == 2, "events " + seen.leaves.size());
            require(
                    helper,
                    seen.leaves.get(0).bed().pos().x() == head.getX()
                            && seen.leaves.get(0).bed().pos().z() == head.getZ(),
                    "the bed");

            seen.onLeave = e -> {};
            player.stopSleepInBed(false, true);
            require(helper, !player.isSleeping(), "allowed");
        } finally {
            time(level, before);
            player.stopSleepInBed(true, true);
            remove(helper, mock);
        }
        helper.succeed();
    }
}
