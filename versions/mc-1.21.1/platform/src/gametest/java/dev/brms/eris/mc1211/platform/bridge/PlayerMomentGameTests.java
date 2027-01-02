// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.BedFail;
import dev.brms.eris.bridge.ConnectionClosed;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerHooks;
import dev.brms.eris.bridge.SpawnPointSet;
import dev.brms.eris.bridge.Spectate;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ConfigTestConnections;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PlayerMomentMixinSupport;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.TestModBeds;
import io.netty.channel.embedded.EmbeddedChannel;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.CanContinueSleepingEvent;
import net.neoforged.neoforge.event.entity.player.PlayerSetSpawnEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * ADR-071 track B5: the player state hooks. A test subscribes, acts and closes in one tick, so no
 * other test meets its handler.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings({"try", "removal"}) // held subscriptions; the only way to a player in the level
public final class PlayerMomentGameTests {

    private static final String BATCH = "eris_moments";

    private static final BlockPos AT = new BlockPos(2, 2, 2);

    private PlayerMomentGameTests() {}

    private static PlayerHooks hooks(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge.hooks();
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static <T> void equal(GameTestHelper helper, T actual, T expected, String what) {
        require(helper, expected.equals(actual), what + ": " + actual + " instead of " + expected);
    }

    private static ServerPlayer player(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        BlockPos at = helper.absolutePos(AT);
        player.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        return player;
    }

    private static void leave(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    private static Field field(Class<?> owner, String name) {
        try {
            Field field = owner.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static <T> void set(Object target, Field field, T value) {
        try {
            field.set(target, value);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void thePlayerStateMixinsAreAppliedAndOffWithoutListeners(GameTestHelper helper) {
        for (String mixin :
                List.of(
                        "PlayerSpawnPointMixin",
                        "RespawnAnchorSpawnCauseMixin",
                        "SetSpawnCommandCauseMixin",
                        "PlayerListRespawnPointMixin",
                        "PlayerAttackAskMixin",
                        "BedFailMixin",
                        "DeepSleepMixin",
                        "SpectateMixin",
                        "ConnectionClosedMixin",
                        "LoginProfileAccess",
                        "RecipeDiscoverMixin")) {
            require(helper, MixinAudit.isApplied(mixin), mixin + " was not applied");
        }
        PlayerHooks hooks = hooks(helper);
        require(helper, PlayerMomentMixinSupport.handler() == null, "on without a listener");
        try (Subscription s = hooks.deepSleep().subscribe(e -> {})) {
            require(helper, PlayerMomentMixinSupport.handler() != null, "off with a listener");
        }
        require(helper, PlayerMomentMixinSupport.handler() == null, "left on after close");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRespawnPointIsAskedRefusedAndEdited(GameTestHelper helper) {
        PlayerHooks hooks = hooks(helper);
        ServerPlayer player = player(helper);
        try {
            BlockPos first = helper.absolutePos(new BlockPos(1, 2, 1));
            BlockPos second = helper.absolutePos(new BlockPos(3, 2, 3));
            String overworld = Level.OVERWORLD.location().toString();
            List<String> seen = new ArrayList<>();
            try (Subscription s =
                    hooks.spawnPoint()
                            .subscribe(e -> {
                                seen.add(e.cause() + " " + e.notifyPlayer() + " " + e.forced());
                                e.location(
                                        Optional.of(
                                                new LocationRecord(
                                                        overworld,
                                                        second.getX(),
                                                        second.getY(),
                                                        second.getZ(),
                                                        90,
                                                        0)));
                                e.forced(true);
                            })) {
                player.setRespawnPosition(Level.OVERWORLD, first, 0, false, true);
            }
            equal(helper, seen, List.of("UNKNOWN true false"), "asked");
            equal(helper, player.getRespawnPosition(), second, "edited position");
            equal(helper, player.getRespawnAngle(), 90f, "edited angle");
            equal(helper, player.isRespawnForced(), true, "edited force");

            try (Subscription s = hooks.spawnPoint().subscribe(e -> e.cancelled(true))) {
                player.setRespawnPosition(Level.OVERWORLD, first, 0, false, true);
                player.setRespawnPosition(Level.OVERWORLD, null, 0, false, false);
            }
            equal(helper, player.getRespawnPosition(), second, "refused change");

            try (Subscription s = hooks.spawnPoint().subscribe(e -> e.location(Optional.empty()))) {
                player.setRespawnPosition(Level.OVERWORLD, first, 0, false, false);
            }
            require(helper, player.getRespawnPosition() == null, "a removed location is set");

            // A mod's refusal of NeoForge's event: the plugin is not asked.
            AtomicInteger asked = new AtomicInteger();
            Consumer<PlayerSetSpawnEvent> mod =
                    e -> {
                        if (e.getEntity() == player) {
                            e.setCanceled(true);
                        }
                    };
            NeoForge.EVENT_BUS.addListener(PlayerSetSpawnEvent.class, mod);
            try (Subscription s = hooks.spawnPoint().subscribe(e -> asked.incrementAndGet())) {
                player.setRespawnPosition(Level.OVERWORLD, first, 0, false, false);
            } finally {
                NeoForge.EVENT_BUS.unregister(mod);
            }
            equal(helper, asked.get(), 0, "asked after a mod's refusal");
            require(helper, player.getRespawnPosition() == null, "a mod's refusal was ignored");
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void eachChangeOfARespawnPointCarriesItsCause(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        PlayerHooks hooks = hooks(helper);
        ServerPlayer player = player(helper);
        BlockPos head = bed(helper, Blocks.RED_BED);
        try {
            List<SpawnPointSet.Cause> seen = new ArrayList<>();
            try (Subscription s = hooks.spawnPoint().subscribe(e -> seen.add(e.cause()))) {
                player.startSleepInBed(head);
                if (player.isSleeping()) {
                    player.stopSleeping();
                }
                helper.getLevel()
                        .getServer()
                        .getCommands()
                        .performPrefixedCommand(
                                player.createCommandSourceStack()
                                        .withPermission(4)
                                        .withSuppressedOutput(),
                                "spawnpoint");
                bridge.wrap(player)
                        .setRespawnPoint(
                                new LocationRecord(
                                        Level.OVERWORLD.location().toString(), 1, 70, 1, 0, 0),
                                false);
                // The copy a respawn makes is not a change.
                ServerPlayer other = player(helper);
                try {
                    other.copyRespawnPosition(player);
                } finally {
                    leave(helper, other);
                }
            }
            equal(
                    helper,
                    seen,
                    List.of(
                            SpawnPointSet.Cause.BED,
                            SpawnPointSet.Cause.COMMAND,
                            SpawnPointSet.Cause.PLUGIN),
                    "causes");
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRespawnWithoutItsBedAsksAboutLosingThePoint(GameTestHelper helper) {
        PlayerHooks hooks = hooks(helper);
        var list = helper.getLevel().getServer().getPlayerList();
        ServerPlayer player = player(helper);
        BlockPos gone = helper.absolutePos(new BlockPos(1, 2, 1));
        player.setRespawnPosition(Level.OVERWORLD, gone, 0, false, false);
        List<String> seen = new ArrayList<>();
        try (Subscription s =
                hooks.spawnPoint()
                        .subscribe(e -> {
                            seen.add(e.cause() + " " + e.location().isPresent());
                            e.cancelled(true);
                        })) {
            player = list.respawn(player, false, Entity.RemovalReason.KILLED);
            equal(helper, player.getRespawnPosition(), gone, "a refused loss");
        }
        try (Subscription s = hooks.spawnPoint().subscribe(e -> seen.add(e.cause().name()))) {
            player = list.respawn(player, false, Entity.RemovalReason.KILLED);
        } finally {
            leave(helper, player);
        }
        require(helper, player.getRespawnPosition() == null, "the point survived");
        equal(helper, seen, List.of("PLAYER_RESPAWN false", "PLAYER_RESPAWN"), "asked");
        helper.succeed();
    }

    /** The handler sees the player of before the respawn: what it does there must carry over. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aLostPointHandlerKeepsWhatItChangesOnThePlayer(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        PlayerHooks hooks = hooks(helper);
        var server = helper.getLevel().getServer();
        var keep = server.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY);
        boolean before = keep.get();
        BlockPos gone = helper.absolutePos(new BlockPos(1, 2, 1));
        try {
            for (boolean end : new boolean[] {true, false}) {
                // The End's return carries everything by itself; a death only with the rule.
                keep.set(!end, server);
                ServerPlayer player = player(helper);
                player.setRespawnPosition(Level.OVERWORLD, gone, 0, false, false);
                player.getInventory().setItem(5, new ItemStack(Items.DIRT, 10));
                if (!end) {
                    player.setHealth(0);
                }
                ServerPlayer old = player;
                try (Subscription s =
                        hooks.spawnPoint()
                                .subscribe(e -> {
                                    e.player()
                                            .inventory()
                                            .set(
                                                    3,
                                                    bridge.itemCodec()
                                                            .snapshot(
                                                                    new ItemStack(
                                                                            Items.DIAMOND, 7)));
                                    e.player()
                                            .inventory()
                                            .set(5, bridge.itemCodec().snapshot(ItemStack.EMPTY));
                                    old.giveExperienceLevels(5);
                                })) {
                    player =
                            server.getPlayerList()
                                    .respawn(
                                            player,
                                            end,
                                            end
                                                    ? Entity.RemovalReason.CHANGED_DIMENSION
                                                    : Entity.RemovalReason.KILLED);
                }
                player.connection.player = player;
                String mode = end ? "end" : "keepInventory";
                equal(helper, player.getInventory().countItem(Items.DIAMOND), 7, mode + " given");
                equal(helper, player.getInventory().countItem(Items.DIRT), 0, mode + " taken");
                equal(helper, player.experienceLevel, 5, mode + " levels");
                require(helper, player.getRespawnPosition() == null, mode + " kept the point");
                leave(helper, player);
            }
        } finally {
            keep.set(before, server);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aHandlerThatKicksAtTheReleaseOfABowKeepsTheArrows(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BOW));
        player.getInventory().setItem(9, new ItemStack(Items.ARROW, 4));
        kickAtRelease(
                helper,
                player,
                Items.ARROW,
                net.minecraft.world.entity.projectile.Arrow.class,
                4);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aHandlerThatKicksAtTheReleaseOfATridentLeavesOne(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.TRIDENT));
        kickAtRelease(
                helper,
                player,
                Items.TRIDENT,
                net.minecraft.world.entity.projectile.ThrownTrident.class,
                1);
    }

    /**
     * The removal comes after the release (ADR-009 amendment I): once it happened, the saved player
     * and the world together hold what there was.
     */
    private static void kickAtRelease(
            GameTestHelper helper,
            ServerPlayer player,
            net.minecraft.world.item.Item item,
            Class<? extends net.minecraft.world.entity.projectile.Projectile> projectile,
            int total) {
        PlayerHooks hooks = hooks(helper);
        player.startUsingItem(InteractionHand.MAIN_HAND);
        // Long enough for a shot, without ticking.
        set(player, field(LivingEntity.class, "useItemRemaining"), 72000 - 40);
        var near = player.getBoundingBox().inflate(4);
        var before = helper.getLevel().getEntitiesOfClass(projectile, near);
        try (Subscription s = hooks.stopUsing().subscribe(e -> e.player().kick("bye"))) {
            player.releaseUsingItem();
        }
        var made = helper.getLevel().getEntitiesOfClass(projectile, near);
        made.removeAll(before);
        made.forEach(net.minecraft.world.entity.Entity::discard);
        int flying = made.size();
        helper.runAfterDelay(
                10,
                () -> {
                    var players = helper.getLevel().getServer().getPlayerList();
                    require(helper, players.getPlayer(player.getUUID()) == null, "still listed");
                    var data = players.load(player).orElseThrow();
                    String id =
                            net.minecraft.core.registries.BuiltInRegistries.ITEM
                                    .getKey(item)
                                    .toString();
                    int saved = 0;
                    for (var tag :
                            data.getList("Inventory", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
                        var stack = (net.minecraft.nbt.CompoundTag) tag;
                        if (stack.getString("id").equals(id)) {
                            saved += stack.getInt("count");
                        }
                    }
                    equal(helper, saved + flying, total, "saved " + saved + " and in the world");
                    helper.succeed();
                });
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aHandlerThatKillsAtTheReleaseOfATridentLeavesOne(GameTestHelper helper) {
        PlayerHooks hooks = hooks(helper);
        ServerPlayer player = player(helper);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.TRIDENT));
        player.startUsingItem(InteractionHand.MAIN_HAND);
        // Long enough for a throw, without ticking.
        set(player, field(LivingEntity.class, "useItemRemaining"), 72000 - 40);
        try (Subscription s = hooks.stopUsing().subscribe(e -> player.kill())) {
            player.releaseUsingItem();
        }
        var near = player.getBoundingBox().inflate(8);
        var dropped =
                helper.getLevel()
                        .getEntitiesOfClass(
                                ItemEntity.class, near, i -> i.getItem().is(Items.TRIDENT));
        var thrown =
                helper.getLevel()
                        .getEntitiesOfClass(
                                net.minecraft.world.entity.projectile.ThrownTrident.class, near);
        int held = player.getInventory().countItem(Items.TRIDENT);
        int total = held + dropped.size() + thrown.size();
        dropped.forEach(ItemEntity::discard);
        thrown.forEach(t -> t.discard());
        leave(helper, player);
        equal(helper, thrown.size(), 0, "tridents thrown by the dead player");
        equal(helper, total, 1, "tridents after the death");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anAttackInsideAnAttackKeepsBothCooldownQuestions(GameTestHelper helper) {
        PlayerHooks hooks = hooks(helper);
        ServerPlayer player = player(helper);
        Cow cow = helper.spawnWithNoFreeWill(EntityType.COW, AT.east());
        Cow other = helper.spawnWithNoFreeWill(EntityType.COW, AT.south());
        AtomicInteger asked = new AtomicInteger();
        Consumer<LivingIncomingDamageEvent> again =
                e -> {
                    if (e.getEntity() == cow) {
                        // Inside the outer hit: lands on one cow, then misses this one.
                        player.attack(other);
                        player.attack(other);
                    }
                };
        NeoForge.EVENT_BUS.addListener(LivingIncomingDamageEvent.class, again);
        try (Subscription s = hooks.attackCooldown().subscribe(e -> asked.incrementAndGet())) {
            player.attack(cow);
        } finally {
            NeoForge.EVENT_BUS.unregister(again);
            cow.discard();
            other.discard();
            leave(helper, player);
        }
        equal(helper, asked.get(), 2, "asked once per landed hit");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anAttackIsAskedAndARefusalDoesNothing(GameTestHelper helper) {
        PlayerHooks hooks = hooks(helper);
        ServerPlayer player = player(helper);
        Cow cow = helper.spawnWithNoFreeWill(EntityType.COW, AT.east());
        ItemEntity item = helper.spawnItem(Items.STICK, AT.getX(), AT.getY(), AT.getZ() + 1);
        try {
            float health = cow.getHealth();
            List<Boolean> seen = new ArrayList<>();
            try (Subscription s =
                    hooks.attack()
                            .subscribe(e -> {
                                seen.add(e.willAttack());
                                e.cancelled(true);
                            })) {
                player.attack(cow);
                player.attack(item);
            }
            equal(helper, seen, List.of(true, false), "asked");
            equal(helper, cow.getHealth(), health, "a refused attack hurt");

            AtomicInteger asked = new AtomicInteger();
            Consumer<AttackEntityEvent> mod =
                    e -> {
                        if (e.getEntity() == player) {
                            e.setCanceled(true);
                        }
                    };
            NeoForge.EVENT_BUS.addListener(AttackEntityEvent.class, mod);
            try (Subscription s = hooks.attack().subscribe(e -> asked.incrementAndGet())) {
                player.attack(cow);
            } finally {
                NeoForge.EVENT_BUS.unregister(mod);
            }
            equal(helper, asked.get(), 0, "asked about an attack a mod cancelled");
        } finally {
            cow.discard();
            item.discard();
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theCooldownResetMayBeRefusedForALandedHit(GameTestHelper helper) {
        PlayerHooks hooks = hooks(helper);
        ServerPlayer player = player(helper);
        Cow cow = helper.spawnWithNoFreeWill(EntityType.COW, AT.east());
        Field ticker = field(LivingEntity.class, "attackStrengthTicker");
        try {
            List<Float> strengths = new ArrayList<>();
            try (Subscription s =
                    hooks.attackCooldown()
                            .subscribe(e -> {
                                strengths.add(e.strength());
                                e.cancelled(true);
                            })) {
                set(player, ticker, 100);
                player.attack(cow);
                equal(helper, player.getAttackStrengthScale(0), 1f, "a refused reset");
                // A hit that does not land (the cow is still invulnerable) is not asked about.
                player.attack(cow);
            }
            equal(helper, strengths, List.of(1f), "asked");

            cow.invulnerableTime = 0;
            set(player, ticker, 100);
            player.attack(cow);
            equal(helper, player.getAttackStrengthScale(0), 0f, "reset without a listener");
        } finally {
            cow.discard();
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void stoppingToUseAnItemIsToldAlsoWhenAModRefusesIt(GameTestHelper helper) {
        PlayerHooks hooks = hooks(helper);
        ServerPlayer player = player(helper);
        try {
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.SHIELD));
            List<String> seen = new ArrayList<>();
            Consumer<LivingEntityUseItemEvent.Stop> mod =
                    e -> {
                        if (e.getEntity() == player) {
                            e.setCanceled(true);
                        }
                    };
            try (Subscription s = hooks.stopUsing().subscribe(e -> seen.add(e.item().typeKey()))) {
                player.startUsingItem(InteractionHand.MAIN_HAND);
                player.releaseUsingItem();
                NeoForge.EVENT_BUS.addListener(
                        EventPriority.NORMAL, false, LivingEntityUseItemEvent.Stop.class, mod);
                try {
                    player.startUsingItem(InteractionHand.MAIN_HAND);
                    player.releaseUsingItem();
                } finally {
                    NeoForge.EVENT_BUS.unregister(mod);
                }
            }
            equal(helper, seen, List.of("minecraft:shield", "minecraft:shield"), "told");
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aBedTooFarIsAskedVanillaOrModded(GameTestHelper helper) {
        PlayerHooks hooks = hooks(helper);
        ServerPlayer player = player(helper);
        try {
            for (Object block : new Object[] {Blocks.RED_BED, TestModBeds.COT}) {
                BlockPos head = bed(helper, (net.minecraft.world.level.block.Block) block);
                player.teleportTo(head.getX() + 20, head.getY(), head.getZ());
                List<String> seen = new ArrayList<>();
                try (Subscription s =
                        hooks.bedFail()
                                .subscribe(e -> {
                                    seen.add(e.reason() + " " + e.explode());
                                    e.cancelled(true);
                                })) {
                    use(helper.getLevel(), head, player);
                }
                equal(helper, seen, List.of("TOO_FAR_AWAY false"), "asked for " + block);
                require(
                        helper,
                        helper.getLevel().getBlockState(head).getBlock() == block,
                        "the bed is gone");

                // Turned into an explosion, which a mod then vetoes: the bed goes as the game
                // takes it before it explodes.
                AtomicInteger blasts = new AtomicInteger();
                Consumer<ExplosionEvent.Start> veto =
                        e -> {
                            if (e.getExplosion().center().distanceTo(head.getCenter()) < 1) {
                                blasts.incrementAndGet();
                                e.setCanceled(true);
                            }
                        };
                NeoForge.EVENT_BUS.addListener(ExplosionEvent.Start.class, veto);
                try (Subscription s = hooks.bedFail().subscribe(e -> e.explode(true))) {
                    use(helper.getLevel(), head, player);
                } finally {
                    NeoForge.EVENT_BUS.unregister(veto);
                }
                equal(helper, blasts.get(), 1, "explosions of " + block);
                require(
                        helper,
                        helper.getLevel().getBlockState(head).isAir()
                                && helper.getLevel().getBlockState(head.west()).isAir(),
                        "the exploded bed is still there");
            }
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aBedWhereBedsExplodeIsAskedFirst(GameTestHelper helper) {
        PlayerHooks hooks = hooks(helper);
        ServerLevel nether = helper.getLevel().getServer().getLevel(Level.NETHER);
        require(helper, nether != null, "no nether");
        BlockPos head = new BlockPos(8, 100, 8);
        nether.getChunk(head);
        BlockState bed =
                Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.EAST);
        nether.setBlock(head.west(), bed.setValue(BedBlock.PART, BedPart.FOOT), 2);
        nether.setBlock(head, bed.setValue(BedBlock.PART, BedPart.HEAD), 2);
        ServerPlayer player = player(helper);
        try {
            player.teleportTo(nether, head.getX(), head.getY(), head.getZ() + 1, 0, 0);
            List<String> seen = new ArrayList<>();
            List<Consumer<BedFail>> answers =
                    List.of(e -> e.cancelled(true), e -> e.explode(false));
            for (Consumer<BedFail> answer : answers) {
                try (Subscription s =
                        hooks.bedFail()
                                .subscribe(e -> {
                                    seen.add(e.reason() + " " + e.explode());
                                    answer.accept(e);
                                })) {
                    use(nether, head, player);
                }
                require(helper, nether.getBlockState(head).is(Blocks.RED_BED), "the bed is gone");
            }
            equal(
                    helper,
                    seen,
                    List.of("NOT_POSSIBLE_HERE true", "NOT_POSSIBLE_HERE true"),
                    "asked");
        } finally {
            nether.setBlock(head, Blocks.AIR.defaultBlockState(), 2);
            nether.setBlock(head.west(), Blocks.AIR.defaultBlockState(), 2);
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aDeepSleepIsAskedOnceAndMayBeRefused(GameTestHelper helper) {
        PlayerHooks hooks = hooks(helper);
        ServerPlayer player = player(helper);
        Field counter = field(Player.class, "sleepCounter");
        BlockPos head = bed(helper, Blocks.RED_BED);
        Consumer<CanContinueSleepingEvent> stayAsleep =
                e -> {
                    if (e.getEntity() == player) {
                        e.setContinueSleeping(true);
                    }
                };
        NeoForge.EVENT_BUS.addListener(CanContinueSleepingEvent.class, stayAsleep);
        try {
            player.startSleeping(head);
            AtomicInteger asked = new AtomicInteger();
            try (Subscription s = hooks.deepSleep().subscribe(e -> asked.incrementAndGet())) {
                set(player, counter, 98);
                for (int i = 0; i < 5; i++) {
                    player.doTick();
                }
                equal(helper, asked.get(), 1, "asked");
                require(helper, player.isSleepingLongEnough(), "an accepted sleeper counts");
            }
            try (Subscription s = hooks.deepSleep().subscribe(e -> e.cancelled(true))) {
                set(player, counter, 99);
                player.doTick();
                player.doTick();
            }
            require(helper, player.isSleeping(), "the refused sleeper woke");
            require(helper, !player.isSleepingLongEnough(), "a refused sleeper counts");
        } finally {
            NeoForge.EVENT_BUS.unregister(stayAsleep);
            player.stopSleeping();
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void spectatingIsAskedAndARefusalKeepsTheCamera(GameTestHelper helper) {
        PlayerHooks hooks = hooks(helper);
        ServerPlayer player = player(helper);
        player.setGameMode(GameType.SPECTATOR);
        Cow cow = helper.spawnWithNoFreeWill(EntityType.COW, AT.east());
        try {
            List<String> seen = new ArrayList<>();
            Consumer<Spectate> note =
                    e -> seen.add(e.previous().isPresent() + " " + e.next().isPresent());
            try (Subscription s =
                    hooks.spectate().subscribe(note.andThen(e -> e.cancelled(true))::accept)) {
                player.attack(cow);
            }
            equal(helper, player.getCamera(), (Entity) player, "camera of a refused start");
            try (Subscription s = hooks.spectate().subscribe(note::accept)) {
                player.setCamera(cow);
                player.setCamera(cow);
            }
            equal(helper, player.getCamera(), (Entity) cow, "camera");
            try (Subscription s =
                    hooks.spectate().subscribe(note.andThen(e -> e.cancelled(true))::accept)) {
                player.setCamera(null);
            }
            equal(helper, player.getCamera(), (Entity) cow, "camera of a refused stop");
            player.setCamera(null);
            equal(helper, player.getCamera(), (Entity) player, "camera without a listener");
            equal(helper, seen, List.of("false true", "false true", "true false"), "asked");
        } finally {
            cow.discard();
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aClosedConnectionIsToldOnceInEveryPhase(GameTestHelper helper) {
        PlayerHooks hooks = hooks(helper);
        ServerPlayer player = player(helper);
        List<ConnectionClosed> seen = new ArrayList<>();
        try (Subscription s = hooks.disconnected().subscribe(seen::add)) {
            player.connection.disconnect(Component.literal("bye"));
            equal(helper, seen.size(), 1, "told after a play disconnect");
            equal(helper, seen.get(0).uuid(), player.getUUID(), "who left");

            ConfigTestConnections.Embedded config = ConfigTestConnections.embedded(helper);
            set(config.connection(), field(Connection.class, "packetListener"), config.listener());
            config.channel().close();
            config.connection().handleDisconnection();
            equal(helper, seen.size(), 2, "told after a configuration disconnect");
            config.connection().handleDisconnection();
            equal(helper, seen.size(), 2, "told twice");

            // A login is told only once it knows who is logging in.
            closeLogin(helper, null);
            equal(helper, seen.size(), 2, "told about a login nobody authenticated");
            GameProfile profile = new GameProfile(UUID.randomUUID(), "eris-login");
            closeLogin(helper, profile);
            equal(helper, seen.size(), 3, "told after a login disconnect");
            equal(helper, seen.get(2).uuid(), profile.getId(), "who was logging in");
        }
        helper.succeed();
    }

    private static void closeLogin(GameTestHelper helper, GameProfile profile) {
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        var login =
                new ServerLoginPacketListenerImpl(helper.getLevel().getServer(), connection, false);
        set(login, field(ServerLoginPacketListenerImpl.class, "authenticatedProfile"), profile);
        set(connection, field(Connection.class, "packetListener"), login);
        channel.close();
        connection.handleDisconnection();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRespawnAnchorNamesItsCause(GameTestHelper helper) {
        PlayerHooks hooks = hooks(helper);
        ServerLevel nether = helper.getLevel().getServer().getLevel(Level.NETHER);
        require(helper, nether != null, "no nether");
        BlockPos at = new BlockPos(24, 100, 24);
        nether.getChunk(at);
        nether.setBlock(
                at,
                Blocks.RESPAWN_ANCHOR.defaultBlockState().setValue(RespawnAnchorBlock.CHARGE, 1),
                2);
        ServerPlayer player = player(helper);
        try {
            BlockPos before = helper.absolutePos(AT);
            player.setRespawnPosition(Level.OVERWORLD, before, 0, false, false);
            player.teleportTo(nether, at.getX(), at.getY() + 1, at.getZ() + 1, 0, 0);
            List<SpawnPointSet.Cause> seen = new ArrayList<>();
            try (Subscription s =
                    hooks.spawnPoint()
                            .subscribe(e -> {
                                seen.add(e.cause());
                                e.cancelled(true);
                            })) {
                use(nether, at, player);
            }
            equal(helper, seen, List.of(SpawnPointSet.Cause.RESPAWN_ANCHOR), "causes");
            equal(helper, player.getRespawnPosition(), before, "a refused anchor");
        } finally {
            nether.setBlock(at, Blocks.AIR.defaultBlockState(), 2);
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRecipeUnlockMayBeRefused(GameTestHelper helper) {
        PlayerHooks hooks = hooks(helper);
        ServerPlayer player = player(helper);
        var recipe =
                helper.getLevel()
                        .getRecipeManager()
                        .byKey(ResourceLocation.withDefaultNamespace("crafting_table"))
                        .orElseThrow();
        try {
            List<String> seen = new ArrayList<>();
            try (Subscription s =
                    hooks.recipeDiscover()
                            .subscribe(e -> {
                                seen.add(e.recipeKey());
                                e.cancelled(true);
                            })) {
                equal(helper, player.awardRecipes(List.of(recipe)), 0, "unlocked");
            }
            require(helper, !player.getRecipeBook().contains(recipe), "a refused recipe is known");
            try (Subscription s = hooks.recipeDiscover().subscribe(e -> seen.add(e.recipeKey()))) {
                equal(helper, player.awardRecipes(List.of(recipe)), 1, "unlocked");
                equal(helper, player.awardRecipes(List.of(recipe)), 0, "already known");
            }
            equal(
                    helper,
                    seen,
                    List.of("minecraft:crafting_table", "minecraft:crafting_table"),
                    "asked");
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    /** A bed of {@code block} facing east, whose head this returns. */
    private static BlockPos bed(
            GameTestHelper helper, net.minecraft.world.level.block.Block block) {
        BlockPos head = helper.absolutePos(new BlockPos(3, 2, 2));
        BlockState state = block.defaultBlockState().setValue(BedBlock.FACING, Direction.EAST);
        helper.getLevel().setBlock(head.west(), state.setValue(BedBlock.PART, BedPart.FOOT), 2);
        helper.getLevel().setBlock(head, state.setValue(BedBlock.PART, BedPart.HEAD), 2);
        return head;
    }

    private static void use(ServerLevel level, BlockPos head, ServerPlayer player) {
        level.getBlockState(head)
                .useWithoutItem(
                        level,
                        player,
                        new BlockHitResult(Vec3.atCenterOf(head), Direction.UP, head, false));
    }
}
