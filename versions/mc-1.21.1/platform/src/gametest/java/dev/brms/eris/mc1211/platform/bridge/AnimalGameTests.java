// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.AnimalHooks;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.AnimalMixinSupport;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.SpawnTypeCarrier;
import io.netty.channel.embedded.EmbeddedChannel;
import java.lang.reflect.Method;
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
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.behavior.VillagerMakeLove;
import net.minecraft.world.entity.ai.goal.BreedGoal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Bee;
import net.minecraft.world.entity.animal.Cat;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.animal.Fox;
import net.minecraft.world.entity.animal.Panda;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.entity.animal.Turtle;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.entity.animal.camel.Camel;
import net.minecraft.world.entity.animal.frog.Frog;
import net.minecraft.world.entity.animal.horse.Horse;
import net.minecraft.world.entity.animal.horse.Llama;
import net.minecraft.world.entity.animal.sniffer.Sniffer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BeehiveBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.BabyEntitySpawnEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The animal hooks of ADR-071 track E1. Above all, what each answer costs in food, dye, children,
 * experience and bees. Hooks are global, so every listener looks only at the entities of its own
 * test.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings({"try", "removal"}) // a subscription is held open; the mock connection
public final class AnimalGameTests {

    private static final String BATCH = "eris_animals";

    private static final BlockPos AT = new BlockPos(2, 2, 2);

    private AnimalGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static AnimalHooks hooks(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge.entityHooks().animals();
    }

