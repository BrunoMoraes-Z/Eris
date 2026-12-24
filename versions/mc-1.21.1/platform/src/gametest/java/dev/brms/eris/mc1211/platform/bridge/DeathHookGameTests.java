// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.DeathDrops;
import dev.brms.eris.bridge.EntityDeath;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.monster.ZombieVillager;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The death event and its drops (ADR-044 section 4). Every test names its stacks, and counts the
 * items in the world before and after: none may be lost or appear twice. A "mob" is a baby pig,
 * which has no loot of its own, so its drops are what the test's "mod" adds.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class DeathHookGameTests {

    private static final String BATCH = "eris_death";

    private DeathHookGameTests() {}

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

    private static Vec3 spot(GameTestHelper helper) {
        return Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(2, 3, 2)));
    }

    private static ItemStack named(String name, Item item, int count) {
        ItemStack stack = new ItemStack(item, count);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        return stack;
    }

    private static ItemSnapshot snapshot(GameTestHelper helper, String name, Item item, int count) {
        return bridge(helper).itemCodec().snapshot(named(name, item, count));
    }

    /** The item entities around the spot whose stack name starts with {@code tag}. */
    private static List<ItemEntity> lying(GameTestHelper helper, String tag) {
        return helper
                .getLevel()
                .getEntitiesOfClass(
                        ItemEntity.class, new AABB(spot(helper), spot(helper)).inflate(2))
                .stream()
                .filter(e -> e.getItem().getHoverName().getString().startsWith(tag))
                .toList();
    }

    /** "name x count" of every stack around the spot, sorted: the whole state in one string. */
    private static List<String> ground(GameTestHelper helper, String tag) {
        return lying(helper, tag).stream()
                .map(e -> e.getItem().getHoverName().getString() + " x" + e.getItem().getCount())
                .sorted()
                .toList();
    }

    private static void sweep(GameTestHelper helper, String tag) {
        lying(helper, tag).forEach(ItemEntity::discard);
    }

    private static ServerPlayer player(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-d-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        Vec3 at = spot(helper);
        player.moveTo(at.x, at.y, at.z);
        return player;
    }

    private static void leave(ServerPlayer player) {
        player.server.getPlayerList().remove(player);
    }

    private static Pig mob(GameTestHelper helper) {
        Pig pig = EntityType.PIG.create(helper.getLevel());
        pig.setBaby(true);
        pig.moveTo(spot(helper));
        helper.getLevel().addFreshEntity(pig);
        return pig;
    }

    private static ItemEntity drop(LivingEntity of, ItemStack stack) {
        return new ItemEntity(of.level(), of.getX(), of.getY(), of.getZ(), stack, 0, 0, 0);
    }

    /** A mod's {@code LivingDropsEvent} listener for one entity, while open. */
    private static AutoCloseable mod(LivingEntity of, Consumer<LivingDropsEvent> act) {
        Consumer<LivingDropsEvent> listener =
                event -> {
                    if (event.getEntity() == of) {
                        act.accept(event);
                    }
                };
        NeoForge.EVENT_BUS.addListener(
                EventPriority.NORMAL, false, LivingDropsEvent.class, listener);
        return () -> NeoForge.EVENT_BUS.unregister(listener);
    }

    private static AutoCloseable adds(LivingEntity of, ItemStack... stacks) {
        return mod(
                of,
                event -> {
                    for (ItemStack stack : stacks) {
                        event.getDrops().add(drop(of, stack.copy()));
                    }
                });
    }

    private static Subscription deaths(
            GameTestHelper helper, LivingEntity of, Consumer<EntityDeath> act) {
        UUID id = of.getUUID();
        return bridge(helper)
                .entityHooks()
                .death()
                .subscribe(event -> {
                    if (event.entity().uuid().equals(id)) {
                        act.accept(event);
                    }
                });
    }

    /** The index of the drop whose stack is named {@code name}, or a failure. */
    private static int index(DeathDrops drops, String name) {
        for (int i = 0; i < drops.size(); i++) {
            Object handle = drops.original(i).origin().nativeHandle();
            if (((ItemStack) handle).getHoverName().getString().equals(name)) {
                return i;
            }
        }
        throw new AssertionError("no drop named " + name);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void livingDropsMixinIsApplied(GameTestHelper helper) {
        require(helper, MixinAudit.isApplied("LivingDropsMixin"), "LivingDropsMixin");
        helper.succeed();
    }

    // --- the list ----------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void playerWith41StacksListsAndDropsEveryOne(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        List<String> expected = new ArrayList<>();
        require(helper, player.getInventory().getContainerSize() == 41, "inventory size");
        for (int i = 0; i < 41; i++) {
            player.getInventory().setItem(i, named("p41-" + i, Items.STONE, i + 1));
            expected.add("p41-" + i + " x" + (i + 1));
        }
        expected.sort(null);
        List<String> listed = new ArrayList<>();
        List<EntityDeath> seen = new ArrayList<>();
        try (var subscription =
                deaths(
                        helper,
                        player,
                        event -> {
                            seen.add(event);
                            for (int i = 0; i < event.drops().size(); i++) {
                                ItemStack stack =
                                        (ItemStack)
                                                event.drops().original(i).origin().nativeHandle();
                                listed.add(
                                        stack.getHoverName().getString() + " x" + stack.getCount());
                            }
                        })) {
            player.kill();
        }
        listed.sort(null);
        require(helper, seen.size() == 1, "events " + seen.size());
        require(helper, !seen.get(0).keepsInventory(), "keepsInventory");
        require(helper, listed.equals(expected), "listed " + listed);
        require(
                helper,
                ground(helper, "p41-").equals(expected),
                "ground " + ground(helper, "p41-"));
        sweep(helper, "p41-");
        leave(player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void hundredDropsCanAllBeEdited(GameTestHelper helper) throws Exception {
        Pig pig = mob(helper);
        ItemStack[] stacks = new ItemStack[100];
        for (int i = 0; i < 100; i++) {
            stacks[i] = named("h-" + i, Items.STONE, 1);
        }
        List<Integer> sizes = new ArrayList<>();
        try (var mod = adds(pig, stacks);
                var subscription =
                        deaths(
                                helper,
                                pig,
                                event -> {
                                    DeathDrops drops = event.drops();
                                    sizes.add(drops.size());
                                    drops.remove(index(drops, "h-0"));
                                    drops.remove(index(drops, "h-99"));
                                    drops.replace(
                                            index(drops, "h-80"),
                                            snapshot(helper, "h-new", Items.GOLD_INGOT, 5));
                                    drops.add(snapshot(helper, "h-add", Items.EMERALD, 2));
                                })) {
            pig.kill();
        }
        require(helper, sizes.equals(List.of(100)), "sizes " + sizes);
        List<String> expected = new ArrayList<>();
        for (int i = 1; i < 99; i++) {
            if (i != 80) {
                expected.add("h-" + i + " x1");
            }
        }
        expected.add("h-new x5");
        expected.add("h-add x2");
        expected.sort(null);
        require(helper, ground(helper, "h-").equals(expected), "ground " + ground(helper, "h-"));
        sweep(helper, "h-");
        helper.succeed();
    }

    /** The same three edits for a player's inventory and for a mob's drops. */
    @GameTest(template = "empty", batch = BATCH)
    public static void removeReplaceAndAddForPlayerAndMob(GameTestHelper helper) throws Exception {
        ServerPlayer player = player(helper);
        Pig pig = mob(helper);
        ItemStack[] stacks = {
            named("e-a", Items.STONE, 3), named("e-b", Items.DIRT, 4), named("e-c", Items.SAND, 5)
        };
        for (int i = 0; i < stacks.length; i++) {
            player.getInventory().setItem(i, stacks[i].copy());
        }
        List<String> expected =
                List.of("e-add x2", "e-c x5", "e-new x7").stream().sorted().toList();
        for (LivingEntity victim : new LivingEntity[] {player, pig}) {
            int[] events = {0};
            try (var mod = victim == pig ? adds(pig, stacks) : (AutoCloseable) () -> {};
                    var subscription =
                            deaths(
                                    helper,
                                    victim,
                                    event -> {
                                        events[0]++;
                                        DeathDrops drops = event.drops();
                                        drops.remove(index(drops, "e-a"));
                                        drops.replace(
                                                index(drops, "e-b"),
                                                snapshot(helper, "e-new", Items.GOLD_INGOT, 7));
                                        drops.add(snapshot(helper, "e-add", Items.EMERALD, 2));
                                    })) {
                victim.kill();
            }
            require(helper, events[0] == 1, "events " + events[0]);
            require(
                    helper,
                    ground(helper, "e-").equals(expected),
                    victim.getType() + " ground " + ground(helper, "e-"));
            sweep(helper, "e-");
        }
        require(helper, player.getInventory().isEmpty(), "the inventory kept something");
        leave(player);
        helper.succeed();
    }

    /** Without an edit the very entities the game made are added, each once. */
    @GameTest(template = "empty", batch = BATCH)
    public static void uneditedDropsAreTheGamesOwnEntities(GameTestHelper helper) throws Exception {
        Pig pig = mob(helper);
        List<ItemEntity> made = new ArrayList<>();
        try (var mod =
                        mod(
                                pig,
                                event -> {
                                    made.add(drop(pig, named("u-a", Items.STONE, 3)));
                                    made.add(drop(pig, named("u-b", Items.DIRT, 4)));
                                    event.getDrops().addAll(made);
                                });
                var subscription = deaths(helper, pig, event -> event.drops().original(0))) {
            pig.kill();
        }
        List<ItemEntity> found = lying(helper, "u-");
        require(
                helper,
                found.size() == 2 && found.containsAll(made),
                "not the game's entities: " + found);
        sweep(helper, "u-");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void modCancelsEmptiesOrExtendsTheDrops(GameTestHelper helper) throws Exception {
        record Case(
                String name,
                Consumer<LivingDropsEvent> act,
                List<Integer> sizes,
                List<String> ground) {}
        List<Case> cases =
                List.of(
                        new Case(
                                "cancelled",
                                event -> event.setCanceled(true),
                                List.of(0),
                                List.of("m-add x2")),
                        new Case(
                                "emptied",
                                event -> event.getDrops().clear(),
                                List.of(0),
                                List.of("m-add x2")),
                        new Case(
                                "extended",
                                event ->
                                        event.getDrops()
                                                .add(
                                                        drop(
                                                                event.getEntity(),
                                                                named("m-more", Items.DIRT, 4))),
                                List.of(2),
                                List.of("m-add x2", "m-more x4", "m-own x3")));
        for (Case each : cases) {
            Pig pig = mob(helper);
            List<Integer> sizes = new ArrayList<>();
            // The first listener gives the pig its drop, the second is the mod under test.
            try (var own = adds(pig, named("m-own", Items.STONE, 3));
                    var mod = mod(pig, each.act());
                    var subscription =
                            deaths(
                                    helper,
                                    pig,
                                    event -> {
                                        sizes.add(event.drops().size());
                                        event.drops()
                                                .add(snapshot(helper, "m-add", Items.EMERALD, 2));
                                    })) {
                pig.kill();
            }
            require(helper, sizes.equals(each.sizes()), each.name() + " sizes " + sizes);
            require(
                    helper,
                    ground(helper, "m-").equals(each.ground()),
                    each.name() + " ground " + ground(helper, "m-"));
            sweep(helper, "m-");
        }
        helper.succeed();
    }

    /** An edit that cannot be built applies nothing: no half of the edits, nothing lost. */
    @GameTest(template = "empty", batch = BATCH)
    public static void anUnbuildableStackLeavesTheDropsAlone(GameTestHelper helper)
            throws Exception {
        Pig pig = mob(helper);
        try (var mod = adds(pig, named("x-a", Items.STONE, 3), named("x-b", Items.DIRT, 4));
                var subscription =
                        deaths(
                                helper,
                                pig,
                                event -> {
                                    event.drops().remove(0);
                                    event.drops()
                                            .replace(
                                                    1,
                                                    snapshot(helper, "x-new", Items.GOLD_INGOT, 7));
                                    event.drops().add(ItemSnapshot.of("erisnot:anitem", 1));
                                })) {
            pig.kill();
        }
        require(
                helper,
                ground(helper, "x-").equals(List.of("x-a x3", "x-b x4")),
                "ground " + ground(helper, "x-"));
        sweep(helper, "x-");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aThrowingListenerLosesNothing(GameTestHelper helper) throws Exception {
        Pig pig = mob(helper);
        try (var mod = adds(pig, named("t-a", Items.STONE, 3));
                var subscription =
                        deaths(
                                helper,
                                pig,
                                event -> {
                                    throw new IllegalStateException("eris-test listener failed");
                                })) {
            pig.kill();
        }
        require(
                helper,
                ground(helper, "t-").equals(List.of("t-a x3")),
                "ground " + ground(helper, "t-"));
        sweep(helper, "t-");
        helper.succeed();
    }

    /** A mod's item entity that counts who reads its stack. */
    private static final class CountingItem extends ItemEntity {
        int reads;

        CountingItem(LivingEntity of, ItemStack stack) {
            super(of.level(), of.getX(), of.getY(), of.getZ(), stack, 0, 0, 0);
        }

        @Override
        public ItemStack getItem() {
            reads++;
            return super.getItem();
        }
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aStackIsCopiedOnlyWhenItIsRead(GameTestHelper helper) throws Exception {
        Pig pig = mob(helper);
        CountingItem[] counting = new CountingItem[1];
        List<Integer> reads = new ArrayList<>();
        try (var mod =
                        mod(
                                pig,
                                event -> {
                                    counting[0] =
                                            new CountingItem(pig, named("c-a", Items.STONE, 3));
                                    counting[0].reads = 0;
                                    event.getDrops().add(counting[0]);
                                });
                var subscription =
                        deaths(
                                helper,
                                pig,
                                event -> {
                                    reads.add(counting[0].reads);
                                    event.drops().original(0);
                                    event.drops().original(0);
                                    reads.add(counting[0].reads);
                                })) {
            pig.kill();
        }
        require(helper, reads.equals(List.of(0, 1)), "reads " + reads);
        sweep(helper, "c-");
        helper.succeed();
    }

    // --- one event for each death ------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void aKillInsideAListenerGetsItsOwnEvent(GameTestHelper helper) throws Exception {
        Pig first = mob(helper);
        Pig second = mob(helper);
        List<String> order = new ArrayList<>();
        try (var modFirst = adds(first, named("n-a", Items.STONE, 3));
                var modSecond = adds(second, named("n-b", Items.DIRT, 4));
                var inner =
                        deaths(
                                helper,
                                second,
                                event -> {
                                    order.add("second " + event.drops().size());
                                    event.drops()
                                            .add(snapshot(helper, "n-second", Items.EMERALD, 1));
                                });
                var outer =
                        deaths(
                                helper,
                                first,
                                event -> {
                                    order.add("first " + event.drops().size());
                                    second.kill();
                                    event.drops()
                                            .add(snapshot(helper, "n-first", Items.GOLD_INGOT, 1));
                                })) {
            first.kill();
        }
        require(helper, order.equals(List.of("first 1", "second 1")), "order " + order);
        require(
                helper,
                ground(helper, "n-")
                        .equals(List.of("n-a x3", "n-b x4", "n-first x1", "n-second x1")),
                "ground " + ground(helper, "n-"));
        sweep(helper, "n-");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aDeadEntityHitAgainGivesNoSecondEvent(GameTestHelper helper) {
        Pig pig = mob(helper);
        List<EntityDeath> seen = new ArrayList<>();
        var subscription = deaths(helper, pig, seen::add);
        pig.kill();
        pig.hurt(pig.damageSources().generic(), 100);
        pig.die(pig.damageSources().generic());
        helper.runAfterDelay(
                3,
                () -> {
                    subscription.close();
                    require(helper, seen.size() == 1, "events " + seen.size());
                    helper.succeed();
                });
    }

    /** A villager that a zombie turns: the game drops nothing, additions still arrive once. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aVillagerThatBecomesAZombieFiresAtTheEndOfTheTick(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Villager villager = EntityType.VILLAGER.create(level);
        villager.moveTo(spot(helper));
        villager.setNoAi(true);
        level.addFreshEntity(villager);
        Zombie zombie = EntityType.ZOMBIE.create(level);
        zombie.moveTo(spot(helper));
        zombie.setNoAi(true);
        List<String> seen = new ArrayList<>();
        var subscription =
                deaths(
                        helper,
                        villager,
                        event -> {
                            var at = event.entity().location();
                            seen.add(
                                    event.drops().size()
                                            + " "
                                            + event.entity().typeKey()
                                            + " "
                                            + event.entity().worldKey()
                                            + " "
                                            + (Math.abs(at.x() - spot(helper).x) < 1)
                                            + " "
                                            + event.killer().map(k -> k.typeKey()).orElse("none"));
                            event.drops().add(snapshot(helper, "v-add", Items.EMERALD, 2));
                        });
        Difficulty difficulty = level.getDifficulty();
        level.getServer().setDifficulty(Difficulty.HARD, true);
        try {
            villager.hurt(level.damageSources().mobAttack(zombie), 1000);
        } finally {
            level.getServer().setDifficulty(difficulty, true);
        }
        require(helper, villager.isRemoved(), "the villager did not turn");
        require(helper, seen.isEmpty(), "fired before the end of the tick: " + seen);
        helper.runAfterDelay(
                2,
                () -> {
                    subscription.close();
                    require(
                            helper,
                            seen.equals(
                                    List.of(
                                            "0 minecraft:villager minecraft:overworld true"
                                                    + " minecraft:zombie")),
                            "seen " + seen);
                    require(
                            helper,
                            ground(helper, "v-").equals(List.of("v-add x2")),
                            "ground " + ground(helper, "v-"));
                    sweep(helper, "v-");
                    level.getEntitiesOfClass(
                                    ZombieVillager.class,
                                    new AABB(spot(helper), spot(helper)).inflate(2))
                            .forEach(ZombieVillager::discard);
                    helper.succeed();
                });
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aSpectatorGetsOneEventWithoutDrops(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        player.getInventory().setItem(0, named("s-a", Items.STONE, 3));
        player.setGameMode(GameType.SPECTATOR);
        List<EntityDeath> seen = new ArrayList<>();
        var subscription =
                deaths(
                        helper,
                        player,
                        event -> {
                            seen.add(event);
                            require(
                                    helper,
                                    event.drops().size() == 0,
                                    "drops " + event.drops().size());
                        });
        player.die(player.damageSources().generic());
        helper.runAfterDelay(
                2,
                () -> {
                    subscription.close();
                    require(helper, seen.size() == 1, "events " + seen.size());
                    require(helper, seen.get(0).keepsInventory(), "keepsInventory");
                    leave(player);
                    helper.succeed();
                });
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theKeepInventoryRuleIsReported(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        player.getInventory().setItem(0, named("k-a", Items.STONE, 3));
        Pig pig = mob(helper);
        List<String> seen = new ArrayList<>();
        GameRules.BooleanValue rule =
                helper.getLevel().getGameRules().getRule(GameRules.RULE_KEEPINVENTORY);
        boolean before = rule.get();
        rule.set(true, helper.getLevel().getServer());
        try (var mine =
                        deaths(
                                helper,
                                player,
                                event ->
                                        seen.add(
                                                "player "
                                                        + event.keepsInventory()
                                                        + " "
                                                        + event.drops().size()));
                var other =
                        deaths(
                                helper,
                                pig,
                                event ->
                                        seen.add(
                                                "pig "
                                                        + event.keepsInventory()
                                                        + " "
                                                        + event.drops().size()))) {
            player.kill();
            pig.kill();
        } finally {
            rule.set(before, helper.getLevel().getServer());
        }
        require(helper, seen.equals(List.of("player true 0", "pig false 0")), "seen " + seen);
        require(helper, player.getInventory().getItem(0).getCount() == 3, "inventory lost");
        leave(player);
        helper.succeed();
    }

    /** A listener that runs after the bridge's may still cancel: then nobody died. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aDeathCancelledAfterTheRecordFiresNothing(GameTestHelper helper) {
        Pig pig = mob(helper);
        List<EntityDeath> seen = new ArrayList<>();
        var subscription = deaths(helper, pig, seen::add);
        Consumer<LivingDeathEvent> late =
                event -> {
                    if (event.getEntity() == pig) {
                        event.setCanceled(true);
                    }
                };
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, LivingDeathEvent.class, late);
        try {
            pig.die(pig.damageSources().generic());
        } finally {
            NeoForge.EVENT_BUS.unregister(late);
        }
        helper.runAfterDelay(
                2,
                () -> {
                    subscription.close();
                    require(helper, seen.isEmpty(), "events " + seen.size());
                    require(helper, pig.isAlive(), "the pig died");
                    pig.discard();
                    helper.succeed();
                });
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aDeathOffTheServerThreadFiresLaterWithoutDrops(GameTestHelper helper) {
        Pig pig = mob(helper);
        List<Integer> sizes = new ArrayList<>();
        var subscription = deaths(helper, pig, event -> sizes.add(event.drops().size()));
        Thread thread =
                new Thread(() ->
                        NeoForge.EVENT_BUS.post(
                                new LivingDeathEvent(pig, pig.damageSources().generic())));
        thread.start();
        try {
            thread.join();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
        helper.runAfterDelay(
                2,
                () -> {
                    subscription.close();
                    require(helper, sizes.equals(List.of(0)), "events " + sizes);
                    pig.discard();
                    helper.succeed();
                });
    }
}
