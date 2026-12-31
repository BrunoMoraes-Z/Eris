// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.CreeperPower;
import dev.brms.eris.bridge.EntityCombust;
import dev.brms.eris.bridge.EntityConversion;
import dev.brms.eris.bridge.EntityStateHooks;
import dev.brms.eris.bridge.EntityTame;
import dev.brms.eris.bridge.EntityTarget;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.EntityStateMixinSupport;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.TargetMixinSupport;
import io.netty.channel.embedded.EmbeddedChannel;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.behavior.StartAttacking;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.entity.ai.goal.TemptGoal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.ai.goal.target.DefendVillageTargetGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.goal.target.OwnerHurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.OwnerHurtTargetGoal;
import net.minecraft.world.entity.ai.gossip.GossipType;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.sensing.TemptingSensor;
import net.minecraft.world.entity.animal.Bee;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.animal.Panda;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.entity.animal.goat.Goat;
import net.minecraft.world.entity.animal.horse.TraderLlama;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Drowned;
import net.minecraft.world.entity.monster.Phantom;
import net.minecraft.world.entity.monster.Pillager;
import net.minecraft.world.entity.monster.Vex;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.monster.ZombieVillager;
import net.minecraft.world.entity.monster.ZombifiedPiglin;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.WanderingTrader;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantedItemInUse;
import net.minecraft.world.item.enchantment.LevelBasedValue;
import net.minecraft.world.item.enchantment.effects.Ignite;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BeehiveBlockEntity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.entity.living.AnimalTameEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingConversionEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * In-game tests of the entity state hooks of ADR-050 and the mob target hook of ADR-052. Hooks and
 * difficulty are global, so the tests run in their own batches, look only at their own entities and
 * put the difficulty back.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class EntityStateGameTests {

    private static final String BATCH = "eris_entity_state";
    private static final String TIMER_BATCH = "eris_entity_state_timer";
    private static final String TARGET_BATCH = "eris_mob_target";

    private EntityStateGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static EntityStateHooks hooks(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge.entityHooks().entityState();
    }

    /** A mob that is in no world yet, unless the test adds it: nothing else touches it. */
    private static <T extends Entity> T make(GameTestHelper helper, EntityType<T> type) {
        T entity = type.create(helper.getLevel());
        BlockPos at = helper.absolutePos(new BlockPos(2, 2, 2));
        entity.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        return entity;
    }

    private static <T extends Entity> T add(GameTestHelper helper, EntityType<T> type) {
        T entity = make(helper, type);
        helper.getLevel().addFreshEntity(entity);
        return entity;
    }

    private static void clean(GameTestHelper helper) {
        BlockPos at = helper.absolutePos(new BlockPos(2, 2, 2));
        helper.getLevel()
                .getEntitiesOfClass(
                        Entity.class,
                        new net.minecraft.world.phys.AABB(at).inflate(4),
                        e -> !(e instanceof ServerPlayer))
                .forEach(Entity::discard);
    }

    private static void difficulty(GameTestHelper helper, Difficulty difficulty) {
        MinecraftServer server = helper.getLevel().getServer();
        server.setDifficulty(difficulty, true);
    }

    private static Difficulty difficulty(GameTestHelper helper) {
        return helper.getLevel().getServer().getWorldData().getDifficulty();
    }

    private static LightningBolt bolt(GameTestHelper helper) {
        return make(helper, EntityType.LIGHTNING_BOLT);
    }

    private static ServerPlayer player(GameTestHelper helper) {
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
        new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        return player;
    }

    private static Consumer<EntityCombust> record(List<EntityCombust> seen, boolean refuse) {
        return e -> {
            seen.add(e);
            e.cancelled(refuse);
        };
    }

    private static boolean one(List<EntityCombust> seen, EntityCombust.Source source) {
        return seen.size() == 1 && seen.get(0).source() == source;
    }

    // --- combust ------------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void combustIsPlainAndItsDurationCanChange(GameTestHelper helper) {
        Cow cow = make(helper, EntityType.COW);
        List<EntityCombust> seen = new ArrayList<>();
        try (Subscription s = hooks(helper).combust().subscribe(record(seen, true))) {
            cow.igniteForSeconds(8);
            require(helper, one(seen, EntityCombust.Source.PLAIN), "plain: " + seen.size());
            require(helper, seen.get(0).seconds() == 8, "seconds");
            require(helper, cow.getRemainingFireTicks() <= 0, "a refused cow burns");
        }
        try (Subscription s =
                hooks(helper).combust().subscribe((EntityCombust e) -> e.seconds(2))) {
            cow.igniteForSeconds(8);
            require(helper, cow.getRemainingFireTicks() == 40, "" + cow.getRemainingFireTicks());
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void refusedFireBlockAndLightningNeverBurn(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(2, 2, 2));
        var fire = Blocks.FIRE.defaultBlockState();
        Cow cow = make(helper, EntityType.COW);
        Cow struck = make(helper, EntityType.COW);
        LightningBolt bolt = bolt(helper);
        List<EntityCombust> seen = new ArrayList<>();
        try (Subscription s = hooks(helper).combust().subscribe(record(seen, true))) {
            for (int i = 0; i < 5; i++) {
                fire.entityInside(level, pos, cow);
                require(helper, cow.getRemainingFireTicks() <= 0, "fire block, contact " + i);
            }
            require(
                    helper,
                    seen.size() == 5
                            && seen.get(4).source() == EntityCombust.Source.BLOCK
                            && seen.get(4).block().orElseThrow().pos().x() == pos.getX(),
                    "block events: " + seen.size());
            seen.clear();
            for (int i = 0; i < 2; i++) {
                struck.thunderHit(level, bolt);
                require(helper, struck.getRemainingFireTicks() <= 0, "lightning, strike " + i);
            }
            require(
                    helper,
                    seen.size() == 2
                            && seen.get(0).combuster().orElseThrow().uuid().equals(bolt.getUUID()),
                    "lightning events: " + seen.size());
        }
        Cow control = make(helper, EntityType.COW);
        try (Subscription s = hooks(helper).combust().subscribe(record(seen, false))) {
            fire.entityInside(level, pos, control);
            require(helper, control.getRemainingFireTicks() == 160, "control burns");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void lavaFiresForALivingEntityNotBurning(GameTestHelper helper) {
        Cow cow = make(helper, EntityType.COW);
        List<EntityCombust> seen = new ArrayList<>();
        try (Subscription s = hooks(helper).combust().subscribe(record(seen, true))) {
            cow.lavaHurt();
            require(helper, one(seen, EntityCombust.Source.BLOCK), "lava: " + seen.size());
            require(helper, seen.get(0).block().isEmpty(), "no lava at the feet");
            require(helper, cow.getRemainingFireTicks() <= 0, "refused lava burns");
            seen.clear();
            cow.setRemainingFireTicks(10);
            cow.lavaHurt();
            require(helper, seen.isEmpty(), "a burning entity fired");
            require(helper, cow.getRemainingFireTicks() == 300, "it ignites without an event");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void combustNamesTheOwnerAndSkipsFakePlayers(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer owner = player(helper);
        ServerPlayer fake = FakePlayerFactory.getMinecraft(level);
        Cow cow = make(helper, EntityType.COW);
        Ignite ignite = new Ignite(LevelBasedValue.constant(5));
        List<EntityCombust> seen = new ArrayList<>();
        try (Subscription s = hooks(helper).combust().subscribe(record(seen, true))) {
            ItemStack stick = new ItemStack(Items.STICK);
            ignite.apply(
                    level,
                    1,
                    new EnchantedItemInUse(stick, null, owner, broken -> {}),
                    cow,
                    cow.position());
            require(helper, one(seen, EntityCombust.Source.ENTITY), "enchantment: " + seen.size());
            require(
                    helper,
                    seen.get(0).combuster().orElseThrow().uuid().equals(owner.getUUID()),
                    "the owner");
            seen.clear();
            ignite.apply(
                    level,
                    1,
                    new EnchantedItemInUse(stick, null, fake, broken -> {}),
                    cow,
                    cow.position());
            require(helper, seen.isEmpty(), "a fake actor fired");
            require(helper, cow.getRemainingFireTicks() == 100, "the fake actor's fire applies");
            fake.clearFire();
            fake.igniteForSeconds(5);
            require(helper, seen.isEmpty(), "a fake victim fired");
            fake.clearFire();
        } finally {
            level.getServer().getPlayerList().remove(owner);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void combustNotesDoNotLeak(GameTestHelper helper) {
        Cow noted = make(helper, EntityType.COW);
        Cow other = make(helper, EntityType.COW);
        List<EntityCombust> seen = new ArrayList<>();
        try (Subscription s = hooks(helper).combust().subscribe(record(seen, true))) {
            EntityStateMixinSupport.note(
                    noted, EntityStateMixinSupport.Fire.FIRE_BLOCK, null, null);
            other.igniteForSeconds(1);
            noted.igniteForSeconds(1);
            require(
                    helper,
                    seen.size() == 2
                            && seen.stream()
                                    .allMatch(e -> e.source() == EntityCombust.Source.PLAIN),
                    "a note leaked: " + seen.stream().map(EntityCombust::source).toList());
        }
        helper.succeed();
    }

    // --- tame ---------------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void tamingCanBeRefusedUnlessAModAlreadyDid(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        Wolf wolf = make(helper, EntityType.WOLF);
        List<EntityTame> seen = new ArrayList<>();
        Consumer<AnimalTameEvent> mod =
                event -> {
                    if (event.getAnimal() == wolf) {
                        event.setCanceled(true);
                    }
                };
        try (Subscription s =
                hooks(helper)
                        .tame()
                        .subscribe((EntityTame e) -> {
                            if (e.animal().uuid().equals(wolf.getUUID())) {
                                seen.add(e);
                                e.cancelled(true);
                            }
                        })) {
            require(helper, EventHooks.onAnimalTame(wolf, player), "refusal");
            require(
                    helper,
                    seen.size() == 1 && seen.get(0).player().uuid().equals(player.getUUID()),
                    "payload");
            seen.clear();
            require(
                    helper,
                    !EventHooks.onAnimalTame(
                            wolf, FakePlayerFactory.getMinecraft(helper.getLevel())),
                    "a fake tamer was refused");
            NeoForge.EVENT_BUS.addListener(mod);
            try {
                require(helper, EventHooks.onAnimalTame(wolf, player), "the mod's refusal");
            } finally {
                NeoForge.EVENT_BUS.unregister(mod);
            }
            require(helper, seen.isEmpty(), "fired for a fake or a mod refusal");
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        require(helper, !EventHooks.onAnimalTame(wolf, player), "no plugin, no refusal");
        helper.succeed();
    }

    // --- conversions --------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void refusedConversionKeepsTheEquipment(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Zombie zombie = add(helper, EntityType.ZOMBIE);
        zombie.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
        zombie.setCanPickUpLoot(true);
        List<EntityConversion> seen = new ArrayList<>();
        int[] timer = {-1};
        boolean[] refuse = {true};
        try (Subscription s =
                hooks(helper)
                        .convert()
                        .subscribe((EntityConversion e) -> {
                            if (e.original().uuid().equals(zombie.getUUID())) {
                                seen.add(e);
                                e.cancelled(refuse[0]);
                            }
                        })) {
            EventHooks.canLivingConvert(zombie, EntityType.DROWNED, t -> timer[0] = t);
            require(helper, zombie.convertTo(EntityType.DROWNED, true) == null, "refused");
            require(helper, timer[0] == 300, "the timer: " + timer[0]);
            require(helper, !zombie.isRemoved(), "the zombie is gone");
            require(helper, zombie.getMainHandItem().is(Items.IRON_SWORD), "the sword is gone");
            require(
                    helper,
                    seen.get(0).reason() == EntityConversion.Reason.DROWNED,
                    "reason: " + seen.get(0).reason());
            refuse[0] = false;
            Drowned drowned = zombie.convertTo(EntityType.DROWNED, true);
            require(helper, drowned != null && zombie.isRemoved(), "allowed");
            require(helper, drowned.getMainHandItem().is(Items.IRON_SWORD), "sword moved");
            require(helper, zombie.getMainHandItem().isEmpty(), "the sword exists twice");
        } finally {
            clean(helper);
        }
        helper.succeed();
    }

    private static EntityConversion.Reason reason(
            GameTestHelper helper, EntityType<? extends Mob> from, EntityType<? extends Mob> to) {
        Mob mob = make(helper, from);
        List<EntityConversion.Reason> seen = new ArrayList<>();
        try (Subscription s =
                hooks(helper)
                        .convert()
                        .subscribe((EntityConversion e) -> {
                            if (e.original().uuid().equals(mob.getUUID())) {
                                seen.add(e.reason());
                                e.cancelled(true);
                            }
                        })) {
            mob.convertTo(to, false);
        }
        require(helper, seen.size() == 1, from + ": " + seen);
        return seen.get(0);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void conversionReasonsFollowTheTypes(GameTestHelper helper) {
        List<EntityConversion.Reason> got =
                List.of(
                        reason(helper, EntityType.VILLAGER, EntityType.ZOMBIE_VILLAGER),
                        reason(helper, EntityType.ZOMBIE_VILLAGER, EntityType.VILLAGER),
                        reason(helper, EntityType.HUSK, EntityType.ZOMBIE),
                        reason(helper, EntityType.SKELETON, EntityType.STRAY),
                        reason(helper, EntityType.PIGLIN, EntityType.ZOMBIFIED_PIGLIN),
                        reason(helper, EntityType.HOGLIN, EntityType.ZOGLIN));
        require(
                helper,
                got.equals(
                        List.of(
                                EntityConversion.Reason.INFECTION,
                                EntityConversion.Reason.CURED,
                                EntityConversion.Reason.DROWNED,
                                EntityConversion.Reason.FROZEN,
                                EntityConversion.Reason.PIGLIN_ZOMBIFIED,
                                EntityConversion.Reason.UNKNOWN)),
                "reasons: " + got);
        helper.succeed();
    }

    /** The game's own timers: one ask after a refusal, and a cure that goes through. */
    @GameTest(template = "empty", batch = TIMER_BATCH, timeoutTicks = 100)
    public static void refusedConversionWaitsForItsTimer(GameTestHelper helper) {
        Difficulty before = difficulty(helper);
        difficulty(helper, Difficulty.NORMAL);
        Zombie zombie = add(helper, EntityType.ZOMBIE);
        ZombieVillager cured = add(helper, EntityType.ZOMBIE_VILLAGER);
        zombie.setInvulnerable(true);
        cured.setInvulnerable(true);
        // A player another test left online would otherwise despawn them.
        zombie.setPersistenceRequired();
        cured.setPersistenceRequired();
        CompoundTag drowning = new CompoundTag();
        drowning.putInt("DrownedConversionTime", 2);
        zombie.readAdditionalSaveData(drowning);
        CompoundTag curing = new CompoundTag();
        curing.putInt("ConversionTime", 1);
        cured.readAdditionalSaveData(curing);
        List<EntityConversion> drowned = new ArrayList<>();
        List<EntityConversion> villagers = new ArrayList<>();
        Subscription subscription =
                hooks(helper)
                        .convert()
                        .subscribe((EntityConversion e) -> {
                            if (e.original().uuid().equals(zombie.getUUID())) {
                                drowned.add(e);
                                e.cancelled(true);
                            } else if (e.original().uuid().equals(cured.getUUID())) {
                                villagers.add(e);
                            }
                        });
        helper.runAfterDelay(
                40,
                () -> {
                    try {
                        require(helper, drowned.size() == 1, "asks: " + drowned.size());
                        require(helper, !zombie.isRemoved(), "refused zombie");
                        require(
                                helper,
                                villagers.size() == 1
                                        && villagers.get(0).reason()
                                                == EntityConversion.Reason.CURED,
                                "cure: " + villagers.size());
                        require(helper, cured.isRemoved(), "cured");
                        helper.succeed();
                    } finally {
                        subscription.close();
                        difficulty(helper, before);
                        clean(helper);
                    }
                });
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void refusedZapLeavesPigAndVillagerAlone(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Difficulty before = difficulty(helper);
        difficulty(helper, Difficulty.NORMAL);
        Pig pig = add(helper, EntityType.PIG);
        Villager villager = add(helper, EntityType.VILLAGER);
        LightningBolt bolt = bolt(helper);
        List<EntityConversion> seen = new ArrayList<>();
        List<Entity> posted = new ArrayList<>();
        boolean[] refuse = {true};
        Consumer<LivingConversionEvent.Post> mod =
                event -> {
                    if (event.getEntity() == pig || event.getEntity() == villager) {
                        posted.add(event.getEntity());
                    }
                };
        NeoForge.EVENT_BUS.addListener(mod);
        try (Subscription s =
                hooks(helper)
                        .convert()
                        .subscribe((EntityConversion e) -> {
                            seen.add(e);
                            e.cancelled(refuse[0]);
                        })) {
            for (Mob mob : List.of(pig, villager)) {
                float health = mob.getHealth();
                mob.thunderHit(level, bolt);
                require(helper, !mob.isRemoved(), "refused " + mob.getType() + " is gone");
                require(helper, mob.getHealth() == health, "refused zap hurt");
                require(helper, mob.getRemainingFireTicks() <= 0, "refused zap burns");
            }
            require(helper, posted.isEmpty(), "mods got a Post for a refused zap");
            require(
                    helper,
                    seen.size() == 2
                            && seen.stream()
                                    .allMatch(e ->
                                            e.reason() == EntityConversion.Reason.LIGHTNING
                                                    && e.bolt().isPresent()),
                    "payloads: " + seen.size());
            refuse[0] = false;
            pig.thunderHit(level, bolt);
            villager.thunderHit(level, bolt);
            require(helper, pig.isRemoved() && villager.isRemoved(), "allowed zaps");
            require(helper, posted.size() == 2, "Post: " + posted.size());
        } finally {
            NeoForge.EVENT_BUS.unregister(mod);
            difficulty(helper, before);
            clean(helper);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void callersThatCannotTakeARefusalAreFound(GameTestHelper helper) {
        require(
                helper,
                ErisEntityStateHooks.calledBy(
                        java.util.Set.of(EntityStateGameTests.class.getName())),
                "the caller was not found");
        require(helper, !ErisEntityStateHooks.calledBy(java.util.Set.of("no.Such")), "found");
        helper.succeed();
    }

    // --- creeper ------------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void creeperChargeCanBeRefused(GameTestHelper helper) {
        LightningBolt bolt = bolt(helper);
        Creeper creeper = make(helper, EntityType.CREEPER);
        List<CreeperPower> seen = new ArrayList<>();
        try (Subscription s =
                hooks(helper)
                        .creeperPower()
                        .subscribe((CreeperPower e) -> {
                            seen.add(e);
                            e.cancelled(true);
                        })) {
            float health = creeper.getHealth();
            creeper.thunderHit(helper.getLevel(), bolt);
            require(helper, seen.size() == 1 && !creeper.isPowered(), "refused charge");
            require(helper, creeper.getHealth() < health, "the strike still hurts");
        }
        Creeper control = make(helper, EntityType.CREEPER);
        control.thunderHit(helper.getLevel(), bolt);
        require(helper, control.isPowered(), "control");
        helper.succeed();
    }

    // --- the Mixins were applied --------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void entityStateMixinsApplied(GameTestHelper helper) {
        // Loads the targets the other tests may not have loaded yet.
        make(helper, EntityType.ARROW);
        make(helper, EntityType.SMALL_FIREBALL);
        for (String mixin :
                List.of(
                        "EntityCombustMixin",
                        "BaseFireBlockCombustMixin",
                        "AbstractArrowCombustMixin",
                        "SmallFireballCombustMixin",
                        "ZombieCombustMixin",
                        "IgniteCombustMixin",
                        "EventHooksEntityStateMixin",
                        "MobConvertMixin",
                        "PigZapMixin",
                        "VillagerZapMixin",
                        "CreeperPowerMixin")) {
            require(helper, MixinAudit.isApplied(mixin), mixin + " was not applied");
        }
        helper.succeed();
    }

    // --- mob targets (ADR-052) ------------------------------------------------------------------

    /** The target events of the mobs a test made, as "type reason target". */
    private static final class Targets implements AutoCloseable {
        final List<String> seen = new ArrayList<>();
        Consumer<EntityTarget> answer = e -> {};
        private final Set<UUID> watched = new HashSet<>();
        // For an entity the game makes itself, so its id is not known before.
        String watchedType;
        private final Subscription subscription;

        Targets(GameTestHelper helper) {
            subscription =
                    hooks(helper)
                            .target()
                            .subscribe((EntityTarget e) -> {
                                if (watched.contains(e.entity().uuid())
                                        || e.entity().typeKey().equals(watchedType)) {
                                    seen.add(
                                            e.entity().typeKey().substring(10)
                                                    + " "
                                                    + e.reason()
                                                    + " "
                                                    + e.target()
                                                            .map(t -> t.typeKey())
                                                            .map(k -> k.substring(10))
                                                            .orElse("none"));
                                    answer.accept(e);
                                }
                            });
        }

        <T extends Entity> T watch(T entity) {
            watched.add(entity.getUUID());
            return entity;
        }

        /** The events since the last call. */
        List<String> take() {
            List<String> taken = List.copyOf(seen);
            seen.clear();
            return taken;
        }

        @Override
        public void close() {
            subscription.close();
        }
    }

    private static void expect(GameTestHelper helper, Targets targets, String... events) {
        List<String> seen = targets.take();
        require(helper, seen.equals(List.of(events)), "expected " + List.of(events) + " " + seen);
    }

    private static <T extends Entity> T watched(
            GameTestHelper helper, Targets targets, EntityType<T> type) {
        return targets.watch(add(helper, type));
    }

    /** A target written as the bridge does: no event. */
    private static void silently(Mob mob, LivingEntity target) {
        Mob previous = TargetMixinSupport.beginWrite(mob);
        try {
            mob.setTarget(target);
        } finally {
            TargetMixinSupport.endWrite(previous);
        }
    }

    private static Difficulty normal(GameTestHelper helper) {
        Difficulty before = difficulty(helper);
        clean(helper);
        difficulty(helper, Difficulty.NORMAL);
        return before;
    }

    private static void remove(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    /** A survival player standing where {@link #make} puts mobs. */
    private static ServerPlayer survivor(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        player.setGameMode(GameType.SURVIVAL);
        BlockPos at = helper.absolutePos(new BlockPos(2, 2, 2));
        player.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        return player;
    }

    @GameTest(template = "empty", batch = TARGET_BATCH)
    public static void targetNoNoteReasonsAndSameTarget(GameTestHelper helper) {
        Difficulty before = normal(helper);
        try (Targets targets = new Targets(helper)) {
            Zombie zombie = watched(helper, targets, EntityType.ZOMBIE);
            Pig pig = add(helper, EntityType.PIG);
            Cow cow = add(helper, EntityType.COW);
            zombie.setTarget(pig);
            expect(helper, targets, "zombie UNKNOWN pig");
            zombie.setTarget(pig);
            expect(helper, targets);
            zombie.setTarget(null);
            expect(helper, targets, "zombie FORGOT_TARGET none");
            zombie.setTarget(null);
            expect(helper, targets);
            silently(zombie, cow);
            cow.discard();
            zombie.setTarget(null);
            expect(helper, targets, "zombie TARGET_DIED none");
        } finally {
            clean(helper);
            difficulty(helper, before);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = TARGET_BATCH)
    public static void targetModCancelFiresNothingAndAPluginCancelIsFinal(GameTestHelper helper) {
        Difficulty before = normal(helper);
        Consumer<LivingChangeTargetEvent> refuse = e -> e.setCanceled(true);
        Consumer<LivingChangeTargetEvent> insist = e -> e.setCanceled(false);
        try (Targets targets = new Targets(helper)) {
            Zombie zombie = watched(helper, targets, EntityType.ZOMBIE);
            Pig pig = add(helper, EntityType.PIG);
            NeoForge.EVENT_BUS.addListener(refuse);
            zombie.setTarget(pig);
            NeoForge.EVENT_BUS.unregister(refuse);
            require(helper, zombie.getTarget() == null, "the mod was ignored");
            expect(helper, targets);

            targets.answer = e -> e.cancelled(true);
            NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, true, insist);
            zombie.setTarget(pig);
            require(helper, zombie.getTarget() == null, "a plugin cancel was undone");
            expect(helper, targets, "zombie UNKNOWN pig");
            targets.answer = e -> {};
            zombie.setTarget(pig);
            require(helper, zombie.getTarget() == pig, "control");
        } finally {
            NeoForge.EVENT_BUS.unregister(refuse);
            NeoForge.EVENT_BUS.unregister(insist);
            clean(helper);
            difficulty(helper, before);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = TARGET_BATCH)
    public static void targetBridgeWritesAreSilent(GameTestHelper helper) {
        Difficulty before = normal(helper);
        ErisGameBridge bridge = PluginService.bridge();
        var mod = new AtomicReference<Consumer<LivingChangeTargetEvent>>(e -> {});
        try (Targets targets = new Targets(helper)) {
            Zombie zombie = watched(helper, targets, EntityType.ZOMBIE);
            Zombie other = watched(helper, targets, EntityType.ZOMBIE);
            Pig pig = add(helper, EntityType.PIG);
            // A mod retargets another mob while the bridge writes: that one still fires.
            mod.set(e -> {
                if (e.getEntity() == zombie) {
                    other.setTarget(pig);
                }
            });
            NeoForge.EVENT_BUS.addListener(mod.get());
            ((LivingEntityBridge) bridge.entity(zombie))
                    .setTarget((LivingEntityBridge) bridge.entity(pig));
            require(helper, zombie.getTarget() == pig, "the bridge did not write");
            expect(helper, targets, "zombie UNKNOWN pig");
            NeoForge.EVENT_BUS.unregister(mod.get());
            zombie.setTarget(null);
            targets.take();

            Wolf wolf = watched(helper, targets, EntityType.WOLF);
            silently(wolf, pig);
            bridge.entity(wolf).setOwner(UUID.randomUUID());
            require(helper, wolf.getTarget() == null, "setOwner kept the target");
            expect(helper, targets);
            // Control: the same write by the game fires.
            zombie.setTarget(pig);
            expect(helper, targets, "zombie UNKNOWN pig");
        } finally {
            NeoForge.EVENT_BUS.unregister(mod.get());
            clean(helper);
            difficulty(helper, before);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = TARGET_BATCH)
    public static void targetFakePlayersLoadingAndOtherThreadsAreSilent(GameTestHelper helper) {
        Difficulty before = normal(helper);
        try (Targets targets = new Targets(helper)) {
            Zombie zombie = watched(helper, targets, EntityType.ZOMBIE);
            Pig pig = add(helper, EntityType.PIG);
            zombie.setTarget(FakePlayerFactory.getMinecraft(helper.getLevel()));
            expect(helper, targets);
            silently(zombie, null);

            Thread thread = new Thread(() -> zombie.setTarget(pig));
            thread.start();
            thread.join();
            expect(helper, targets);
            silently(zombie, null);

            // Anger restored while the entity loads.
            Wolf loading = targets.watch(make(helper, EntityType.WOLF));
            CompoundTag saved = new CompoundTag();
            saved.putInt("AngerTime", 100);
            saved.putUUID("AngryAt", pig.getUUID());
            loading.readPersistentAngerSaveData(helper.getLevel(), saved);
            require(helper, loading.getTarget() == pig, "the anger was not restored");
            expect(helper, targets);
            // With a note it fires although the mob is in no world yet.
            Zombie joining = targets.watch(make(helper, EntityType.ZOMBIE));
            TargetMixinSupport.note(joining, pig, EntityTarget.Reason.REINFORCEMENT_TARGET);
            joining.setTarget(pig);
            expect(helper, targets, "zombie REINFORCEMENT_TARGET pig");
            // Control.
            zombie.setTarget(pig);
            expect(helper, targets, "zombie UNKNOWN pig");
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        } finally {
            clean(helper);
            difficulty(helper, before);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = TARGET_BATCH)
    public static void targetCanBeReplacedAndNotesStayWithTheirMob(GameTestHelper helper) {
        Difficulty before = normal(helper);
        ErisGameBridge bridge = PluginService.bridge();
        var mod = new AtomicReference<Consumer<LivingChangeTargetEvent>>(e -> {});
        try (Targets targets = new Targets(helper)) {
            Zombie zombie = watched(helper, targets, EntityType.ZOMBIE);
            Zombie other = watched(helper, targets, EntityType.ZOMBIE);
            Pig pig = add(helper, EntityType.PIG);
            Cow cow = add(helper, EntityType.COW);
            targets.answer = e -> e.target(Optional.of(bridge.entity(cow)));
            zombie.setTarget(pig);
            require(helper, zombie.getTarget() == cow, "not replaced");
            targets.answer = e -> e.target(Optional.empty());
            zombie.setTarget(pig);
            require(helper, zombie.getTarget() == null, "not emptied");
            Pig gone = add(helper, EntityType.PIG);
            gone.discard();
            silently(zombie, cow);
            targets.answer = e -> e.target(Optional.of(bridge.entity(gone)));
            zombie.setTarget(pig);
            require(helper, zombie.getTarget() == cow, "a removed target was used");
            targets.answer = e -> {};
            targets.take();
            silently(zombie, null);

            // A note never reaches another mob or target.
            TargetMixinSupport.note(zombie, pig, EntityTarget.Reason.COLLISION);
            other.setTarget(pig);
            zombie.setTarget(pig);
            expect(helper, targets, "zombie UNKNOWN pig", "zombie UNKNOWN pig");
            silently(zombie, null);
            TargetMixinSupport.note(zombie, pig, EntityTarget.Reason.COLLISION);
            zombie.setTarget(cow);
            zombie.setTarget(pig);
            expect(helper, targets, "zombie UNKNOWN cow", "zombie UNKNOWN pig");
            silently(zombie, null);

            // A mod redirects the target: the reason survives.
            mod.set(e -> e.setNewAboutToBeSetTarget(cow));
            NeoForge.EVENT_BUS.addListener(mod.get());
            TargetMixinSupport.note(zombie, pig, EntityTarget.Reason.COLLISION);
            zombie.setTarget(pig);
            expect(helper, targets, "zombie COLLISION cow");
        } finally {
            NeoForge.EVENT_BUS.unregister(mod.get());
            clean(helper);
            difficulty(helper, before);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = TARGET_BATCH)
    public static void targetGoalsNameTheirReasons(GameTestHelper helper) {
        Difficulty before = normal(helper);
        ServerPlayer player = survivor(helper);
        try (Targets targets = new Targets(helper)) {
            Zombie zombie = watched(helper, targets, EntityType.ZOMBIE);
            Zombie neighbour = watched(helper, targets, EntityType.ZOMBIE);
            Pig pig = add(helper, EntityType.PIG);
            zombie.setLastHurtByMob(pig);
            var hurt = new HurtByTargetGoal(zombie).setAlertOthers();
            hurt.start();
            expect(
                    helper,
                    targets,
                    "zombie TARGET_ATTACKED_ENTITY pig",
                    "zombie TARGET_ATTACKED_NEARBY_ENTITY pig");
            silently(zombie, null);
            require(helper, hurt.canContinueToUse(), "the goal gave up");
            expect(helper, targets, "zombie CLOSEST_ENTITY pig");
            require(helper, hurt.canContinueToUse(), "the goal gave up");
            expect(helper, targets);
            hurt.stop();
            expect(helper, targets, "zombie FORGOT_TARGET none");

            var closest = new NearestAttackableTargetGoal<>(zombie, Pig.class, false);
            closest.setTarget(pig);
            closest.start();
            expect(helper, targets, "zombie CLOSEST_ENTITY pig");
            silently(zombie, null);
            closest.setTarget(player);
            closest.start();
            expect(helper, targets, "zombie CLOSEST_PLAYER player");
            silently(zombie, pig);
            pig.kill();
            closest.stop();
            expect(helper, targets, "zombie FORGOT_TARGET none");

            Wolf wolf = watched(helper, targets, EntityType.WOLF);
            wolf.tame(player);
            Pig attacker = add(helper, EntityType.PIG);
            player.tickCount = 100;
            player.setLastHurtByMob(attacker);
            var defend = new OwnerHurtByTargetGoal(wolf);
            require(helper, defend.canUse(), "no defence");
            defend.start();
            expect(helper, targets, "wolf TARGET_ATTACKED_OWNER pig");
            silently(wolf, null);
            player.setLastHurtMob(attacker);
            var join = new OwnerHurtTargetGoal(wolf);
            require(helper, join.canUse(), "no attack");
            join.start();
            expect(helper, targets, "wolf OWNER_ATTACKED_TARGET pig");
        } finally {
            remove(helper, player);
            clean(helper);
            difficulty(helper, before);
        }
        helper.succeed();
    }

    /** The one goal of {@code mob} whose class is named {@code name}. */
    private static Goal goal(GameTestHelper helper, GoalSelector selector, String name) {
        return selector.getAvailableGoals().stream()
                .map(WrappedGoal::getGoal)
                .filter(goal -> goal.getClass().getSimpleName().equals(name))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("no goal " + name));
    }

    private static Object call(Object on, Class<?> owner, String name, Object... args) {
        for (Method method : owner.getDeclaredMethods()) {
            if (method.getName().equals(name) && method.getParameterCount() == args.length) {
                try {
                    method.setAccessible(true);
                    return method.invoke(on, args);
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            }
        }
        throw new IllegalStateException("no method " + name);
    }

    @GameTest(template = "empty", batch = TARGET_BATCH)
    public static void targetSpecialMobsNameTheirReasons(GameTestHelper helper) {
        Difficulty before = normal(helper);
        ServerPlayer player = survivor(helper);
        try (Targets targets = new Targets(helper)) {
            Pig pig = add(helper, EntityType.PIG);

            TraderLlama llama = watched(helper, targets, EntityType.TRADER_LLAMA);
            WanderingTrader trader = add(helper, EntityType.WANDERING_TRADER);
            llama.setLeashedTo(trader, true);
            trader.tickCount = 100;
            trader.setLastHurtByMob(pig);
            Goal llamaGoal =
                    goal(helper, llama.targetSelector, "TraderLlamaDefendWanderingTraderGoal");
            require(helper, llamaGoal.canUse(), "the llama does not defend");
            llamaGoal.start();
            expect(helper, targets, "trader_llama TARGET_ATTACKED_OWNER pig");
            llama.dropLeash(true, false);

            Zombie master = add(helper, EntityType.ZOMBIE);
            silently(master, pig);
            Vex vex = watched(helper, targets, EntityType.VEX);
            vex.setOwner(master);
            goal(helper, vex.targetSelector, "VexCopyOwnerTargetGoal").start();
            expect(helper, targets, "vex OWNER_ATTACKED_TARGET pig");

            IronGolem golem = watched(helper, targets, EntityType.IRON_GOLEM);
            Villager villager = add(helper, EntityType.VILLAGER);
            villager.getGossips().add(player.getUUID(), GossipType.MAJOR_NEGATIVE, 100);
            var village = new DefendVillageTargetGoal(golem);
            require(helper, village.canUse(), "the village is not defended");
            village.start();
            expect(helper, targets, "iron_golem DEFEND_VILLAGE player");
            silently(golem, null);
            Zombie bumped = add(helper, EntityType.ZOMBIE);
            for (int i = 0; i < 1000 && golem.getTarget() != bumped; i++) {
                call(golem, IronGolem.class, "doPush", bumped);
            }
            expect(helper, targets, "iron_golem COLLISION zombie");

            Bee hurtBee = watched(helper, targets, EntityType.BEE);
            Bee helperBee = watched(helper, targets, EntityType.BEE);
            hurtBee.setLastHurtByMob(pig);
            goal(helper, hurtBee.targetSelector, "BeeHurtByOtherGoal").start();
            require(
                    helper,
                    targets.take()
                            .equals(
                                    List.of(
                                            "bee TARGET_ATTACKED_ENTITY pig",
                                            "bee TARGET_ATTACKED_ENTITY pig")),
                    "bee alert");
            hurtBee.discard();
            helperBee.discard();

            Panda hurtPanda = watched(helper, targets, EntityType.PANDA);
            Panda angry = watched(helper, targets, EntityType.PANDA);
            angry.setMainGene(Panda.Gene.AGGRESSIVE);
            angry.setHiddenGene(Panda.Gene.AGGRESSIVE);
            hurtPanda.setLastHurtByMob(pig);
            goal(helper, hurtPanda.targetSelector, "PandaHurtByTargetGoal").start();
            expect(
                    helper,
                    targets,
                    "panda TARGET_ATTACKED_ENTITY pig",
                    "panda TARGET_ATTACKED_ENTITY pig");

            ZombifiedPiglin first = add(helper, EntityType.ZOMBIFIED_PIGLIN);
            ZombifiedPiglin second = watched(helper, targets, EntityType.ZOMBIFIED_PIGLIN);
            silently(first, pig);
            call(first, ZombifiedPiglin.class, "alertOthers");
            expect(helper, targets, "zombified_piglin TARGET_ATTACKED_NEARBY_ENTITY pig");
            first.discard();
            second.discard();

            Pillager leader = add(helper, EntityType.PILLAGER);
            Pillager follower = watched(helper, targets, EntityType.PILLAGER);
            silently(leader, player);
            Goal hold = goal(helper, leader.goalSelector, "HoldGroundAttackGoal");
            hold.start();
            expect(helper, targets, "pillager FOLLOW_LEADER player");
            silently(follower, null);
            hold.stop();
            expect(helper, targets, "pillager FOLLOW_LEADER player");
            leader.discard();
            follower.discard();

            Phantom phantom = watched(helper, targets, EntityType.PHANTOM);
            Goal swoop = goal(helper, phantom.targetSelector, "PhantomAttackPlayerTargetGoal");
            for (int i = 0; i < 100 && phantom.getTarget() == null; i++) {
                swoop.canUse();
            }
            expect(helper, targets, "phantom CLOSEST_PLAYER player");
        } finally {
            remove(helper, player);
            clean(helper);
            difficulty(helper, before);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = TARGET_BATCH)
    public static void targetHivesNameTheClosestPlayer(GameTestHelper helper) {
        Difficulty before = normal(helper);
        ServerPlayer player = survivor(helper);
        BlockPos hive = new BlockPos(2, 2, 2);
        try (Targets targets = new Targets(helper)) {
            helper.setBlock(hive, Blocks.BEEHIVE);
            BlockPos at = helper.absolutePos(hive);
            Bee bee = watched(helper, targets, EntityType.BEE);
            call(Blocks.BEEHIVE, BeehiveBlock.class, "angerNearbyBees", helper.getLevel(), at);
            expect(helper, targets, "bee CLOSEST_PLAYER player");
            silently(bee, null);

            var entity = (BeehiveBlockEntity) helper.getLevel().getBlockEntity(at);
            Bee stored = make(helper, EntityType.BEE);
            entity.addOccupant(stored);
            bee.discard();
            // The hive releases a new bee with an id of its own.
            targets.watchedType = "minecraft:bee";
            entity.emptyAllLivingFromHive(
                    player,
                    helper.getLevel().getBlockState(at),
                    BeehiveBlockEntity.BeeReleaseStatus.EMERGENCY);
            expect(helper, targets, "bee CLOSEST_PLAYER player");
        } finally {
            helper.setBlock(hive, Blocks.AIR);
            remove(helper, player);
            clean(helper);
            difficulty(helper, before);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = TARGET_BATCH)
    public static void targetBrainMobsNameTheClosest(GameTestHelper helper) {
        Difficulty before = normal(helper);
        try (Targets targets = new Targets(helper)) {
            Pig pig = add(helper, EntityType.PIG);
            Piglin piglin = watched(helper, targets, EntityType.PIGLIN);
            piglin.getBrain().eraseMemory(MemoryModuleType.ATTACK_TARGET);
            var attack = StartAttacking.<Piglin>create(p -> Optional.of(pig));
            targets.answer = e -> e.cancelled(true);
            attack.tryStart(helper.getLevel(), piglin, helper.getLevel().getGameTime());
            require(
                    helper,
                    !piglin.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_TARGET),
                    "a refused brain target was set");
            expect(helper, targets, "piglin CLOSEST_ENTITY pig");
            targets.answer = e -> {};
            attack.tryStart(helper.getLevel(), piglin, helper.getLevel().getGameTime());
            require(
                    helper,
                    piglin.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_TARGET),
                    "control");
            expect(helper, targets, "piglin CLOSEST_ENTITY pig");
        } finally {
            clean(helper);
            difficulty(helper, before);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = TARGET_BATCH)
    public static void targetTemptGoalCanBeRefused(GameTestHelper helper) {
        clean(helper);
        ErisGameBridge bridge = PluginService.bridge();
        ServerPlayer player = survivor(helper);
        ServerPlayer second = survivor(helper);
        try (Targets targets = new Targets(helper)) {
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WHEAT));
            Cow cow = watched(helper, targets, EntityType.COW);
            var tempt = new TemptGoal(cow, 1.0, stack -> stack.is(Items.WHEAT), false);
            require(helper, tempt.canUse(), "control");
            expect(helper, targets, "cow TEMPT player");
            // Every time it finds the player, as on Paper.
            require(helper, tempt.canContinueToUse(), "control");
            expect(helper, targets, "cow TEMPT player");
            targets.answer = e -> e.cancelled(true);
            require(helper, !tempt.canUse(), "a refused temptation");
            targets.answer = e -> e.target(Optional.empty());
            require(helper, !tempt.canUse(), "an emptied temptation");
            targets.answer = e -> e.target(Optional.of(bridge.entity(cow)));
            require(helper, !tempt.canUse(), "only a player tempts");
            targets.answer = e -> e.target(Optional.of(bridge.entity(second)));
            require(helper, tempt.canUse(), "replaced");
            require(helper, field(tempt, TemptGoal.class, "player") == second, "not replaced");
            targets.take();
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            require(helper, !tempt.canUse(), "nobody holds wheat");
            expect(helper, targets);
        } finally {
            remove(helper, player);
            remove(helper, second);
            clean(helper);
        }
        helper.succeed();
    }

    private static Object field(Object on, Class<?> owner, String name) {
        try {
            var field = owner.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(on);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    @GameTest(template = "empty", batch = TARGET_BATCH)
    public static void targetTemptingSensorKeepsItsMemoryOnACancel(GameTestHelper helper) {
        clean(helper);
        ErisGameBridge bridge = PluginService.bridge();
        ServerPlayer player = survivor(helper);
        ServerPlayer second = survivor(helper);
        try (Targets targets = new Targets(helper)) {
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WHEAT));
            Goat goat = watched(helper, targets, EntityType.GOAT);
            var sensor = new TemptingSensor(stack -> stack.is(Items.WHEAT));
            Runnable sense =
                    () -> call(sensor, TemptingSensor.class, "doTick", helper.getLevel(), goat);
            var brain = goat.getBrain();
            sense.run();
            require(
                    helper,
                    brain.getMemory(MemoryModuleType.TEMPTING_PLAYER).orElse(null) == player,
                    "control");
            expect(helper, targets, "goat TEMPT player");
            brain.setMemory(MemoryModuleType.TEMPTING_PLAYER, second);
            targets.answer = e -> e.cancelled(true);
            sense.run();
            require(
                    helper,
                    brain.getMemory(MemoryModuleType.TEMPTING_PLAYER).orElse(null) == second,
                    "a cancel changed the memory");
            targets.answer = e -> e.target(Optional.of(bridge.entity(second)));
            brain.eraseMemory(MemoryModuleType.TEMPTING_PLAYER);
            sense.run();
            require(
                    helper,
                    brain.getMemory(MemoryModuleType.TEMPTING_PLAYER).orElse(null) == second,
                    "not replaced");
            targets.answer = e -> e.target(Optional.empty());
            sense.run();
            require(helper, !brain.hasMemoryValue(MemoryModuleType.TEMPTING_PLAYER), "not erased");
            // A player who has left counts as a cancel.
            var left = bridge.entity(second);
            remove(helper, second);
            brain.setMemory(MemoryModuleType.TEMPTING_PLAYER, player);
            targets.answer = e -> e.target(Optional.of(left));
            sense.run();
            require(
                    helper,
                    brain.getMemory(MemoryModuleType.TEMPTING_PLAYER).orElse(null) == player,
                    "a departed replacement changed the memory");
        } finally {
            remove(helper, player);
            if (helper.getLevel().getServer().getPlayerList().getPlayer(second.getUUID()) != null) {
                remove(helper, second);
            }
            clean(helper);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = TARGET_BATCH)
    public static void targetMixinsApplied(GameTestHelper helper) throws ClassNotFoundException {
        // A Mixin applies when its target loads; do not depend on another test loading these.
        for (String target : List.of("Bee$BeeHurtByOtherGoal", "Panda$PandaHurtByTargetGoal")) {
            Class.forName(
                    "net.minecraft.world.entity.animal." + target,
                    false,
                    net.minecraft.world.entity.animal.Bee.class.getClassLoader());
        }
        for (String mixin :
                List.of(
                        "LivingChangeTargetMixin",
                        "TemptGoalMixin",
                        "TemptingSensorMixin",
                        "HurtByTargetGoalMixin",
                        "NearestAttackableTargetGoalMixin",
                        "TargetGoalMixin",
                        "OwnerDefendTargetMixin",
                        "OwnerAttackTargetMixin",
                        "VexCopyOwnerTargetMixin",
                        "DefendVillageTargetMixin",
                        "IronGolemTargetMixin",
                        "AlertOtherTargetMixin",
                        "ZombifiedPiglinTargetMixin",
                        "RaiderHoldGroundTargetMixin",
                        "PhantomTargetMixin",
                        "BeehiveBlockTargetMixin",
                        "BeehiveBlockEntityTargetMixin",
                        "ZombieReinforcementTargetMixin")) {
            require(helper, MixinAudit.isApplied(mixin), mixin + " was not applied");
        }
        helper.succeed();
    }
}
