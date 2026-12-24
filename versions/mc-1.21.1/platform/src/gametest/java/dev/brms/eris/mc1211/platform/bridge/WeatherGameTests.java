// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.EntitySpawn;
import dev.brms.eris.bridge.LightningInfo;
import dev.brms.eris.bridge.LightningStrike;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.WeatherChange;
import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderSet;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.animal.horse.SkeletonHorse;
import net.minecraft.world.entity.animal.horse.SkeletonTrapGoal;
import net.minecraft.world.entity.monster.Skeleton;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantedItemInUse;
import net.minecraft.world.item.enchantment.effects.SummonEntityEffect;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * In-game tests of the weather and lightning hooks of ADR-050. Weather and hooks are global, so the
 * tests run in their own batch and put the weather and the game rules back.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class WeatherGameTests {

    private static final String BATCH = "eris_weather";
    // The tests that wait for ticks run alone: their subscriptions would see other tests' events.
    private static final String CYCLE_BATCH = "eris_weather_cycle";
    private static final String TRAP_BATCH = "eris_weather_trap";

    private WeatherGameTests() {}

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

    private static WorldBridge world(GameTestHelper helper) {
        return bridge(helper)
                .worlds()
                .byKey(helper.getLevel().dimension().location().toString())
                .orElseThrow();
    }

    private static String describe(WeatherChange change) {
        return change.kind() + " " + change.state() + " " + change.cause();
    }

    /** Clear weather, with timers long enough that the cycle does not flip it. */
    private static void calm(ServerLevel level) {
        level.setWeatherParameters(100_000, 0, false, false);
    }

    private static <T> T rule(
            ServerLevel level, GameRules.Key<GameRules.BooleanValue> key, boolean on, T result) {
        level.getGameRules().getRule(key).set(on, level.getServer());
        return result;
    }

    // --- weather ------------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void weatherReportsCommandSleepAndPluginChangesOnly(GameTestHelper helper) {
        ServerLevel level = overworld(helper);
        calm(level);
        WorldBridge world = bridge(helper).worlds().byKey("minecraft:overworld").orElseThrow();
        List<String> seen = new ArrayList<>();
        try (Subscription weather =
                bridge(helper)
                        .worldHooks()
                        .weather()
                        .subscribe((WeatherChange e) -> seen.add(describe(e)))) {
            level.setWeatherParameters(0, 6000, true, true);
            level.setWeatherParameters(0, 6000, true, true);
            require(
                    helper,
                    seen.equals(List.of("RAIN true COMMAND", "THUNDER true COMMAND")),
                    "command, once per change: " + seen);
            seen.clear();
            level.resetWeatherCycle();
            require(
                    helper,
                    seen.equals(List.of("RAIN false SLEEP", "THUNDER false SLEEP")),
                    "sleep: " + seen);
            seen.clear();
            world.setRaining(true);
            require(helper, seen.equals(List.of("RAIN true PLUGIN")), "setStorm: " + seen);
            require(helper, world.isRaining() && !world.isThundering(), "rain only");
            require(helper, world.rainTime() == 0, "the rain timer is zeroed");
            seen.clear();
            world.setThundering(true);
            require(helper, seen.equals(List.of("THUNDER true PLUGIN")), "thunder: " + seen);
            require(helper, world.isRaining() && world.isThundering(), "rain kept");
        } finally {
            calm(level);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void refusedWeatherKeepsTheOldValue(GameTestHelper helper) {
        ServerLevel level = overworld(helper);
        calm(level);
        WorldBridge world = bridge(helper).worlds().byKey("minecraft:overworld").orElseThrow();
        try (Subscription weather =
                bridge(helper)
                        .worldHooks()
                        .weather()
                        .subscribe((WeatherChange e) -> e.cancelled(true))) {
            level.setWeatherParameters(0, 6000, true, true);
            require(
                    helper,
                    !level.getLevelData().isRaining() && !level.getLevelData().isThundering(),
                    "command refused");
            world.setRainTime(500);
            world.setRaining(true);
            require(helper, !world.isRaining(), "setStorm refused");
            require(helper, world.rainTime() == 0, "the timer is zeroed anyway, as on Paper");
        } finally {
            calm(level);
        }
        helper.succeed();
    }

    /** The nether's level data is derived: its setters do nothing, so nothing may be reported. */
    @GameTest(template = "empty", batch = BATCH)
    public static void derivedLevelDataFiresNothing(GameTestHelper helper) {
        ServerLevel level = overworld(helper);
        ServerLevel nether = level.getServer().getLevel(Level.NETHER);
        calm(level);
        List<String> seen = new ArrayList<>();
        try (Subscription weather =
                bridge(helper)
                        .worldHooks()
                        .weather()
                        .subscribe((WeatherChange e) -> seen.add(describe(e)))) {
            nether.setWeatherParameters(0, 6000, true, true);
            nether.resetWeatherCycle();
            bridge(helper).worlds().byKey("minecraft:the_nether").orElseThrow().setRaining(true);
            require(helper, seen.isEmpty(), "events for a derived world: " + seen);
        } finally {
            calm(level);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = CYCLE_BATCH, timeoutTicks = 60)
    public static void weatherCycleIsNaturalAndCanBeRefused(GameTestHelper helper) {
        ServerLevel level = overworld(helper);
        boolean cycle = level.getGameRules().getBoolean(GameRules.RULE_WEATHER_CYCLE);
        calm(level);
        List<String> seen = new ArrayList<>();
        boolean[] refuse = {true};
        Subscription weather =
                bridge(helper)
                        .worldHooks()
                        .weather()
                        .subscribe((WeatherChange e) -> {
                            seen.add(describe(e));
                            e.cancelled(refuse[0]);
                        });
        rule(level, GameRules.RULE_WEATHER_CYCLE, true, null);
        // No clear time; rain and thunder flip at the next tick of the cycle.
        level.setWeatherParameters(0, 1, false, false);
        helper.runAfterDelay(
                3,
                () -> {
                    try {
                        require(
                                helper,
                                seen.contains("RAIN true NATURAL")
                                        && seen.contains("THUNDER true NATURAL"),
                                "the cycle: " + seen);
                        require(
                                helper,
                                !level.getLevelData().isRaining()
                                        && !level.getLevelData().isThundering(),
                                "refused cycle changed the weather");
                        helper.succeed();
                    } finally {
                        weather.close();
                        rule(level, GameRules.RULE_WEATHER_CYCLE, cycle, null);
                        calm(level);
                    }
                });
    }

    // --- lightning ----------------------------------------------------------------------------

    private static Vec3 spot(GameTestHelper helper) {
        return Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(2, 2, 2)));
    }

    private static LightningBolt bolt(GameTestHelper helper) {
        LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(helper.getLevel());
        bolt.moveTo(spot(helper));
        bolt.setVisualOnly(true);
        return bolt;
    }

    /** Records every strike and keeps it out of the world. */
    private static Consumer<LightningStrike> refusing(List<LightningStrike> seen) {
        return e -> {
            seen.add(e);
            e.cancelled(true);
        };
    }

    private static List<LightningStrike.Cause> causes(List<LightningStrike> seen) {
        return seen.stream().map(LightningStrike::cause).toList();
    }

    private static boolean isEffect(EntityBridge bolt) {
        return bolt.lightning().map(LightningInfo::effect).orElseThrow();
    }

    private static ServerPlayer player(GameTestHelper helper) {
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
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        return player;
    }

    private static void summonByEnchantment(
            GameTestHelper helper, EntityType<?> type, ItemStack item, ServerPlayer owner) {
        new SummonEntityEffect(
                        HolderSet.direct(
                                net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE
                                        .wrapAsHolder(type)),
                        false)
                .apply(
                        helper.getLevel(),
                        1,
                        new EnchantedItemInUse(item, null, owner, broken -> {}),
                        owner,
                        spot(helper));
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void lightningCausesOfModsPluginsAndCommands(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Vec3 at = spot(helper);
        WorldBridge world = world(helper);
        LocationRecord where = new LocationRecord(world.key(), at.x, at.y, at.z, 0, 0);
        List<LightningStrike> seen = new ArrayList<>();
        try (Subscription lightning =
                bridge(helper).worldHooks().lightning().subscribe(refusing(seen))) {
            LightningBolt modded = bolt(helper);
            require(helper, !level.addFreshEntity(modded), "a refused mod bolt was added");
            // Read at once: nothing holds a refused bolt.
            boolean realIsEffect = isEffect(world.strikeLightning(where, false).orElseThrow());
            boolean effectIsEffect = isEffect(world.strikeLightning(where, true).orElseThrow());
            world.spawnEntity(where, "minecraft:lightning_bolt");
            level.getServer()
                    .getCommands()
                    .performPrefixedCommand(
                            level.getServer().createCommandSourceStack().withLevel(level),
                            String.format(
                                    Locale.ROOT,
                                    "summon minecraft:lightning_bolt %.1f %.1f %.1f",
                                    at.x,
                                    at.y,
                                    at.z));
            require(
                    helper,
                    causes(seen)
                            .equals(
                                    List.of(
                                            LightningStrike.Cause.UNKNOWN,
                                            LightningStrike.Cause.CUSTOM,
                                            LightningStrike.Cause.CUSTOM,
                                            LightningStrike.Cause.CUSTOM,
                                            LightningStrike.Cause.COMMAND)),
                    "causes: " + causes(seen));
            require(helper, !realIsEffect, "a real strike is no effect");
            require(helper, effectIsEffect, "an effect strike");
            require(
                    helper,
                    level.getEntities(EntityType.LIGHTNING_BOLT, bolt -> true).isEmpty(),
                    "a refused bolt is in the world");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void lightningOfEnchantmentsNamesThePlayer(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        List<LightningStrike> seen = new ArrayList<>();
        List<String> causing = new ArrayList<>();
        try (Subscription lightning =
                bridge(helper)
                        .worldHooks()
                        .lightning()
                        .subscribe((LightningStrike e) -> {
                            seen.add(e);
                            LightningInfo info = e.bolt().lightning().orElseThrow();
                            causing.add(
                                    info.causingPlayer()
                                            .map(p -> p.uuid().toString())
                                            .orElse("none"));
                            e.cancelled(true);
                        })) {
            summonByEnchantment(
                    helper, EntityType.LIGHTNING_BOLT, new ItemStack(Items.TRIDENT), player);
            summonByEnchantment(
                    helper, EntityType.LIGHTNING_BOLT, new ItemStack(Items.STICK), player);
            require(
                    helper,
                    causes(seen)
                            .equals(
                                    List.of(
                                            LightningStrike.Cause.TRIDENT,
                                            LightningStrike.Cause.ENCHANTMENT)),
                    "causes: " + causes(seen));
            String id = player.getUUID().toString();
            require(helper, causing.equals(List.of(id, id)), "causing player: " + causing);
            seen.clear();
            ServerPlayer fake = FakePlayerFactory.getMinecraft(helper.getLevel());
            summonByEnchantment(
                    helper, EntityType.LIGHTNING_BOLT, new ItemStack(Items.TRIDENT), fake);
            require(helper, seen.isEmpty(), "a fake player fired");
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
            helper.getLevel()
                    .getEntities(EntityType.LIGHTNING_BOLT, bolt -> true)
                    .forEach(Entity::discard);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void lightningNotesDoNotLeak(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = player(helper);
        List<LightningStrike> seen = new ArrayList<>();
        try (Subscription lightning =
                bridge(helper).worldHooks().lightning().subscribe(refusing(seen))) {
            // The game call returns no entity: the scope must close with it.
            summonByEnchantment(helper, EntityType.PLAYER, new ItemStack(Items.TRIDENT), player);
            level.addFreshEntity(bolt(helper));
            // A note for one bolt is not used for another, and the next decision clears it.
            LightningBolt noted = bolt(helper);
            dev.brms.eris.mc1211.platform.LightningMixinSupport.note(
                    noted, LightningStrike.Cause.WEATHER);
            level.addFreshEntity(bolt(helper));
            level.addFreshEntity(noted);
            require(
                    helper,
                    seen.size() == 3
                            && seen.stream()
                                    .allMatch(e -> e.cause() == LightningStrike.Cause.UNKNOWN),
                    "leaked: " + causes(seen));
        } finally {
            level.getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void lightningVetoesAreFinalAndBoltsNeverSpawn(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<EntitySpawn> spawned = new ArrayList<>();
        List<LightningStrike> seen = new ArrayList<>();
        Consumer<EntityJoinLevelEvent> cancelling =
                event -> {
                    if (event.getEntity() instanceof LightningBolt) {
                        event.setCanceled(true);
                    }
                };
        Consumer<EntityJoinLevelEvent> allowing =
                event -> {
                    if (event.getEntity() instanceof LightningBolt) {
                        event.setCanceled(false);
                    }
                };
        try (Subscription spawn =
                bridge(helper)
                        .entityHooks()
                        .spawn()
                        .subscribe((EntitySpawn e) -> {
                            if (e.entity().typeKey().equals("minecraft:lightning_bolt")) {
                                spawned.add(e);
                            }
                        })) {
            try (Subscription lightning =
                    bridge(helper)
                            .worldHooks()
                            .lightning()
                            .subscribe(
                                    (LightningStrike e) -> {
                                        seen.add(e);
                                        e.cancelled(!e.vetoed());
                                    },
                                    () -> true)) {
                NeoForge.EVENT_BUS.addListener(
                        EventPriority.HIGHEST, false, EntityJoinLevelEvent.class, cancelling);
                try {
                    require(helper, !level.addFreshEntity(bolt(helper)), "a mod veto was undone");
                } finally {
                    NeoForge.EVENT_BUS.unregister(cancelling);
                }
                require(helper, seen.size() == 1 && seen.get(0).vetoed(), "vetoed payload");
                NeoForge.EVENT_BUS.addListener(
                        EventPriority.LOWEST, true, EntityJoinLevelEvent.class, allowing);
                try {
                    require(helper, !level.addFreshEntity(bolt(helper)), "a mod undid a cancel");
                } finally {
                    NeoForge.EVENT_BUS.unregister(allowing);
                }
                require(helper, seen.size() == 2 && !seen.get(1).vetoed(), "plugin cancel");
            }
            require(helper, level.addFreshEntity(bolt(helper)), "control: an allowed bolt");
            require(helper, spawned.isEmpty(), "a bolt fired a spawn");
        } finally {
            level.getEntities(EntityType.LIGHTNING_BOLT, bolt -> true).forEach(Entity::discard);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = TRAP_BATCH, timeoutTicks = 60)
    public static void skeletonTrapLightningIsTrap(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<LightningStrike> seen = new ArrayList<>();
        List<Boolean> effects = new ArrayList<>();
        SkeletonHorse horse = helper.spawn(EntityType.SKELETON_HORSE, 2, 2, 2);
        Subscription lightning =
                bridge(helper)
                        .worldHooks()
                        .lightning()
                        .subscribe((LightningStrike e) -> {
                            seen.add(e);
                            effects.add(e.bolt().lightning().orElseThrow().effect());
                            e.cancelled(true);
                        });
        new SkeletonTrapGoal(horse).tick();
        helper.runAfterDelay(
                3,
                () -> {
                    try {
                        require(
                                helper,
                                causes(seen).equals(List.of(LightningStrike.Cause.TRAP)),
                                "trap: " + causes(seen));
                        require(helper, effects.equals(List.of(false)), "a trap is no effect");
                        helper.succeed();
                    } finally {
                        lightning.close();
                        AABB around = horse.getBoundingBox().inflate(6);
                        level.getEntitiesOfClass(Skeleton.class, around).forEach(Entity::discard);
                        level.getEntitiesOfClass(AbstractHorse.class, around)
                                .forEach(Entity::discard);
                    }
                });
    }

    /** The strike of a thunderstorm, through the game's own chunk tick and its real odds. */
    @GameTest(template = "empty", batch = BATCH)
    public static void thunderstormLightningIsWeather(GameTestHelper helper) {
        ServerLevel level = overworld(helper);
        BlockPos pos = helper.absolutePos(new BlockPos(2, 2, 2));
        var chunk = level.getChunkAt(pos);
        boolean mobs = level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING);
        rule(level, GameRules.RULE_DOMOBSPAWNING, false, null);
        level.setWeatherParameters(0, 100_000, true, true);
        level.setRainLevel(1);
        level.setThunderLevel(1);
        List<LightningStrike> seen = new ArrayList<>();
        try (Subscription lightning =
                bridge(helper).worldHooks().lightning().subscribe(refusing(seen))) {
            for (int i = 0; i < 3_000_000 && seen.isEmpty(); i++) {
                level.tickChunk(chunk, 0);
            }
            require(helper, !seen.isEmpty(), "no thunderstorm strike");
            require(
                    helper,
                    seen.get(0).cause() == LightningStrike.Cause.WEATHER,
                    "cause: " + causes(seen));
        } finally {
            rule(level, GameRules.RULE_DOMOBSPAWNING, mobs, null);
            calm(level);
            level.setRainLevel(0);
            level.setThunderLevel(0);
        }
        helper.succeed();
    }

    // --- the Mixins were applied --------------------------------------------------------------

    private static void applied(GameTestHelper helper, String mixin) {
        require(helper, MixinAudit.isApplied(mixin), mixin + " was not applied");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void serverLevelWeatherMixinApplied(GameTestHelper helper) {
        applied(helper, "ServerLevelWeatherMixin");
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void serverLevelLightningMixinApplied(GameTestHelper helper) {
        applied(helper, "ServerLevelLightningMixin");
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void skeletonTrapGoalLightningMixinApplied(GameTestHelper helper) {
        applied(helper, "SkeletonTrapGoalLightningMixin");
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void summonCommandLightningMixinApplied(GameTestHelper helper) {
        applied(helper, "SummonCommandLightningMixin");
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void summonEntityEffectLightningMixinApplied(GameTestHelper helper) {
        applied(helper, "SummonEntityEffectLightningMixin");
    }
}