    private static ServerPlayer player(GameTestHelper helper) {
        var level = helper.getLevel();
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-a-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        level.getServer(), level, cookie.gameProfile(), cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        net.neoforged.neoforge.network.registration.NetworkRegistry.configureMockConnection(
                connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        Vec3 at = Vec3.atBottomCenterOf(helper.absolutePos(AT));
        player.moveTo(at.x, at.y, at.z, 0.0F, 0.0F);
        player.getInventory().clearContent();
        return player;
    }

    private static void leave(ServerPlayer player) {
        if (!player.hasDisconnected()) {
            player.getServer().getPlayerList().remove(player);
        }
    }

    private static EmbeddedChannel channel(ServerPlayer player) {
        return (EmbeddedChannel) player.connection.getConnection().channel();
    }

    private static boolean resynced(ServerPlayer player) {
        return channel(player).outboundMessages().stream()
                .anyMatch(ClientboundContainerSetContentPacket.class::isInstance);
    }

    private static <T extends Mob> T spawn(GameTestHelper helper, EntityType<T> type) {
        T mob = helper.spawn(type, AT);
        mob.setNoAi(true);
        return mob;
    }

    private static ItemStack hold(ServerPlayer player, ItemStack stack) {
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        channel(player).outboundMessages().clear();
        return stack;
    }

    /** Subscribes, for the payloads about {@code entity} only. */
    private static <E> Subscription on(
            HookPoint<E> hook,
            java.util.function.Function<E, UUID> about,
            Entity entity,
            List<E> seen,
            Consumer<E> answer) {
        return hook.subscribe(payload -> {
            if (about.apply(payload).equals(entity.getUUID())) {
                seen.add(payload);
                answer.accept(payload);
            }
        });
    }

    private static <T extends Entity> List<T> around(GameTestHelper helper, Class<T> type) {
        Vec3 at = Vec3.atCenterOf(helper.absolutePos(AT));
        return helper.getLevel()
                .getEntitiesOfClass(type, new AABB(at, at).inflate(4), e -> !e.isRemoved());
    }

    private static void clear(GameTestHelper helper) {
        around(helper, Entity.class).stream()
                .filter(entity -> !(entity instanceof ServerPlayer))
                .forEach(Entity::discard);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void animalMixinsAreApplied(GameTestHelper helper) {
        // A Mixin is applied when its target class loads.
        for (EntityType<? extends Mob> type :
                List.of(
                        EntityType.COW,
                        EntityType.HORSE,
                        EntityType.LLAMA,
                        EntityType.CAMEL,
                        EntityType.PANDA,
                        EntityType.FOX,
                        EntityType.TURTLE,
                        EntityType.SNIFFER,
                        EntityType.FROG,
                        EntityType.CAT,
                        EntityType.WOLF,
                        EntityType.SHEEP)) {
            spawn(helper, type);
        }
        new VillagerMakeLove();
        require(helper, DyeItem.byColor(DyeColor.RED) != null, "dye item");
        require(helper, Blocks.BEEHIVE.defaultBlockState().hasBlockEntity(), "hive");
        helper.setBlock(AT.above(), Blocks.BEEHIVE);
        for (String mixin :
                new String[] {
                    "AnimalBreedingMixin",
                    "HorseLoveMixin",
                    "LlamaLoveMixin",
                    "CamelLoveMixin",
                    "PandaAnimalMixin",
                    "CamelSitMixin",
                    "TamableAnimalStateMixin",
                    "FoxSitMixin",
                    "SheepRegrowMixin",
                    "CatDyeMixin",
                    "WolfDyeMixin",
                    "DyeItemSheepMixin",
                    "FrogBreedMixin",
                    "SnifferBreedMixin",
                    "TurtleBreedGoalMixin",
                    "FoxBreedGoalMixin",
                    "FoxTrustAccess",
                    "VillagerMakeLoveMixin",
                    "BeehiveEnterMixin"
                }) {
            require(helper, MixinAudit.isApplied(mixin), mixin);
        }
        helper.setBlock(AT.above(), Blocks.AIR);
        clear(helper);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void feedingIntoLove(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        try {
            for (String how : new String[] {"accept", "cancel", "ticks", "remove", "take"}) {
                Cow cow = spawn(helper, EntityType.COW);
                ItemStack wheat = hold(player, new ItemStack(Items.WHEAT, 3));
                List<dev.brms.eris.bridge.EnterLove> seen = new ArrayList<>();
                InteractionResult result;
                try (Subscription plugin =
                        on(
                                hooks(helper).love(),
                                p -> p.animal().uuid(),
                                cow,
                                seen,
                                p -> {
                                    switch (how) {
                                        case "cancel" -> p.cancelled(true);
                                        case "ticks" -> p.ticks(100);
                                        case "remove" -> cow.discard();
                                        case "take" -> wheat.setCount(0);
                                        default -> {}
                                    }
                                })) {
                    result = cow.mobInteract(player, InteractionHand.MAIN_HAND);
                }
                require(helper, seen.size() == 1, how + ": events " + seen.size());
                require(helper, seen.get(0).player().isPresent(), how + ": no player");
                require(helper, result == InteractionResult.SUCCESS, how + ": " + result);
                boolean loved = how.equals("accept") || how.equals("ticks");
                int left = loved ? 2 : how.equals("take") ? 0 : 3;
                require(helper, wheat.getCount() == left, how + ": wheat " + wheat.getCount());
                int ticks = how.equals("accept") ? 600 : how.equals("ticks") ? 100 : 0;
                require(helper, cow.getInLoveTime() == ticks, how + ": " + cow.getInLoveTime());
                require(helper, loved || resynced(player), how + ": client not told");
                cow.discard();
            }
            // Love a mod's code gives is asked about too.
            Cow cow = spawn(helper, EntityType.COW);
            List<dev.brms.eris.bridge.EnterLove> seen = new ArrayList<>();
            try (Subscription plugin =
                    on(
                            hooks(helper).love(),
                            p -> p.animal().uuid(),
                            cow,
                            seen,
                            p -> p.cancelled(true))) {
                cow.setInLove(null);
            }
            require(helper, seen.size() == 1 && !cow.isInLove(), "direct love");
        } finally {
            leave(player);
            clear(helper);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void refusedLoveOfWolfPandaHorseLlamaCamel(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        try {
            Wolf wolf = spawn(helper, EntityType.WOLF);
            wolf.tame(player);
            wolf.setOrderedToSit(false);
            ItemStack meat = hold(player, new ItemStack(Items.BEEF, 2));
            refusedFeed(helper, wolf, () -> wolf.mobInteract(player, InteractionHand.MAIN_HAND));
            require(helper, meat.getCount() == 2, "wolf used the meat");
            require(helper, !wolf.isOrderedToSit(), "the refused feeding sat the wolf");

            Panda panda = spawn(helper, EntityType.PANDA);
            ItemStack bamboo = hold(player, new ItemStack(Items.BAMBOO, 2));
            refusedFeed(helper, panda, () -> panda.mobInteract(player, InteractionHand.MAIN_HAND));
            require(helper, bamboo.getCount() == 2, "panda used the bamboo");
            require(helper, !panda.isSitting(), "panda sat down to eat");

            Horse horse = spawn(helper, EntityType.HORSE);
            horse.setTamed(true);
            horse.setAge(0);
            horse.setHealth(horse.getMaxHealth());
            ItemStack carrot = hold(player, new ItemStack(Items.GOLDEN_CARROT, 2));
            refusedFeed(helper, horse, () -> horse.fedFood(player, carrot));
            require(helper, carrot.getCount() == 2, "healthy horse used the carrot");
            horse.setHealth(horse.getMaxHealth() - 10);
            refusedFeed(helper, horse, () -> horse.fedFood(player, carrot));
            require(helper, carrot.getCount() == 1, "the carrot that healed was not used");
            require(helper, horse.getHealth() > horse.getMaxHealth() - 10, "not healed");

            Llama llama = spawn(helper, EntityType.LLAMA);
            llama.setTamed(true);
            llama.setHealth(llama.getMaxHealth());
            ItemStack hay = hold(player, new ItemStack(Items.HAY_BLOCK, 2));
            refusedFeed(helper, llama, () -> llama.fedFood(player, hay));
            require(helper, hay.getCount() == 2, "llama used the hay");

            Camel camel = spawn(helper, EntityType.CAMEL);
            camel.setTamed(true);
            camel.setHealth(camel.getMaxHealth());
            ItemStack cactus = hold(player, new ItemStack(Items.CACTUS, 2));
            refusedFeed(helper, camel, () -> camel.fedFood(player, cactus));
            require(helper, cactus.getCount() == 2, "camel used the cactus");

            // Accepted, the horse is in love with one question and one carrot used.
            Horse other = spawn(helper, EntityType.HORSE);
            other.setTamed(true);
            other.setAge(0);
            ItemStack golden = hold(player, new ItemStack(Items.GOLDEN_CARROT, 2));
            List<dev.brms.eris.bridge.EnterLove> seen = new ArrayList<>();
            try (Subscription plugin =
                    on(hooks(helper).love(), p -> p.animal().uuid(), other, seen, p -> {})) {
                other.fedFood(player, golden);
            }
            require(helper, seen.size() == 1, "horse events " + seen.size());
            require(helper, other.isInLove() && golden.getCount() == 1, "horse not in love");
        } finally {
            leave(player);
            clear(helper);
        }
        helper.succeed();
    }

    private static void refusedFeed(GameTestHelper helper, Animal animal, Runnable feed) {
        List<dev.brms.eris.bridge.EnterLove> seen = new ArrayList<>();
        try (Subscription plugin =
                on(
                        hooks(helper).love(),
                        p -> p.animal().uuid(),
                        animal,
                        seen,
                        p -> p.cancelled(true))) {
            feed.run();
        }
        require(helper, seen.size() == 1, animal.getType() + ": events " + seen.size());
        require(helper, !animal.isInLove(), animal.getType() + " is in love");
    }

    private static int orbValue(GameTestHelper helper) {
        int sum = 0;
        for (ExperienceOrb orb : around(helper, ExperienceOrb.class)) {
            sum += orb.value;
        }
        return sum;
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void births(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        boolean loot = level.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT);
        level.getGameRules().getRule(GameRules.RULE_DOMOBLOOT).set(true, level.getServer());
        try {
            for (String how :
                    new String[] {
                        "accept", "cancel", "child", "none", "three", "parent", "mod", "modchild"
                    }) {
                clear(helper);
                Cow mother = spawn(helper, EntityType.COW);
                Cow father = spawn(helper, EntityType.COW);
                mother.setInLove(null);
                father.setInLove(null);
                List<dev.brms.eris.bridge.EntityBreed> seen = new ArrayList<>();
                Cow own = EntityType.COW.create(level);
                Consumer<BabyEntitySpawnEvent> mod =
                        event -> {
                            if (event.getParentA() != mother) {
                                return;
                            }
                            if (how.equals("mod")) {
                                event.setCanceled(true);
                            } else {
                                event.setChild(own);
                            }
                        };
                if (how.startsWith("mod")) {
                    NeoForge.EVENT_BUS.addListener(BabyEntitySpawnEvent.class, mod);
                }
                try (Subscription plugin =
                        on(
                                hooks(helper).breed(),
                                p -> p.mother().uuid(),
                                mother,
                                seen,
                                p -> {
                                    switch (how) {
                                        case "cancel" -> p.cancelled(true);
                                        case "none" -> p.experience(0);
                                        case "three" -> p.experience(3);
                                        case "parent" -> father.discard();
                                        case "child" -> p.child().remove();
                                        default -> {}
                                    }
                                })) {
                    mother.spawnChildFromBreeding(level, father);
                } finally {
                    NeoForge.EVENT_BUS.unregister(mod);
                }
                List<Cow> young = around(helper, Cow.class).stream().filter(Cow::isBaby).toList();
                boolean born = !List.of("cancel", "child", "mod").contains(how);
                require(helper, seen.size() == (how.equals("mod") ? 0 : 1), how + ": events");
                if (how.equals("modchild")) {
                    require(
                            helper,
                            seen.get(0).child().uuid().equals(own.getUUID()) && young.get(0) == own,
                            "the mod's child was not kept");
                }
                require(helper, young.size() == (born ? 1 : 0), how + ": young " + young.size());
                int orbs = orbValue(helper);
                if (how.equals("three")) {
                    require(helper, orbs == 3, how + ": experience " + orbs);
                } else if (List.of("accept", "parent", "modchild").contains(how)) {
                    require(helper, orbs >= 1 && orbs <= 7, how + ": experience " + orbs);
                } else {
                    require(helper, orbs == 0, how + ": experience " + orbs);
                }
                require(
                        helper,
                        mother.isInLove() == (how.equals("cancel") || how.equals("child")),
                        how + ": love " + mother.isInLove());
                if (how.equals("accept")) {
                    require(
                            helper,
                            ((SpawnTypeCarrier) young.get(0)).eris$spawnedNow()
                                    == MobSpawnType.BREEDING,
                            "spawn type");
                }
            }
        } finally {
            level.getGameRules().getRule(GameRules.RULE_DOMOBLOOT).set(loot, level.getServer());
            clear(helper);
        }
        helper.succeed();
    }

    /** Runs the breeding goal of a mob until it breeds or gives up. */
    private static void breedByGoal(Animal mother) {
        BreedGoal goal =
                (BreedGoal)
                        mother.goalSelector.getAvailableGoals().stream()
                                .map(WrappedGoal::getGoal)
                                .filter(BreedGoal.class::isInstance)
                                .findFirst()
                                .orElseThrow();
        if (goal.canUse()) {
            goal.start();
            for (int i = 0; i < 40; i++) {
                goal.tick();
                if (!mother.isInLove()) {
                    break;
                }
            }
            goal.stop();
        }
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void foxCubsAndTurtleEggs(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        boolean loot = level.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT);
        level.getGameRules().getRule(GameRules.RULE_DOMOBLOOT).set(true, level.getServer());
        try {
            for (String how : new String[] {"accept", "cancel", "child"}) {
                boolean cancel = !how.equals("accept");
                clear(helper);
                Fox mother = spawn(helper, EntityType.FOX);
                Fox father = spawn(helper, EntityType.FOX);
                mother.setInLove(null);
                father.setInLove(null);
                List<dev.brms.eris.bridge.EntityBreed> seen = new ArrayList<>();
                try (Subscription plugin =
                        hooks(helper)
                                .breed()
                                .subscribe(p -> {
                                    if (p.mother().uuid().equals(mother.getUUID())) {
                                        seen.add(p);
                                        p.experience(5);
                                        if (how.equals("child")) {
                                            p.child().remove();
                                        } else {
                                            p.cancelled(cancel);
                                        }
                                    }
                                })) {
                    breedByGoal(mother);
                }
                require(helper, !seen.isEmpty(), "fox: no event");
                long cubs = around(helper, Fox.class).stream().filter(Fox::isBaby).count();
                require(helper, cubs == (cancel ? 0 : 1), "fox " + cancel + ": cubs " + cubs);
                require(helper, orbValue(helper) == (cancel ? 0 : 5), "fox xp " + orbValue(helper));

                clear(helper);
                Turtle turtle = spawn(helper, EntityType.TURTLE);
                Turtle mate = spawn(helper, EntityType.TURTLE);
                turtle.setInLove(null);
                mate.setInLove(null);
                List<dev.brms.eris.bridge.FertilizeEgg> eggs = new ArrayList<>();
                try (Subscription plugin =
                        on(
                                hooks(helper).fertilize(),
                                p -> p.mother().uuid(),
                                turtle,
                                eggs,
                                p -> {
                                    p.experience(4);
                                    p.cancelled(cancel);
                                })) {
                    breedByGoal(turtle);
                }
                require(helper, eggs.size() == 1, "turtle events " + eggs.size());
                require(helper, turtle.hasEgg() != cancel, "turtle egg " + cancel);
                require(helper, orbValue(helper) == (cancel ? 0 : 4), "turtle xp");
                require(helper, !turtle.isInLove() && !mate.isInLove(), "turtle still in love");
            }
        } finally {
            level.getGameRules().getRule(GameRules.RULE_DOMOBLOOT).set(loot, level.getServer());
            clear(helper);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void frogAndSnifferEggs(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        try {
            for (boolean cancel : new boolean[] {false, true}) {
                clear(helper);
                Sniffer mother = spawn(helper, EntityType.SNIFFER);
                Sniffer father = spawn(helper, EntityType.SNIFFER);
                mother.setInLove(null);
                father.setInLove(null);
                List<dev.brms.eris.bridge.FertilizeEgg> seen = new ArrayList<>();
                try (Subscription plugin =
                        on(
                                hooks(helper).fertilize(),
                                p -> p.mother().uuid(),
                                mother,
                                seen,
                                p -> p.cancelled(cancel))) {
                    mother.spawnChildFromBreeding(level, father);
                }
                require(helper, seen.size() == 1, "sniffer events " + seen.size());
                long eggs =
                        around(helper, ItemEntity.class).stream()
                                .filter(item -> item.getItem().is(Items.SNIFFER_EGG))
                                .count();
                require(helper, eggs == (cancel ? 0 : 1), "sniffer eggs " + eggs);
                require(helper, !mother.isInLove() && !father.isInLove(), "sniffer love");

                Frog frog = spawn(helper, EntityType.FROG);
                Frog mate = spawn(helper, EntityType.FROG);
                frog.setInLove(null);
                mate.setInLove(null);
                seen.clear();
                try (Subscription plugin =
                        on(
                                hooks(helper).fertilize(),
                                p -> p.mother().uuid(),
                                frog,
                                seen,
                                p -> p.cancelled(cancel))) {
                    frog.spawnChildFromBreeding(level, mate);
                }
                require(helper, seen.size() == 1, "frog events " + seen.size());
                require(
                        helper,
                        frog.getBrain()
                                        .hasMemoryValue(
                                                net.minecraft.world.entity.ai.memory
                                                        .MemoryModuleType.IS_PREGNANT)
                                != cancel,
                        "frog pregnant " + cancel);
            }
        } finally {
            clear(helper);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void villagerChildren(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        try {
            Method breed =
                    VillagerMakeLove.class.getDeclaredMethod(
                            "breed", ServerLevel.class, Villager.class, Villager.class);
            breed.setAccessible(true);
            for (String how : new String[] {"accept", "cancel", "child"}) {
                boolean cancel = !how.equals("accept");
                clear(helper);
                Villager mother = spawn(helper, EntityType.VILLAGER);
                Villager father = spawn(helper, EntityType.VILLAGER);
                List<dev.brms.eris.bridge.EntityBreed> seen = new ArrayList<>();
                try (Subscription plugin =
                        on(
                                hooks(helper).breed(),
                                p -> p.mother().uuid(),
                                mother,
                                seen,
                                p -> {
                                    if (how.equals("child")) {
                                        p.child().remove();
                                    } else {
                                        p.cancelled(cancel);
                                    }
                                })) {
                    breed.invoke(new VillagerMakeLove(), level, mother, father);
                }
                require(helper, seen.size() == 1, "villager events " + seen.size());
                require(helper, seen.get(0).experience() == 0, "villager xp");
                long young =
                        around(helper, Villager.class).stream().filter(Villager::isBaby).count();
                require(helper, young == (cancel ? 0 : 1), "villager young " + young);
                require(helper, (mother.getAge() == 0) == cancel, "age " + mother.getAge());
            }
        } catch (ReflectiveOperationException e) {
            helper.fail(e.toString());
        } finally {
            clear(helper);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void dyeing(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        try {
            for (String how : new String[] {"accept", "cancel", "edit", "remove", "take"}) {
                Sheep sheep = spawn(helper, EntityType.SHEEP);
                sheep.setColor(DyeColor.WHITE);
                Wolf wolf = spawn(helper, EntityType.WOLF);
                wolf.tame(player);
                wolf.setOrderedToSit(false);
                Cat cat = spawn(helper, EntityType.CAT);
                cat.tame(player);
                cat.setOrderedToSit(false);
                for (Mob target : List.of(sheep, wolf, cat)) {
                    String name = target.getType().toShortString() + " " + how;
                    ItemStack dye = hold(player, new ItemStack(Items.BLUE_DYE, 2));
                    List<dev.brms.eris.bridge.EntityDye> seen = new ArrayList<>();
                    InteractionResult result;
                    try (Subscription plugin =
                            on(
                                    hooks(helper).dye(),
                                    p -> p.entity().uuid(),
                                    target,
                                    seen,
                                    p -> {
                                        switch (how) {
                                            case "cancel" -> p.cancelled(true);
                                            case "edit" -> p.color("lime");
                                            case "remove" -> target.discard();
                                            case "take" -> dye.setCount(0);
                                            default -> {}
                                        }
                                    })) {
                        result =
                                target == sheep
                                        ? dye.interactLivingEntity(
                                                player, sheep, InteractionHand.MAIN_HAND)
                                        : target == wolf
                                                ? wolf.mobInteract(
                                                        player, InteractionHand.MAIN_HAND)
                                                : cat.mobInteract(
                                                        player, InteractionHand.MAIN_HAND);
                    }
                    require(helper, seen.size() == 1, name + ": events " + seen.size());
                    require(helper, seen.get(0).color().length() > 0, name + ": colour");
                    boolean dyed = how.equals("accept") || how.equals("edit");
                    DyeColor now =
                            target == sheep
                                    ? sheep.getColor()
                                    : target == wolf ? wolf.getCollarColor() : cat.getCollarColor();
                    DyeColor before = target == sheep ? DyeColor.WHITE : DyeColor.RED;
                    DyeColor wanted =
                            !dyed ? before : how.equals("edit") ? DyeColor.LIME : DyeColor.BLUE;
                    require(helper, now == wanted, name + ": colour " + now);
                    int left = dyed ? 1 : how.equals("take") ? 0 : 2;
                    require(helper, dye.getCount() == left, name + ": dye " + dye.getCount());
                    if (!dyed) {
                        InteractionResult refused =
                                target == sheep ? InteractionResult.PASS : InteractionResult.FAIL;
                        require(helper, result == refused, name + ": " + result);
                        require(helper, resynced(player), name + ": client not told");
                    }
                }
                clear(helper);
            }
        } finally {
            leave(player);
            clear(helper);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void woolAndSitting(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        try {
            Sheep sheep = spawn(helper, EntityType.SHEEP);
            for (boolean cancel : new boolean[] {true, false}) {
                sheep.setSheared(true);
                List<dev.brms.eris.bridge.SheepRegrow> regrown = new ArrayList<>();
                try (Subscription plugin =
                        on(
                                hooks(helper).regrow(),
                                p -> p.sheep().uuid(),
                                sheep,
                                regrown,
                                p -> p.cancelled(cancel))) {
                    sheep.ate();
                }
                require(helper, regrown.size() == 1, "regrow events " + regrown.size());
                require(helper, sheep.isSheared() == cancel, "wool " + cancel);
            }

            Wolf wolf = spawn(helper, EntityType.WOLF);
            Fox fox = spawn(helper, EntityType.FOX);
            Panda panda = spawn(helper, EntityType.PANDA);
            Camel camel = spawn(helper, EntityType.CAMEL);
            List<dev.brms.eris.bridge.EntitySit> seen = new ArrayList<>();
            try (Subscription plugin =
                    hooks(helper)
                            .sit()
                            .subscribe(p -> {
                                UUID id = p.entity().uuid();
                                if (id.equals(wolf.getUUID())
                                        || id.equals(fox.getUUID())
                                        || id.equals(panda.getUUID())
                                        || id.equals(camel.getUUID())) {
                                    seen.add(p);
                                    p.cancelled(true);
                                }
                            })) {
                wolf.setInSittingPose(true);
                fox.setSitting(true);
                panda.sit(true);
                camel.sitDown();
                require(helper, seen.size() == 4, "sit events " + seen.size());
                require(
                        helper,
                        !wolf.isInSittingPose()
                                && !fox.isSitting()
                                && !panda.isSitting()
                                && !camel.isCamelSitting(),
                        "a refused animal sat");
                // A camel that stands already changes nothing and asks nobody.
                camel.standUp();
                camel.standUpInstantly();
                require(helper, seen.size() == 4, "standing camel asked");
                // Loading the saved state asks nobody, in the world or not.
                CompoundTag saved = new CompoundTag();
                wolf.saveWithoutId(saved);
                saved.putBoolean("Sitting", true);
                wolf.load(saved);
                CompoundTag savedFox = new CompoundTag();
                fox.saveWithoutId(savedFox);
                savedFox.putBoolean("Sitting", true);
                fox.load(savedFox);
                Wolf unborn = EntityType.WOLF.create(level);
                unborn.load(saved);
                require(helper, seen.size() == 4, "load asked " + seen.size());
                require(helper, wolf.isInSittingPose() && fox.isSitting(), "load lost the pose");
            }
        } finally {
            clear(helper);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void petDeathMessages(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = player(helper);
        boolean show = level.getGameRules().getBoolean(GameRules.RULE_SHOWDEATHMESSAGES);
        level.getGameRules().getRule(GameRules.RULE_SHOWDEATHMESSAGES).set(true, level.getServer());
        try {
            for (String how : new String[] {"accept", "cancel", "edit"}) {
                Wolf wolf = spawn(helper, EntityType.WOLF);
                wolf.tame(player);
                channel(player).outboundMessages().clear();
                List<dev.brms.eris.bridge.PetDeathMessage> seen = new ArrayList<>();
                try (Subscription plugin =
                        on(
                                hooks(helper).petDeath(),
                                p -> p.pet().uuid(),
                                wolf,
                                seen,
                                p -> {
                                    if (how.equals("cancel")) {
                                        p.cancelled(true);
                                    } else if (how.equals("edit")) {
                                        p.messageJson("{\"text\":\"rex sleeps\"}");
                                    }
                                })) {
                    wolf.kill();
                }
                require(helper, seen.size() == 1, how + ": events " + seen.size());
                List<String> said =
                        channel(player).outboundMessages().stream()
                                .filter(ClientboundSystemChatPacket.class::isInstance)
                                .map(m -> ((ClientboundSystemChatPacket) m).content().getString())
                                .toList();
                if (how.equals("cancel")) {
                    require(helper, said.isEmpty(), how + ": " + said);
                } else if (how.equals("edit")) {
                    require(helper, said.equals(List.of("rex sleeps")), how + ": " + said);
                } else {
                    require(helper, said.size() == 1, how + ": " + said);
                }
            }
        } finally {
            level.getGameRules()
                    .getRule(GameRules.RULE_SHOWDEATHMESSAGES)
                    .set(show, level.getServer());
            leave(player);
            clear(helper);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void beesAreInOnePlaceOnly(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        try {
            for (String how : new String[] {"accept", "cancel", "remove", "break"}) {
                clear(helper);
                helper.setBlock(AT.above(2), Blocks.AIR);
                helper.setBlock(AT.above(2), Blocks.BEEHIVE);
                BeehiveBlockEntity hive =
                        (BeehiveBlockEntity) level.getBlockEntity(helper.absolutePos(AT.above(2)));
                Bee bee = spawn(helper, EntityType.BEE);
                List<dev.brms.eris.bridge.EnterBlock> seen = new ArrayList<>();
                try (Subscription plugin =
                        on(
                                hooks(helper).enterBlock(),
                                p -> p.entity().uuid(),
                                bee,
                                seen,
                                p -> {
                                    switch (how) {
                                        case "cancel" -> p.cancelled(true);
                                        case "remove" -> bee.discard();
                                        case "break" -> helper.setBlock(AT.above(2), Blocks.AIR);
                                        default -> {}
                                    }
                                })) {
                    hive.addOccupant(bee);
                }
                require(helper, seen.size() == 1, how + ": events " + seen.size());
                boolean entered = how.equals("accept");
                require(
                        helper,
                        hive.getOccupantCount() == (entered ? 1 : 0),
                        how + ": in the hive " + hive.getOccupantCount());
                boolean inWorld = !bee.isRemoved();
                require(
                        helper,
                        inWorld == (how.equals("cancel") || how.equals("break")),
                        how + ": in the world " + inWorld);
            }
        } finally {
            helper.setBlock(AT.above(2), Blocks.AIR);
            clear(helper);
        }
        helper.succeed();
    }

    private static int dropped(GameTestHelper helper, net.minecraft.world.item.Item item) {
        return helper
                .getLevel()
                .getEntitiesOfClass(
                        ItemEntity.class,
                        new AABB(helper.absolutePos(AT)).inflate(16),
                        entity -> entity.getItem().is(item))
                .stream()
                .mapToInt(entity -> entity.getItem().getCount())
                .sum();
    }

    /**
     * A handler kicks the player while a cow is fed or a sheep dyed. A kick is no cancel: the use
     * goes on, and what was saved holds exactly one item less.
     */
    private static void kickAt(GameTestHelper helper, boolean dyeing) {
        var players = helper.getLevel().getServer().getPlayerList();
        ServerPlayer player = WearGameTests.mock(helper).player();
        Vec3 at = Vec3.atBottomCenterOf(helper.absolutePos(AT));
        player.moveTo(at.x, at.y, at.z, 0.0F, 0.0F);
        player.getInventory().selected = 0;
        net.minecraft.world.item.Item item = dyeing ? Items.BLUE_DYE : Items.WHEAT;
        ItemStack stack = new ItemStack(item, 3);
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        Animal animal = dyeing ? spawn(helper, EntityType.SHEEP) : spawn(helper, EntityType.COW);
        Runnable kick =
                () ->
                        player.connection.disconnect(
                                net.minecraft.network.chat.Component.literal("by a handler"));
        try (Subscription love =
                        hooks(helper)
                                .love()
                                .subscribe(p -> {
                                    if (p.animal().uuid().equals(animal.getUUID())) {
                                        kick.run();
                                    }
                                });
                Subscription dye =
                        hooks(helper)
                                .dye()
                                .subscribe(p -> {
                                    if (p.entity().uuid().equals(animal.getUUID())) {
                                        kick.run();
                                    }
                                })) {
            if (dyeing) {
                stack.interactLivingEntity(player, animal, InteractionHand.MAIN_HAND);
            } else {
                animal.mobInteract(player, InteractionHand.MAIN_HAND);
            }
        }
        if (dyeing) {
            require(helper, ((Sheep) animal).getColor() == DyeColor.BLUE, "the sheep kept white");
        } else {
            require(helper, animal.isInLove(), "the cow is not in love");
        }
        helper.runAfterDelay(
                10,
                () -> {
                    require(helper, players.getPlayer(player.getUUID()) == null, "still listed");
                    ServerPlayer back =
                            WearGameTests.join(helper, player.getGameProfile()).player();
                    try {
                        int kept = back.getInventory().countItem(item) + dropped(helper, item);
                        require(helper, kept == 2, "saved and dropped " + kept);
                    } finally {
                        players.remove(back);
                        animal.discard();
                    }
                    helper.succeed();
                });
    }

    @GameTest(template = "empty", batch = "eris_animals_kick_love")
    public static void aKickAtAFeedingUsesOneFood(GameTestHelper helper) {
        kickAt(helper, false);
    }

    @GameTest(template = "empty", batch = "eris_animals_kick_dye")
    public static void aKickAtADyeUsesOneDye(GameTestHelper helper) {
        kickAt(helper, true);
    }

    @GameTest(template = "empty", batch = "eris_animals_kill")
    public static void aKillAtAFeedingOrADyeRefusesIt(GameTestHelper helper) {
        for (boolean dyeing : new boolean[] {false, true}) {
            clear(helper);
            ServerPlayer player = player(helper);
            net.minecraft.world.item.Item item = dyeing ? Items.BLUE_DYE : Items.WHEAT;
            int before = dropped(helper, item);
            ItemStack stack = hold(player, new ItemStack(item, 3));
            Animal animal =
                    dyeing ? spawn(helper, EntityType.SHEEP) : spawn(helper, EntityType.COW);
            try (Subscription love =
                            hooks(helper)
                                    .love()
                                    .subscribe(p -> {
                                        if (p.animal().uuid().equals(animal.getUUID())) {
                                            player.kill();
                                        }
                                    });
                    Subscription dye =
                            hooks(helper)
                                    .dye()
                                    .subscribe(p -> {
                                        if (p.entity().uuid().equals(animal.getUUID())) {
                                            player.kill();
                                        }
                                    })) {
                if (dyeing) {
                    stack.interactLivingEntity(player, animal, InteractionHand.MAIN_HAND);
                } else {
                    animal.mobInteract(player, InteractionHand.MAIN_HAND);
                }
            }
            require(helper, player.isDeadOrDying(), "not killed");
            require(
                    helper,
                    dyeing ? ((Sheep) animal).getColor() == DyeColor.WHITE : !animal.isInLove(),
                    "a dead player's use went on " + dyeing);
            int all = player.getInventory().countItem(item) + dropped(helper, item) - before;
            require(helper, all == 3, "items after the death " + all);
            leave(player);
        }
        clear(helper);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void offHandAndCreative(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        try {
            for (boolean creative : new boolean[] {false, true}) {
                for (boolean cancel : new boolean[] {false, true}) {
                    String name = "creative " + creative + " cancel " + cancel;
                    player.setGameMode(creative ? GameType.CREATIVE : GameType.SURVIVAL);
                    player.getInventory().clearContent();
                    int left = cancel || creative ? 3 : 2;

                    Cow cow = spawn(helper, EntityType.COW);
                    ItemStack wheat = new ItemStack(Items.WHEAT, 3);
                    player.setItemInHand(InteractionHand.OFF_HAND, wheat);
                    try (Subscription plugin =
                            hooks(helper)
                                    .love()
                                    .subscribe(p -> {
                                        if (p.animal().uuid().equals(cow.getUUID())) {
                                            p.cancelled(cancel);
                                        }
                                    })) {
                        cow.mobInteract(player, InteractionHand.OFF_HAND);
                    }
                    require(helper, wheat.getCount() == left, name + ": wheat " + wheat.getCount());
                    require(helper, cow.isInLove() != cancel, name + ": love");

                    Sheep sheep = spawn(helper, EntityType.SHEEP);
                    sheep.setColor(DyeColor.WHITE);
                    ItemStack dye = new ItemStack(Items.BLUE_DYE, 3);
                    player.setItemInHand(InteractionHand.OFF_HAND, dye);
                    try (Subscription plugin =
                            hooks(helper)
                                    .dye()
                                    .subscribe(p -> {
                                        if (p.entity().uuid().equals(sheep.getUUID())) {
                                            p.cancelled(cancel);
                                        }
                                    })) {
                        dye.interactLivingEntity(player, sheep, InteractionHand.OFF_HAND);
                    }
                    // The game shrinks the stack here in creative too.
                    int dyeLeft = cancel ? 3 : 2;
                    require(helper, dye.getCount() == dyeLeft, name + ": dye " + dye.getCount());
                    require(
                            helper,
                            sheep.getColor() == (cancel ? DyeColor.WHITE : DyeColor.BLUE),
                            name + ": colour " + sheep.getColor());
                    clear(helper);
                }
            }
        } finally {
            leave(player);
            clear(helper);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aHandlerThatChangesThePlayersWorld(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerLevel nether = level.getServer().getLevel(net.minecraft.world.level.Level.NETHER);
        for (boolean dyeing : new boolean[] {false, true}) {
            ServerPlayer player = player(helper);
            try {
                net.minecraft.world.item.Item item = dyeing ? Items.BLUE_DYE : Items.WHEAT;
                ItemStack stack = hold(player, new ItemStack(item, 3));
                Animal animal =
                        dyeing ? spawn(helper, EntityType.SHEEP) : spawn(helper, EntityType.COW);
                if (dyeing) {
                    ((Sheep) animal).setColor(DyeColor.WHITE);
                }
                Runnable leaveWorld = () -> player.teleportTo(nether, 0.5, 100, 0.5, 0.0F, 0.0F);
                try (Subscription love =
                                hooks(helper)
                                        .love()
                                        .subscribe(p -> {
                                            if (p.animal().uuid().equals(animal.getUUID())) {
                                                leaveWorld.run();
                                            }
                                        });
                        Subscription dye =
                                hooks(helper)
                                        .dye()
                                        .subscribe(p -> {
                                            if (p.entity().uuid().equals(animal.getUUID())) {
                                                leaveWorld.run();
                                            }
                                        })) {
                    if (dyeing) {
                        stack.interactLivingEntity(player, animal, InteractionHand.MAIN_HAND);
                    } else {
                        animal.mobInteract(player, InteractionHand.MAIN_HAND);
                    }
                }
                require(helper, player.serverLevel() == nether, "the player did not move");
                require(helper, animal.level() == level, "the animal moved");
                // As Paper: the use goes on, and one item is used, whatever world holds the rest.
                require(
                        helper,
                        player.getInventory().countItem(item) == 2,
                        dyeing + ": items " + player.getInventory().countItem(item));
                require(
                        helper,
                        dyeing
                                ? ((Sheep) animal).getColor() == DyeColor.BLUE
                                : animal.isInLove(),
                        "the use did not go on " + dyeing);
            } finally {
                leave(player);
                clear(helper);
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aFoxCubsTrust(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        try {
            Fox mother = spawn(helper, EntityType.FOX);
            Fox father = spawn(helper, EntityType.FOX);
            mother.setInLove(player);
            father.setInLove(player);
            List<Integer> trusted = new ArrayList<>();
            try (Subscription plugin =
                    hooks(helper)
                            .breed()
                            .subscribe(p -> {
                                if (p.mother().uuid().equals(mother.getUUID())) {
                                    Entity cub = ((McEntity) p.child()).handle();
                                    trusted.add(trusts(cub, player.getUUID()));
                                }
                            })) {
                breedByGoal(mother);
            }
            require(helper, trusted.equals(List.of(1)), "trust at the event: " + trusted);
            List<Fox> cubs = around(helper, Fox.class).stream().filter(Fox::isBaby).toList();
            require(helper, cubs.size() == 1, "cubs " + cubs.size());
            // The game's own grant is not made a second time, so a handler's removal stays.
            require(
                    helper,
                    trusts(cubs.get(0), player.getUUID()) == 1,
                    "trust afterwards " + trusts(cubs.get(0), player.getUUID()));
        } finally {
            leave(player);
            clear(helper);
        }
        helper.succeed();
    }

    /** How many of the fox's two trust slots name {@code player}. */
    private static int trusts(Entity fox, UUID player) {
        CompoundTag saved = new CompoundTag();
        fox.saveWithoutId(saved);
        int count = 0;
        for (net.minecraft.nbt.Tag tag : saved.getList("Trusted", 11)) {
            if (net.minecraft.nbt.NbtUtils.loadUUID(tag).equals(player)) {
                count++;
            }
        }
        return count;
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedSpawnAfterAnAcceptedBirth(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        boolean loot = level.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT);
        level.getGameRules().getRule(GameRules.RULE_DOMOBLOOT).set(true, level.getServer());
        try {
            clear(helper);
            Cow mother = spawn(helper, EntityType.COW);
            Cow father = spawn(helper, EntityType.COW);
            mother.setInLove(null);
            father.setInLove(null);
            List<dev.brms.eris.bridge.EntityBreed> seen = new ArrayList<>();
            List<dev.brms.eris.bridge.EntitySpawn> refused = new ArrayList<>();
            Consumer<dev.brms.eris.bridge.EntitySpawn> protection =
                    spawn -> {
                        if (!seen.isEmpty()
                                && spawn.entity().uuid().equals(seen.get(0).child().uuid())) {
                            refused.add(spawn);
                            spawn.cancelled(true);
                        }
                    };
            try (Subscription births =
                            on(
                                    hooks(helper).breed(),
                                    p -> p.mother().uuid(),
                                    mother,
                                    seen,
                                    p -> {});
                    Subscription spawns =
                            PluginService.bridge()
                                    .entityHooks()
                                    .spawn()
                                    .subscribe(protection, () -> true)) {
                mother.spawnChildFromBreeding(level, father);
            }
            require(helper, seen.size() == 1 && refused.size() == 1, "one birth, one refusal");
            require(
                    helper,
                    around(helper, Cow.class).stream().noneMatch(Cow::isBaby),
                    "the refused child is there");
            require(helper, mother.getAge() == 6000 && !mother.isInLove(), "as on Paper");
            require(helper, orbValue(helper) > 0, "no experience");
        } finally {
            level.getGameRules().getRule(GameRules.RULE_DOMOBLOOT).set(loot, level.getServer());
            clear(helper);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aFullHiveAndBeesWithSomethingToLose(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = player(helper);
        BlockPos above = AT.above(2);
        try {
            helper.setBlock(above, Blocks.BEEHIVE);
            BeehiveBlockEntity full =
                    (BeehiveBlockEntity) level.getBlockEntity(helper.absolutePos(above));
            for (int i = 0; i < 3; i++) {
                full.addOccupant(spawn(helper, EntityType.BEE));
            }
            Bee fourth = spawn(helper, EntityType.BEE);
            List<dev.brms.eris.bridge.EnterBlock> seen = new ArrayList<>();
            try (Subscription plugin =
                    on(
                            hooks(helper).enterBlock(),
                            p -> p.entity().uuid(),
                            fourth,
                            seen,
                            p -> {})) {
                full.addOccupant(fourth);
            }
            require(helper, seen.isEmpty(), "a full hive asked");
            require(helper, !fourth.isRemoved() && full.getOccupantCount() == 3, "full hive");

            for (String what : new String[] {"named", "leashed", "nectar"}) {
                // The leads the game drops without a plugin are the measure.
                int[] leads = new int[3];
                int answer = 0;
                for (String how : new String[] {"none", "accept", "cancel"}) {
                    clear(helper);
                    helper.setBlock(above, Blocks.AIR);
                    helper.setBlock(above, Blocks.BEEHIVE);
                    BeehiveBlockEntity hive =
                            (BeehiveBlockEntity) level.getBlockEntity(helper.absolutePos(above));
                    Bee bee = spawn(helper, EntityType.BEE);
                    if (what.equals("named")) {
                        bee.setCustomName(net.minecraft.network.chat.Component.literal("Maya"));
                    } else if (what.equals("leashed")) {
                        bee.setLeashedTo(player, true);
                    } else {
                        CompoundTag saved = new CompoundTag();
                        bee.saveWithoutId(saved);
                        saved.putBoolean("HasNectar", true);
                        bee.load(saved);
                    }
                    int before = dropped(helper, Items.LEAD);
                    if (how.equals("none")) {
                        hive.addOccupant(bee);
                    } else {
                        try (Subscription plugin =
                                hooks(helper)
                                        .enterBlock()
                                        .subscribe(p -> {
                                            if (p.entity().uuid().equals(bee.getUUID())) {
                                                p.cancelled(how.equals("cancel"));
                                            }
                                        })) {
                            hive.addOccupant(bee);
                        }
                    }
                    leads[answer++] = dropped(helper, Items.LEAD) - before;
                    String name = what + " " + how;
                    boolean stays = how.equals("cancel");
                    require(helper, bee.isRemoved() != stays, name + ": in the world");
                    require(
                            helper,
                            hive.getOccupantCount() == (stays ? 0 : 1),
                            name + ": in the hive");
                    if (what.equals("named")) {
                        String kept =
                                stays
                                        ? bee.getCustomName().getString()
                                        : hive.saveWithoutMetadata(level.registryAccess())
                                                .toString();
                        require(helper, kept.contains("Maya"), name + ": name " + kept);
                    } else if (what.equals("leashed") && stays) {
                        require(helper, bee.getLeashHolder() == player, name + ": unleashed");
                    } else if (what.equals("nectar") && stays) {
                        require(helper, bee.hasNectar(), name + ": nectar gone");
                    }
                }
                require(helper, leads[1] == leads[0], what + ": leads " + leads[1]);
                require(helper, leads[2] == 0, what + ": a refusal dropped a lead");
            }
        } finally {
            leave(player);
            helper.setBlock(above, Blocks.AIR);
            clear(helper);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void noListenerNoHandler(GameTestHelper helper) {
        AnimalHooks hooks = hooks(helper);
        try (Subscription love = hooks.love().subscribe(p -> {})) {
            require(helper, AnimalMixinSupport.love() != null, "love not switched on");
            require(helper, AnimalMixinSupport.breed() == null, "breed on without a listener");
        }
        require(
                helper,
                AnimalMixinSupport.love() == null
                        && AnimalMixinSupport.breed() == null
                        && AnimalMixinSupport.fertilize() == null
                        && AnimalMixinSupport.dye() == null
                        && AnimalMixinSupport.regrow() == null
                        && AnimalMixinSupport.sit() == null
                        && AnimalMixinSupport.petDeath() == null
                        && AnimalMixinSupport.enterBlock() == null,
                "a switch stayed on");
        helper.succeed();
    }
}
