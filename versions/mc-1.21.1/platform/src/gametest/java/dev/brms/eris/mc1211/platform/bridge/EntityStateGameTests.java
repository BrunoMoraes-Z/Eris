// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.CreeperPower;
import dev.brms.eris.bridge.EntityCombust;
import dev.brms.eris.bridge.EntityConversion;
import dev.brms.eris.bridge.EntityStateHooks;
import dev.brms.eris.bridge.EntityTame;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.EntityStateMixinSupport;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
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
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Drowned;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.monster.ZombieVillager;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantedItemInUse;
import net.minecraft.world.item.enchantment.LevelBasedValue;
import net.minecraft.world.item.enchantment.effects.Ignite;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.entity.living.AnimalTameEvent;
import net.neoforged.neoforge.event.entity.living.LivingConversionEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * In-game tests of the entity state hooks of ADR-050. Hooks and difficulty are global, so the tests
 * run in their own batches, look only at their own entities and put the difficulty back.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class EntityStateGameTests {

    private static final String BATCH = "eris_entity_state";
    private static final String TIMER_BATCH = "eris_entity_state_timer";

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
}
