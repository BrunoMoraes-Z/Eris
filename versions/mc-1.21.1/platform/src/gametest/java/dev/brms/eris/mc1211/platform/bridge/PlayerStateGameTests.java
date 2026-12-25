// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.EntityHooks;
import dev.brms.eris.bridge.FoodChange;
import dev.brms.eris.bridge.GameModeChange;
import dev.brms.eris.bridge.GameModeKind;
import dev.brms.eris.bridge.HealthRegain;
import dev.brms.eris.bridge.PlayerHooks;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.OrderProbe;
import dev.brms.eris.mc1211.platform.PlayerStateMixinSupport;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundSetHealthPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.commands.DefaultGameModeCommands;
import net.minecraft.server.commands.GameModeCommand;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.Difficulty;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.projectile.WitherSkull;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CakeBlock;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The game mode, food and health hooks of ADR-043 (sections 2 and 3). Each test subscribes and
 * closes its listeners in the same tick; the one test that spans ticks has its own batch.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class PlayerStateGameTests {

    private static final String BATCH = "eris_state";

    private PlayerStateGameTests() {}

    // --- fixture -----------------------------------------------------------------------------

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

    /** What the listeners saw, and what they answer. */
    private static final class Seen implements AutoCloseable {
        final List<GameModeChange> modes = new ArrayList<>();
        final List<FoodChange> foods = new ArrayList<>();
        final List<HealthRegain> heals = new ArrayList<>();
        Consumer<GameModeChange> onMode = e -> {};
        Consumer<FoodChange> onFood = e -> {};
        Consumer<HealthRegain> onHeal = e -> {};
        private final List<Subscription> subscriptions = new ArrayList<>();

        Seen(ErisGameBridge bridge) {
            PlayerHooks players = bridge.hooks();
            EntityHooks entities = bridge.entityHooks();
            subscriptions.add(
                    players.gameModeChange()
                            .subscribe(e -> {
                                modes.add(e);
                                onMode.accept(e);
                            }));
            subscriptions.add(
                    players.foodChange()
                            .subscribe(e -> {
                                foods.add(e);
                                onFood.accept(e);
                            }));
            subscriptions.add(
                    entities.regainHealth()
                            .subscribe(e -> {
                                heals.add(e);
                                onHeal.accept(e);
                            }));
        }

        void forget() {
            modes.clear();
            foods.clear();
            heals.clear();
            onMode = e -> {};
            onFood = e -> {};
            onHeal = e -> {};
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
                        new GameProfile(id, "eris-s-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        // Mods such as Curios send their payloads on login: the mock must have their channels.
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

    private static FakePlayer fake(GameTestHelper helper) {
        return FakePlayerFactory.get(
                helper.getLevel(), new GameProfile(UUID.randomUUID(), "eris-s-fake"));
    }

    private static void food(ServerPlayer player, int level, float saturation) {
        player.getFoodData().setFoodLevel(level);
        player.getFoodData().setSaturation(saturation);
        player.getFoodData().setExhaustion(0);
    }

    private static void requireFood(
            GameTestHelper helper, ServerPlayer player, int level, float saturation, String when) {
        require(
                helper,
                player.getFoodData().getFoodLevel() == level
                        && Math.abs(player.getFoodData().getSaturationLevel() - saturation) < 1e-4,
                when
                        + ": food "
                        + player.getFoodData().getFoodLevel()
                        + " saturation "
                        + player.getFoodData().getSaturationLevel()
                        + ", expected "
                        + level
                        + " "
                        + saturation);
    }

    /** Eats one bread the way the end of a use does; true when the bread was used up. */
    private static boolean eatBread(ServerPlayer player) {
        ItemStack bread = new ItemStack(Items.BREAD);
        bread.finishUsingItem(player.serverLevel(), player);
        return bread.isEmpty();
    }

    /** Whether the next player tick sends the health packet. */
    private static boolean healthSent(Mock mock) {
        mock.channel().runPendingTasks();
        while (mock.channel().readOutbound() != null) {
            // Drain what was sent before the tick.
        }
        mock.player().doTick();
        mock.channel().runPendingTasks();
        boolean found = false;
        Object sent;
        while ((sent = mock.channel().readOutbound()) != null) {
            found |= sent instanceof ClientboundSetHealthPacket;
        }
        return found;
    }

    /** Sends what is pending, and checks that a tick without a change then sends nothing. */
    private static void settle(GameTestHelper helper, Mock mock) {
        healthSent(mock);
        require(helper, !healthSent(mock), "control: a health packet without any change");
    }

    /** Runs {@code body} with a difficulty and natural regeneration, and restores both. */
    private static void withDifficulty(
            GameTestHelper helper, Difficulty difficulty, Runnable body) {
        MinecraftServer server = helper.getLevel().getServer();
        Difficulty before = helper.getLevel().getDifficulty();
        GameRules.BooleanValue rule =
                helper.getLevel().getGameRules().getRule(GameRules.RULE_NATURAL_REGENERATION);
        boolean regeneration = rule.get();
        server.setDifficulty(difficulty, true);
        rule.set(true, server);
        try {
            body.run();
        } finally {
            rule.set(regeneration, server);
            server.setDifficulty(before, true);
        }
    }

    private static void command(GameTestHelper helper, String line) {
        MinecraftServer server = helper.getLevel().getServer();
        server.getCommands()
                .performPrefixedCommand(
                        server.createCommandSourceStack().withSuppressedOutput(), line);
    }

    /** The handler Mixin merged into {@code target}, for a path the GameTest server cannot take. */
    private static Method merged(Class<?> target, String name) {
        for (Method method : target.getDeclaredMethods()) {
            if (method.getName().endsWith(name)) {
                method.setAccessible(true);
                return method;
            }
        }
        throw new IllegalStateException("no merged " + name + " in " + target.getName());
    }

    private static Object invoke(Method method, Object instance, Object... arguments) {
        try {
            return method.invoke(instance, arguments);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static <T extends LivingEntity> T living(
            GameTestHelper helper, EntityType<T> type, float health) {
        T entity = type.create(helper.getLevel());
        BlockPos at = helper.absolutePos(new BlockPos(4, 3, 4));
        entity.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        require(helper, helper.getLevel().addFreshEntity(entity), "not added: " + type);
        entity.setHealth(health);
        return entity;
    }

    private static void requireHeal(
            GameTestHelper helper,
            Seen seen,
            HealthRegain.Cause cause,
            double amount,
            boolean fast,
            String what) {
        require(helper, seen.heals.size() == 1, what + ": " + seen.heals.size() + " heal events");
        HealthRegain event = seen.heals.get(0);
        require(
                helper,
                event.cause() == cause
                        && Math.abs(event.amount() - amount) < 1e-4
                        && event.fast() == fast,
                what + ": " + event.cause() + " " + event.amount() + " fast=" + event.fast());
        seen.heals.clear();
    }

    // --- applied, switches, idle ---------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void playerStateMixinsApplied(GameTestHelper helper) {
        try {
            // Mixin applies on class load: load every target first.
            for (String target :
                    List.of(
                            "net.minecraft.server.commands.GameModeCommand",
                            "net.minecraft.server.commands.DefaultGameModeCommands",
                            "net.minecraft.world.level.block.CakeBlock",
                            "net.minecraft.world.effect.SaturationMobEffect",
                            "net.minecraft.world.effect.RegenerationMobEffect",
                            "net.minecraft.world.effect.HealOrHarmMobEffect",
                            "net.minecraft.world.entity.boss.wither.WitherBoss",
                            "net.minecraft.world.entity.projectile.WitherSkull")) {
                Class.forName(target, true, PlayerStateGameTests.class.getClassLoader());
            }
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(e);
        }
        for (String mixin :
                List.of(
                        "CommonHooksGameModeMixin",
                        "GameModeCommandMixin",
                        "DefaultGameModeCommandMixin",
                        "ServerGamePacketListenerImplHardcoreMixin",
                        "PlayerFoodMixin",
                        "FoodDataMixin",
                        "CakeBlockMixin",
                        "SaturationMobEffectMixin",
                        "RegenerationMobEffectMixin",
                        "HealOrHarmMobEffectMixin",
                        "WitherBossMixin",
                        "WitherSkullMixin",
                        "EventHooksHealMixin")) {
            require(helper, MixinAudit.isApplied(mixin), mixin + " was not applied");
        }
        helper.succeed();
    }

    private static void requireSwitches(
            GameTestHelper helper, boolean mode, boolean food, boolean heal, String when) {
        require(
                helper,
                (PlayerStateMixinSupport.gameModes() != null) == mode
                        && (PlayerStateMixinSupport.food() != null) == food
                        && (PlayerStateMixinSupport.heals() != null) == heal,
                "wrong switches with " + when);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void eachStateSiteIsSwitchedOnOnlyByItsOwnListeners(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        requireSwitches(helper, false, false, false, "no listener");
        try (Subscription mode = bridge.hooks().gameModeChange().subscribe(e -> {})) {
            requireSwitches(helper, true, false, false, "game mode only");
        }
        try (Subscription food = bridge.hooks().foodChange().subscribe(e -> {})) {
            requireSwitches(helper, false, true, false, "food only");
        }
        try (Subscription heal = bridge.entityHooks().regainHealth().subscribe(e -> {})) {
            requireSwitches(helper, false, false, true, "health only");
        }
        requireSwitches(helper, false, false, false, "after the listeners left");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void withoutListenersTheGameIsUnchanged(GameTestHelper helper) {
        requireSwitches(helper, false, false, false, "no listener");
        Mock mock = mock(helper);
        ServerPlayer player = mock.player();
        try {
            command(helper, "gamemode creative " + player.getScoreboardName());
            require(helper, player.gameMode.getGameModeForPlayer() == GameType.CREATIVE, "mode");
            require(helper, player.setGameMode(GameType.SURVIVAL), "back to survival");
            food(player, 10, 0);
            require(helper, eatBread(player), "bread not used up");
            requireFood(helper, player, 15, 6, "bread");
            Pig pig = living(helper, EntityType.PIG, 5);
            pig.heal(2);
            require(helper, pig.getHealth() == 7, "heal: " + pig.getHealth());
            pig.discard();
        } finally {
            remove(helper, mock);
        }
        helper.succeed();
    }

    // --- game mode -----------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void gameModeChangeAllowCancelAndCauses(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Mock mock = mock(helper);
        ServerPlayer player = mock.player();
        String name = player.getScoreboardName();
        List<GameModeKind> during = new ArrayList<>();
        try (Seen seen = new Seen(bridge)) {
            seen.onMode = e -> during.add(e.player().gameMode());
            command(helper, "gamemode creative " + name);
            requireMode(helper, seen, GameModeKind.CREATIVE, GameModeChange.Cause.COMMAND);
            require(helper, during.equals(List.of(GameModeKind.SURVIVAL)), "not before: " + during);
            require(helper, player.isCreative(), "allowed change not applied");

            // The same mode: no event, and the note does not label the next change.
            command(helper, "gamemode creative " + name);
            require(helper, seen.modes.isEmpty(), "event for the current mode");
            player.setGameMode(GameType.ADVENTURE);
            requireMode(helper, seen, GameModeKind.ADVENTURE, GameModeChange.Cause.UNKNOWN);

            // A note is used once: the next change of the same tick is nobody's.
            command(helper, "gamemode creative " + name);
            requireMode(helper, seen, GameModeKind.CREATIVE, GameModeChange.Cause.COMMAND);
            player.setGameMode(GameType.ADVENTURE);
            requireMode(helper, seen, GameModeKind.ADVENTURE, GameModeChange.Cause.UNKNOWN);

            seen.onMode = e -> e.cancelled(true);
            command(helper, "gamemode spectator " + name);
            requireMode(helper, seen, GameModeKind.SPECTATOR, GameModeChange.Cause.COMMAND);
            requireUnchanged(helper, player, GameType.ADVENTURE);
            require(
                    helper,
                    !player.setGameMode(GameType.SURVIVAL),
                    "a refused change answers true");
            requireUnchanged(helper, player, GameType.ADVENTURE);
            seen.forget();

            bridge.wrap(player).setGameMode(GameModeKind.SURVIVAL);
            requireMode(helper, seen, GameModeKind.SURVIVAL, GameModeChange.Cause.PLUGIN);
            require(helper, player.gameMode.getGameModeForPlayer() == GameType.SURVIVAL, "plugin");

            // The GameTest server has no forced game mode and is not hardcore: run the merged
            // handlers of those two sites, then the change they precede.
            invoke(
                    merged(DefaultGameModeCommands.class, "eris$defaultCause"),
                    null,
                    player,
                    GameType.CREATIVE);
            player.setGameMode(GameType.CREATIVE);
            requireMode(helper, seen, GameModeKind.CREATIVE, GameModeChange.Cause.DEFAULT_GAMEMODE);
            invoke(
                    merged(player.connection.getClass(), "eris$hardcoreCause"),
                    player.connection,
                    player,
                    GameType.SPECTATOR);
            player.setGameMode(GameType.SPECTATOR);
            requireMode(helper, seen, GameModeKind.SPECTATOR, GameModeChange.Cause.HARDCORE_DEATH);
        } finally {
            remove(helper, mock);
        }
        helper.succeed();
    }

    private static void requireMode(
            GameTestHelper helper, Seen seen, GameModeKind mode, GameModeChange.Cause cause) {
        require(helper, seen.modes.size() == 1, seen.modes.size() + " game mode events");
        GameModeChange event = seen.modes.get(0);
        require(
                helper,
                event.newMode() == mode && event.cause() == cause,
                "got " + event.newMode() + " " + event.cause() + ", not " + mode + " " + cause);
        seen.modes.clear();
    }

    private static void requireUnchanged(
            GameTestHelper helper, ServerPlayer player, GameType mode) {
        require(
                helper,
                player.gameMode.getGameModeForPlayer() == mode,
                "mode is " + player.gameMode.getGameModeForPlayer() + ", not " + mode);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void gameModeFollowsModsAndSkipsFakePlayers(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Mock mock = mock(helper);
        ServerPlayer player = mock.player();
        Consumer<PlayerEvent.PlayerChangeGameModeEvent> cancels = e -> e.setCanceled(true);
        Consumer<PlayerEvent.PlayerChangeGameModeEvent> changes =
                e -> e.setNewGameMode(GameType.ADVENTURE);
        try (Seen seen = new Seen(bridge)) {
            NeoForge.EVENT_BUS.addListener(cancels);
            try {
                player.setGameMode(GameType.CREATIVE);
                require(helper, seen.modes.isEmpty(), "a mod's cancel fired the event");
                requireUnchanged(helper, player, GameType.SURVIVAL);
            } finally {
                NeoForge.EVENT_BUS.unregister(cancels);
            }
            NeoForge.EVENT_BUS.addListener(changes);
            try {
                player.setGameMode(GameType.CREATIVE);
                requireMode(helper, seen, GameModeKind.ADVENTURE, GameModeChange.Cause.UNKNOWN);
                requireUnchanged(helper, player, GameType.ADVENTURE);
            } finally {
                NeoForge.EVENT_BUS.unregister(changes);
            }
            seen.onMode = e -> e.cancelled(true);
            FakePlayer fake = fake(helper);
            fake.setGameMode(GameType.CREATIVE);
            require(helper, seen.modes.isEmpty(), "a fake player fired the event");
            requireUnchanged(helper, fake, GameType.CREATIVE);
        } finally {
            remove(helper, mock);
        }
        helper.succeed();
    }

    // --- food ----------------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void eatingAllowsRefusesAndChanges(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Mock mock = mock(helper);
        ServerPlayer player = mock.player();
        try (Seen seen = new Seen(bridge)) {
            food(player, 10, 1);
            seen.onFood =
                    e ->
                            require(
                                    helper,
                                    e.item().orElseThrow().equals(breadSnapshot(bridge))
                                            && e.player().foodLevel() == 10,
                                    "wrong item or old level");
            require(helper, eatBread(player), "bread not used up");
            require(helper, seen.foods.size() == 1, seen.foods.size() + " food events");
            require(helper, seen.foods.get(0).foodLevel() == 15, "level");
            requireFood(helper, player, 15, 7, "allowed");

            seen.forget();
            food(player, 10, 1);
            settle(helper, mock);
            seen.onFood = e -> e.cancelled(true);
            require(helper, eatBread(player), "a refused meal keeps the item");
            requireFood(helper, player, 10, 1, "refused");
            require(helper, healthSent(mock), "no health packet after a refused meal");

            food(player, 10, 1);
            seen.onFood = e -> e.foodLevel(12);
            eatBread(player);
            // The difference for the level, the item's own saturation (6).
            requireFood(helper, player, 12, 7, "changed");
            require(helper, healthSent(mock), "no health packet after a changed meal");

            // The level stays, so only the reset makes the game send the client its food again.
            food(player, 10, 1);
            settle(helper, mock);
            seen.onFood = e -> e.foodLevel(10);
            eatBread(player);
            requireFood(helper, player, 10, 7, "changed saturation only");
            require(helper, healthSent(mock), "no health packet after an unchanged level");

            food(player, 10, 1);
            seen.onFood = e -> e.foodLevel(99);
            eatBread(player);
            requireFood(helper, player, 20, 7, "above the limit");

            food(player, 10, 1);
            seen.onFood = e -> e.foodLevel(-5);
            eatBread(player);
            requireFood(helper, player, 0, 0, "below the limit");

            seen.forget();
            food(player, 18, 0);
            eatBread(player);
            require(helper, seen.foods.get(0).foodLevel() == 23, "not reported above 20");
            requireFood(helper, player, 20, 6, "game's own limit");
        } finally {
            remove(helper, mock);
        }
        helper.succeed();
    }

    private static dev.brms.eris.bridge.ItemSnapshot breadSnapshot(ErisGameBridge bridge) {
        return bridge.itemCodec().snapshot(new ItemStack(Items.BREAD));
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void cakeAndSaturationEffect(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Mock mock = mock(helper);
        ServerPlayer player = mock.player();
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(3, 3, 3));
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        try (Seen seen = new Seen(bridge)) {
            Runnable slice =
                    () -> {
                        level.setBlock(pos, Blocks.CAKE.defaultBlockState(), 2 | 16);
                        level.getBlockState(pos).useWithoutItem(level, player, hit);
                        require(
                                helper,
                                level.getBlockState(pos).getValue(CakeBlock.BITES) == 1,
                                "the slice was not eaten");
                    };
            food(player, 10, 0);
            slice.run();
            require(helper, seen.foods.size() == 1, seen.foods.size() + " cake events");
            require(helper, seen.foods.get(0).foodLevel() == 12, "cake level");
            require(helper, seen.foods.get(0).item().isEmpty(), "cake reports an item");
            requireFood(helper, player, 12, 0.4f, "allowed cake");

            food(player, 10, 3);
            settle(helper, mock);
            seen.onFood = e -> e.cancelled(true);
            slice.run();
            requireFood(helper, player, 10, 3, "refused cake");
            require(helper, healthSent(mock), "no health packet after refused cake");

            food(player, 10, 0);
            seen.onFood = e -> e.foodLevel(16);
            slice.run();
            // Saturation from the difference: 6 * 0.1 * 2.
            requireFood(helper, player, 16, 1.2f, "changed cake");
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2 | 16);

            seen.forget();
            food(player, 10, 0);
            MobEffects.SATURATION.value().applyEffectTick(player, 2);
            require(helper, seen.foods.size() == 1, seen.foods.size() + " effect events");
            require(helper, seen.foods.get(0).foodLevel() == 13, "effect level");
            requireFood(helper, player, 13, 6, "allowed effect");

            food(player, 10, 0);
            settle(helper, mock);
            seen.onFood = e -> e.cancelled(true);
            MobEffects.SATURATION.value().applyEffectTick(player, 2);
            requireFood(helper, player, 10, 0, "refused effect");
            require(helper, healthSent(mock), "no health packet after a refused effect");

            seen.onFood = e -> e.foodLevel(11);
            MobEffects.SATURATION.value().applyEffectTick(player, 2);
            requireFood(helper, player, 11, 2, "changed effect");
        } finally {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2 | 16);
            remove(helper, mock);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void exhaustionAllowsRefusesAndChanges(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Mock mock = mock(helper);
        ServerPlayer player = mock.player();
        try (Seen seen = new Seen(bridge)) {
            withDifficulty(
                    helper,
                    Difficulty.NORMAL,
                    () -> {
                        Runnable tick =
                                () -> {
                                    player.getFoodData().setExhaustion(5);
                                    player.getFoodData().tick(player);
                                    require(
                                            helper,
                                            player.getFoodData().getExhaustionLevel() == 1,
                                            "exhaustion not spent");
                                };
                        food(player, 10, 0);
                        tick.run();
                        require(helper, seen.foods.size() == 1, seen.foods.size() + " events");
                        require(helper, seen.foods.get(0).foodLevel() == 9, "level");
                        require(helper, seen.foods.get(0).item().isEmpty(), "item");
                        requireFood(helper, player, 9, 0, "allowed");

                        food(player, 10, 0);
                        seen.onFood = e -> e.cancelled(true);
                        tick.run();
                        requireFood(helper, player, 10, 0, "refused");

                        food(player, 10, 0);
                        seen.onFood = e -> e.foodLevel(4);
                        tick.run();
                        requireFood(helper, player, 4, 0, "changed");

                        food(player, 10, 0);
                        seen.onFood = e -> e.foodLevel(40);
                        tick.run();
                        requireFood(helper, player, 20, 0, "limited");

                        seen.forget();
                        food(player, 0, 0);
                        tick.run();
                        require(helper, seen.foods.size() == 1, "0 to 0 fires, as on Paper");

                        // Saturation pays first: the food level does not move and nothing fires.
                        seen.forget();
                        food(player, 10, 5);
                        tick.run();
                        require(helper, seen.foods.isEmpty(), "event while saturation pays");
                    });
        } finally {
            remove(helper, mock);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void fakePlayersFireNoFoodEvent(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        try (Seen seen = new Seen(bridge)) {
            seen.onFood = e -> e.cancelled(true);
            FakePlayer fake = fake(helper);
            food(fake, 10, 0);
            eatBread(fake);
            requireFood(helper, fake, 15, 6, "fake meal");
            MobEffects.SATURATION.value().applyEffectTick(fake, 0);
            requireFood(helper, fake, 16, 8, "fake effect");
            withDifficulty(
                    helper,
                    Difficulty.NORMAL,
                    () -> {
                        food(fake, 10, 0);
                        fake.getFoodData().setExhaustion(5);
                        fake.getFoodData().tick(fake);
                    });
            requireFood(helper, fake, 9, 0, "fake exhaustion");
            require(helper, seen.foods.isEmpty(), "a fake player fired the food event");
        }
        helper.succeed();
    }

    // --- health --------------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void healingAllowsRefusesAndChanges(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Pig pig = living(helper, EntityType.PIG, 2);
        try (Seen seen = new Seen(bridge)) {
            pig.heal(1);
            requireHeal(helper, seen, HealthRegain.Cause.CUSTOM, 1, false, "heal");
            require(helper, pig.getHealth() == 3, "allowed: " + pig.getHealth());

            seen.onHeal = e -> e.cancelled(true);
            pig.heal(1);
            require(helper, pig.getHealth() == 3, "refused: " + pig.getHealth());

            seen.onHeal = e -> e.amount(4);
            pig.heal(1);
            require(helper, pig.getHealth() == 7, "changed: " + pig.getHealth());

            for (double nothing : new double[] {0, -3, Double.NaN}) {
                seen.onHeal = e -> e.amount(nothing);
                pig.heal(1);
                require(helper, pig.getHealth() == 7, nothing + " healed: " + pig.getHealth());
            }

            seen.forget();
            pig.setHealth(pig.getMaxHealth());
            pig.heal(1);
            require(helper, seen.heals.size() == 1, "full health fires, as on Paper");

            seen.forget();
            pig.heal(0);
            pig.setHealth(0);
            pig.heal(1);
            require(helper, seen.heals.isEmpty(), "event for nothing or for the dead");
            Pig outside = EntityType.PIG.create(helper.getLevel());
            outside.setHealth(1);
            outside.heal(1);
            require(helper, seen.heals.isEmpty(), "event for an entity that is not in the world");
        } finally {
            pig.discard();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void healingFollowsMods(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Pig pig = living(helper, EntityType.PIG, 2);
        Consumer<LivingHealEvent> cancels = e -> e.setCanceled(true);
        Consumer<LivingHealEvent> changes = e -> e.setAmount(5);
        try (Seen seen = new Seen(bridge)) {
            NeoForge.EVENT_BUS.addListener(cancels);
            try {
                pig.heal(1);
                require(helper, seen.heals.isEmpty(), "a mod's cancel fired the event");
                require(helper, pig.getHealth() == 2, "healed: " + pig.getHealth());
            } finally {
                NeoForge.EVENT_BUS.unregister(cancels);
            }
            NeoForge.EVENT_BUS.addListener(changes);
            try {
                pig.heal(1);
                requireHeal(helper, seen, HealthRegain.Cause.CUSTOM, 5, false, "mod amount");
                require(helper, pig.getHealth() == 7, "health: " + pig.getHealth());
            } finally {
                NeoForge.EVENT_BUS.unregister(changes);
            }
        } finally {
            pig.discard();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void healCausesOfEffectsAndTheWither(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerLevel level = helper.getLevel();
        Pig pig = living(helper, EntityType.PIG, 1);
        Zombie zombie = living(helper, EntityType.ZOMBIE, 1);
        try (Seen seen = new Seen(bridge)) {
            MobEffects.REGENERATION.value().applyEffectTick(pig, 0);
            requireHeal(helper, seen, HealthRegain.Cause.MAGIC_REGEN, 1, false, "regeneration");
            MobEffects.HEAL.value().applyEffectTick(pig, 0);
            requireHeal(helper, seen, HealthRegain.Cause.MAGIC, 4, false, "instant health");
            pig.setHealth(1);
            MobEffects.HEAL.value().applyInstantenousEffect(null, null, pig, 0, 1.0);
            requireHeal(helper, seen, HealthRegain.Cause.MAGIC, 4, false, "thrown health");
            MobEffects.HARM.value().applyInstantenousEffect(null, null, zombie, 0, 1.0);
            requireHeal(helper, seen, HealthRegain.Cause.MAGIC, 4, false, "harm on an undead");

            // The charge, then the healing over time.
            withDifficulty(
                    helper,
                    Difficulty.NORMAL,
                    () -> {
                        WitherBoss wither = living(helper, EntityType.WITHER, 100);
                        Method step = merged(WitherBoss.class, "customServerAiStep");
                        wither.setInvulnerableTicks(200);
                        wither.tickCount = 10;
                        invoke(step, wither);
                        requireHeal(
                                helper, seen, HealthRegain.Cause.WITHER_SPAWN, 10, false, "charge");
                        wither.setInvulnerableTicks(0);
                        wither.tickCount = 20;
                        invoke(step, wither);
                        requireHeal(helper, seen, HealthRegain.Cause.REGEN, 1, false, "wither");
                        wither.discard();

                        // A skull that kills heals its owner.
                        pig.setHealth(1);
                        Pig victim = living(helper, EntityType.PIG, 1);
                        WitherSkull skull = new WitherSkull(level, pig, Vec3.ZERO);
                        invoke(
                                merged(WitherSkull.class, "onHitEntity"),
                                skull,
                                new EntityHitResult(victim));
                        requireHeal(helper, seen, HealthRegain.Cause.WITHER, 5, false, "skull");
                        victim.discard();
                    });
        } finally {
            pig.discard();
            zombie.discard();
        }
        helper.succeed();
    }

    /** Ticks the food data until a heal is asked about, at most {@code limit} times. */
    private static void tickUntilHeal(ServerPlayer player, Seen seen, int limit) {
        for (int i = 0; i < limit && seen.heals.isEmpty(); i++) {
            player.getFoodData().tick(player);
        }
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void healCausesOfFoodAndPeaceful(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Mock mock = mock(helper);
        ServerPlayer player = mock.player();
        try (Seen seen = new Seen(bridge)) {
            withDifficulty(
                    helper,
                    Difficulty.NORMAL,
                    () -> {
                        player.setHealth(10);
                        food(player, 20, 6);
                        tickUntilHeal(player, seen, 10);
                        requireHeal(helper, seen, HealthRegain.Cause.SATIATED, 1, true, "fast");

                        seen.onHeal = e -> e.cancelled(true);
                        player.setHealth(10);
                        food(player, 18, 0);
                        tickUntilHeal(player, seen, 80);
                        requireHeal(helper, seen, HealthRegain.Cause.SATIATED, 1, false, "slow");
                        require(helper, player.getHealth() == 10, "refused: " + player.getHealth());
                    });
            seen.forget();
            withDifficulty(
                    helper,
                    Difficulty.PEACEFUL,
                    () -> {
                        player.setHealth(10);
                        food(player, 17, 0);
                        player.tickCount = 20;
                        player.aiStep();
                        requireHeal(helper, seen, HealthRegain.Cause.REGEN, 1, false, "peaceful");
                        require(helper, player.getHealth() == 11, "health " + player.getHealth());
                    });
        } finally {
            remove(helper, mock);
        }
        helper.succeed();
    }

    /**
     * The order probe of ADR-043 section 9: a wrapper in Cataclysm's form on the {@code heal} call
     * whose receiver Eris notes. Spans a tick for the note's expiry, hence its own batch.
     */
    @GameTest(template = "empty", batch = "eris_state_probe")
    public static void healNoteSurvivesAModWrapAndExpires(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        require(helper, MixinAudit.isApplied("OrderProbeHealMixin"), "probe not applied");
        Mock mock = mock(helper);
        ServerPlayer player = mock.player();
        Seen seen = new Seen(bridge);
        Runnable finish =
                () -> {
                    OrderProbe.HEAL_ARMED = false;
                    OrderProbe.HEAL_SWALLOW = false;
                    OrderProbe.HEAL_FACTOR = 1;
                    OrderProbe.TRACE.clear();
                    seen.close();
                    remove(helper, mock);
                };
        try {
            OrderProbe.TRACE.clear();
            OrderProbe.HEAL_ARMED = true;
            OrderProbe.HEAL_FACTOR = 2;
            withDifficulty(
                    helper,
                    Difficulty.NORMAL,
                    () -> {
                        player.setHealth(10);
                        food(player, 20, 6);
                        tickUntilHeal(player, seen, 10);
                        requireHeal(helper, seen, HealthRegain.Cause.SATIATED, 2, true, "fast");
                        player.setHealth(10);
                        food(player, 18, 0);
                        tickUntilHeal(player, seen, 80);
                        requireHeal(helper, seen, HealthRegain.Cause.SATIATED, 2, false, "slow");
                        require(helper, player.getHealth() == 12, "health " + player.getHealth());
                        require(
                                helper,
                                OrderProbe.TRACE.equals(List.of("probeHeal", "probeHeal")),
                                "wrapper runs: " + OrderProbe.TRACE);

                        // The mod swallows the call: the note stays behind.
                        OrderProbe.HEAL_SWALLOW = true;
                        OrderProbe.TRACE.clear();
                        food(player, 18, 0);
                        for (int i = 0; i < 80; i++) {
                            player.getFoodData().tick(player);
                        }
                        require(helper, !OrderProbe.TRACE.isEmpty(), "nothing was swallowed");
                        require(helper, seen.heals.isEmpty(), "event for a swallowed heal");
                    });
        } catch (RuntimeException e) {
            finish.run();
            throw e;
        }
        long noted = helper.getLevel().getGameTime();
        helper.runAfterDelay(
                2,
                () -> {
                    try {
                        seen.forget();
                        player.setHealth(10);
                        atGameTime(helper, noted, () -> player.heal(1));
                        requireHeal(helper, seen, HealthRegain.Cause.CUSTOM, 1, false, "expired");
                    } finally {
                        finish.run();
                    }
                    helper.succeed();
                });
    }

    // --- cause notes ---------------------------------------------------------------------------

    /** Runs {@code body} as if the game time stood still since {@code time}, as when frozen. */
    private static void atGameTime(GameTestHelper helper, long time, Runnable body) {
        ServerLevelData data = (ServerLevelData) helper.getLevel().getLevelData();
        long now = data.getGameTime();
        data.setGameTime(time);
        try {
            body.run();
        } finally {
            data.setGameTime(now);
        }
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aHealNoteIsUsedOnce(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Pig pig = living(helper, EntityType.PIG, 1);
        try (Seen seen = new Seen(bridge)) {
            MobEffects.REGENERATION.value().applyEffectTick(pig, 0);
            requireHeal(helper, seen, HealthRegain.Cause.MAGIC_REGEN, 1, false, "regeneration");
            pig.heal(1);
            requireHeal(helper, seen, HealthRegain.Cause.CUSTOM, 1, false, "the heal after it");
        } finally {
            pig.discard();
        }
        helper.succeed();
    }

    /** A mod listener that heals inside a heal: another entity, then the same one. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aNestedHealKeepsTheCauseOfTheOuterOne(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Pig pig = living(helper, EntityType.PIG, 1);
        Pig other = living(helper, EntityType.PIG, 1);
        boolean[] nesting = new boolean[1];
        LivingEntity[] target = {other};
        Consumer<LivingHealEvent> steals =
                e -> {
                    if (e.getEntity() == pig && !nesting[0]) {
                        nesting[0] = true;
                        target[0].heal(2);
                        nesting[0] = false;
                    }
                };
        NeoForge.EVENT_BUS.addListener(steals);
        try (Seen seen = new Seen(bridge)) {
            for (LivingEntity healed : new LivingEntity[] {other, pig}) {
                target[0] = healed;
                pig.setHealth(1);
                seen.forget();
                MobEffects.REGENERATION.value().applyEffectTick(pig, 0);
                String what = healed == pig ? "same entity" : "other entity";
                require(helper, seen.heals.size() == 2, what + ": " + seen.heals.size());
                HealthRegain inner = seen.heals.get(0);
                HealthRegain outer = seen.heals.get(1);
                require(
                        helper,
                        inner.cause() == HealthRegain.Cause.CUSTOM && inner.amount() == 2,
                        what + ", inner: " + inner.cause() + " " + inner.amount());
                require(
                        helper,
                        outer.cause() == HealthRegain.Cause.MAGIC_REGEN && outer.amount() == 1,
                        what + ", outer: " + outer.cause() + " " + outer.amount());
            }
        } finally {
            NeoForge.EVENT_BUS.unregister(steals);
            pig.discard();
            other.discard();
        }
        helper.succeed();
    }

    /** A mod listener that changes a game mode inside a change: another player's, then its own. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aNestedModeChangeKeepsTheCauseOfTheOuterOne(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Mock mock = mock(helper);
        Mock second = mock(helper);
        ServerPlayer player = mock.player();
        ServerPlayer other = second.player();
        boolean[] done = new boolean[1];
        ServerPlayer[] target = {other};
        Consumer<PlayerEvent.PlayerChangeGameModeEvent> meddles =
                e -> {
                    if (e.getEntity() == player && !done[0]) {
                        done[0] = true;
                        target[0].setGameMode(GameType.ADVENTURE);
                    }
                };
        try (Seen seen = new Seen(bridge)) {
            NeoForge.EVENT_BUS.addListener(meddles);
            for (ServerPlayer changed : new ServerPlayer[] {other, player}) {
                done[0] = true;
                player.setGameMode(GameType.SURVIVAL);
                done[0] = false;
                target[0] = changed;
                seen.forget();
                command(helper, "gamemode creative " + player.getScoreboardName());
                String what = changed == player ? "same player" : "other player";
                require(helper, seen.modes.size() == 2, what + ": " + seen.modes.size());
                GameModeChange inner = seen.modes.get(0);
                GameModeChange outer = seen.modes.get(1);
                require(
                        helper,
                        inner.cause() == GameModeChange.Cause.UNKNOWN
                                && inner.newMode() == GameModeKind.ADVENTURE,
                        what + ", inner: " + inner.cause() + " " + inner.newMode());
                require(
                        helper,
                        outer.cause() == GameModeChange.Cause.COMMAND
                                && outer.newMode() == GameModeKind.CREATIVE,
                        what + ", outer: " + outer.cause() + " " + outer.newMode());
                requireUnchanged(helper, player, GameType.CREATIVE);
            }
        } finally {
            NeoForge.EVENT_BUS.unregister(meddles);
            remove(helper, mock);
            remove(helper, second);
        }
        helper.succeed();
    }

    /** A note whose call never came is nobody's a tick later, even with the game time frozen. */
    @GameTest(template = "empty", batch = "eris_state_expiry")
    public static void aModeNoteExpiresWithTheServerTick(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Mock mock = mock(helper);
        ServerPlayer player = mock.player();
        Seen seen = new Seen(bridge);
        Runnable finish =
                () -> {
                    seen.close();
                    remove(helper, mock);
                };
        long noted = helper.getLevel().getGameTime();
        invoke(merged(GameModeCommand.class, "eris$commandCause"), null, player, GameType.CREATIVE);
        helper.runAfterDelay(
                2,
                () -> {
                    try {
                        atGameTime(helper, noted, () -> player.setGameMode(GameType.CREATIVE));
                        requireMode(
                                helper, seen, GameModeKind.CREATIVE, GameModeChange.Cause.UNKNOWN);
                    } finally {
                        finish.run();
                    }
                    helper.succeed();
                });
    }

    // --- the boundary --------------------------------------------------------------------------

    /** A plugin's block writes must not join a capture that is running around the hook. */
    @GameTest(template = "empty", batch = BATCH)
    public static void blockCaptureIsSuspendedWhileAPluginIsAsked(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerLevel level = helper.getLevel();
        Mock mock = mock(helper);
        ServerPlayer player = mock.player();
        Pig pig = living(helper, EntityType.PIG, 1);
        List<String> wrong = new ArrayList<>();
        try (Seen seen = new Seen(bridge)) {
            seen.onHeal = e -> check(wrong, "health asked", !level.captureBlockSnapshots);
            seen.onFood = e -> check(wrong, "food asked", !level.captureBlockSnapshots);
            seen.onMode = e -> check(wrong, "game mode asked", !level.captureBlockSnapshots);
            level.captureBlockSnapshots = true;
            pig.heal(1);
            check(wrong, "health restored", level.captureBlockSnapshots);
            level.captureBlockSnapshots = true;
            food(player, 10, 0);
            MobEffects.SATURATION.value().applyEffectTick(player, 0);
            check(wrong, "food restored", level.captureBlockSnapshots);
            level.captureBlockSnapshots = true;
            player.setGameMode(GameType.CREATIVE);
            check(wrong, "game mode restored", level.captureBlockSnapshots);
            require(
                    helper,
                    seen.heals.size() == 1 && seen.foods.size() == 1 && seen.modes.size() == 1,
                    "not asked");
        } finally {
            level.captureBlockSnapshots = false;
            level.capturedBlockSnapshots.clear();
            pig.discard();
            remove(helper, mock);
        }
        require(helper, wrong.isEmpty(), "block capture: " + wrong);
        helper.succeed();
    }

    private static void check(List<String> wrong, String what, boolean right) {
        if (!right) {
            wrong.add(what);
        }
    }

    /** A failure inside the food hook leaves the game its own value. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aFailingFoodHookKeepsTheGamesValue(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        boolean[] armed = new boolean[1];
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        new GameProfile(UUID.randomUUID(), "eris-s-broken"),
                        ClientInformation.createDefault()) {
                    @Override
                    public UUID getUUID() {
                        // Once: the bridge asks for it to wrap the player, as a mod's class may
                        // fail there.
                        if (armed[0]) {
                            armed[0] = false;
                            throw new IllegalStateException("test player");
                        }
                        return super.getUUID();
                    }
                };
        try (Seen seen = new Seen(bridge)) {
            withDifficulty(
                    helper,
                    Difficulty.NORMAL,
                    () -> {
                        food(player, 10, 0);
                        player.getFoodData().setExhaustion(5);
                        armed[0] = true;
                        player.getFoodData().tick(player);
                    });
            require(helper, !armed[0], "the hook never failed");
            require(helper, seen.foods.isEmpty(), "asked in spite of the failure");
            requireFood(helper, player, 9, 0, "failed hook");
        }
        helper.succeed();
    }

    // --- load ----------------------------------------------------------------------------------

    private static final int MOBS = 200;
    private static final int HEALS = 1000;
    private static final int WARMUP_ROUNDS = 300;
    private static final int LOAD_ROUNDS = 100;

    /** {@code {nanos, bytes per heal}} of one round of {@link #HEALS} heals. */
    private static long[] healRound(com.sun.management.ThreadMXBean bean, List<Pig> pigs) {
        pigs.forEach(pig -> pig.setHealth(1));
        long allocated = bean.getCurrentThreadAllocatedBytes();
        long start = System.nanoTime();
        for (int i = 0; i < HEALS; i++) {
            pigs.get(i % MOBS).heal(1);
        }
        long nanos = System.nanoTime() - start;
        return new long[] {nanos, (bean.getCurrentThreadAllocatedBytes() - allocated) / HEALS};
    }

    private static void keepSmallest(long[] smallest, long[] round) {
        smallest[0] = Math.min(smallest[0], round[0]);
        smallest[1] = Math.min(smallest[1], round[1]);
    }

    /**
     * ADR-043 section 10: 200 hurt mobs with regeneration and 1000 heals, without a plugin and with
     * an empty listener, alternating so that both see the same machine and compiler. The WorldGuard
     * state needs the binding half.
     */
    @GameTest(template = "empty", batch = "eris_state_load")
    public static void healLoadStaysWithinBudget(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        com.sun.management.ThreadMXBean bean =
                (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        List<Pig> pigs = new ArrayList<>();
        try {
            for (int i = 0; i < MOBS; i++) {
                Pig pig = living(helper, EntityType.PIG, 1);
                pig.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 200));
                pigs.add(pig);
            }
            long[] none = {Long.MAX_VALUE, Long.MAX_VALUE};
            long[] listened = {Long.MAX_VALUE, Long.MAX_VALUE};
            int[] events = new int[1];
            // The first rounds warm up the compiler.
            for (int round = 0; round < WARMUP_ROUNDS + LOAD_ROUNDS; round++) {
                long[] without = healRound(bean, pigs);
                long[] with;
                try (Subscription heals =
                        bridge.entityHooks().regainHealth().subscribe(e -> events[0]++)) {
                    with = healRound(bean, pigs);
                }
                if (round >= WARMUP_ROUNDS) {
                    keepSmallest(none, without);
                    keepSmallest(listened, with);
                }
            }
            require(
                    helper,
                    events[0] == HEALS * (WARMUP_ROUNDS + LOAD_ROUNDS),
                    "events " + events[0]);
            System.out.println(
                    "ERIS-LOAD heal 1000 calls: no plugin "
                            + none[0] / 1000
                            + " us, "
                            + none[1]
                            + " B/call; empty listener "
                            + listened[0] / 1000
                            + " us, "
                            + listened[1]
                            + " B/call");
            require(helper, listened[0] - none[0] <= 1_000_000, "more than 1 ms for 1000 heals");
            require(helper, listened[1] - none[1] <= 400, "more than 400 B per heal");
        } finally {
            pigs.forEach(Pig::discard);
        }
        helper.succeed();
    }
}
