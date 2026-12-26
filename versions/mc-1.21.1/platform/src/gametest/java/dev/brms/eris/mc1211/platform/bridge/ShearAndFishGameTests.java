// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.EntityShear;
import dev.brms.eris.bridge.FishingHookBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.PlayerFish;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.ShearFishMixinSupport;
import io.netty.channel.embedded.EmbeddedChannel;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.ShearsDispenseItemBehavior;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.MushroomCow;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.living.LivingConversionEvent;
import net.neoforged.neoforge.event.entity.player.ItemFishedEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The shearing and fishing hooks of ADR-043 (sections 6 and 7). */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class ShearAndFishGameTests {

    private static final String BATCH = "eris_shear";

    private ShearAndFishGameTests() {}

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
        final List<EntityShear> shears = new ArrayList<>();
        final List<PlayerFish> fish = new ArrayList<>();
        Consumer<EntityShear> onShear = e -> {};
        Consumer<PlayerFish> onFish = e -> {};
        private final List<Subscription> subscriptions = new ArrayList<>();

        Seen(ErisGameBridge bridge) {
            subscriptions.add(
                    bridge.entityHooks()
                            .shear()
                            .subscribe(e -> {
                                shears.add(e);
                                onShear.accept(e);
                            }));
            subscriptions.add(
                    bridge.hooks()
                            .fish()
                            .subscribe(e -> {
                                fish.add(e);
                                onFish.accept(e);
                            }));
        }

        List<PlayerFish.State> states() {
            return fish.stream().map(PlayerFish::state).toList();
        }

        void forget() {
            shears.clear();
            fish.clear();
            onShear = e -> {};
            onFish = e -> {};
        }

        @Override
        public void close() {
            subscriptions.forEach(Subscription::close);
        }
    }

    private static ServerPlayer mock(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-f-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        net.neoforged.neoforge.network.registration.NetworkRegistry.configureMockConnection(
                connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
        player.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        return player;
    }

    private static void remove(GameTestHelper helper, ServerPlayer player) {
        player.getInventory().clearContent();
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    private static <T extends Mob> T spawn(GameTestHelper helper, EntityType<T> type, BlockPos at) {
        ServerLevel level = helper.getLevel();
        T entity = type.create(level);
        BlockPos pos = helper.absolutePos(at);
        entity.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        entity.setNoAi(true);
        level.addFreshEntity(entity);
        return entity;
    }

    private static AABB area(GameTestHelper helper) {
        return new AABB(helper.absolutePos(new BlockPos(2, 2, 2))).inflate(8);
    }

    /** Counts the items around and takes them away. */
    private static int take(GameTestHelper helper, net.minecraft.world.item.Item item) {
        int count = 0;
        for (ItemEntity entity :
                helper.getLevel().getEntitiesOfClass(ItemEntity.class, area(helper))) {
            if (entity.isAlive() && entity.getItem().is(item)) {
                count += entity.getItem().getCount();
                entity.discard();
            }
        }
        return count;
    }

    private static List<ItemEntity> takeAll(GameTestHelper helper) {
        List<ItemEntity> found =
                helper.getLevel().getEntitiesOfClass(ItemEntity.class, area(helper));
        found.forEach(Entity::discard);
        return found;
    }

    private static int orbs(GameTestHelper helper) {
        List<ExperienceOrb> found =
                helper.getLevel().getEntitiesOfClass(ExperienceOrb.class, area(helper).inflate(4));
        found.forEach(Entity::discard);
        return found.size();
    }

    private static boolean shear(ServerPlayer player, Mob entity, InteractionHand hand) {
        ItemStack shears = player.getItemInHand(hand);
        return shears.getItem().interactLivingEntity(shears, player, entity, hand).consumesAction();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void shearAndFishMixinsApplied(GameTestHelper helper) {
        try {
            Class.forName(
                    "net.minecraft.core.dispenser.ShearsDispenseItemBehavior",
                    true,
                    ShearAndFishGameTests.class.getClassLoader());
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(e);
        }
        for (String mixin :
                List.of(
                        "ShearsItemMixin",
                        "ShearsDispenseItemBehaviorMixin",
                        "FishingRodItemMixin",
                        "FishingHookMixin")) {
            require(helper, MixinAudit.isApplied(mixin), mixin + " was not applied");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void eachShearAndFishSiteIsSwitchedOnOnlyByItsOwnListeners(
            GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        require(helper, ShearFishMixinSupport.shears() == null, "shears on");
        require(helper, ShearFishMixinSupport.fishing() == null, "fishing on");
        try (Subscription s = bridge.entityHooks().shear().subscribe(e -> {})) {
            require(helper, ShearFishMixinSupport.shears() != null, "shears off");
            require(helper, ShearFishMixinSupport.fishing() == null, "fishing on by shear");
        }
        try (Subscription s = bridge.hooks().fish().subscribe(e -> {})) {
            require(helper, ShearFishMixinSupport.shears() == null, "shears on by fish");
            require(helper, ShearFishMixinSupport.fishing() != null, "fishing off");
        }
        require(helper, ShearFishMixinSupport.shears() == null, "shears stay on");
        require(helper, ShearFishMixinSupport.fishing() == null, "fishing stays on");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void shearingByHandAllowsRefusesAndSetsDrops(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mock(helper);
        takeAll(helper);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.SHEARS));
        List<Entity> spawned = new ArrayList<>();
        try (Seen seen = new Seen(bridge)) {
            Sheep sheep = spawn(helper, EntityType.SHEEP, new BlockPos(2, 2, 2));
            spawned.add(sheep);
            seen.onShear = e -> e.cancelled(true);
            require(
                    helper,
                    !shear(player, sheep, InteractionHand.MAIN_HAND),
                    "refused answers pass");
            require(helper, !sheep.isSheared(), "refused sheep was sheared");
            require(helper, player.getMainHandItem().getDamageValue() == 0, "refused wore shears");
            require(helper, take(helper, Items.WHITE_WOOL) == 0, "refused dropped wool");

            seen.forget();
            require(helper, shear(player, sheep, InteractionHand.MAIN_HAND), "allowed");
            require(helper, sheep.isSheared(), "not sheared");
            require(helper, player.getMainHandItem().getDamageValue() == 1, "wear");
            int wool = take(helper, Items.WHITE_WOOL);
            require(helper, wool >= 1 && wool <= 3, "game's own drops: " + wool);

            seen.forget();
            sheep.setSheared(false);
            seen.onShear = e -> e.drops(List.of(ItemSnapshot.of("minecraft:stick", 3)));
            require(helper, shear(player, sheep, InteractionHand.MAIN_HAND), "set drops");
            require(helper, take(helper, Items.STICK) == 3, "set drops fall");
            require(helper, take(helper, Items.WHITE_WOOL) == 0, "game's drops fell too");

            seen.forget();
            sheep.setSheared(false);
            seen.onShear = e -> e.drops(List.of());
            shear(player, sheep, InteractionHand.MAIN_HAND);
            require(helper, takeAll(helper).isEmpty(), "empty list drops nothing");

            // The forecast is only read when asked, and does not shear.
            seen.forget();
            sheep.setSheared(false);
            seen.onShear =
                    e -> {
                        require(helper, !e.drops().isEmpty(), "forecast");
                        require(helper, !sheep.isSheared(), "forecast sheared");
                        e.cancelled(true);
                    };
            shear(player, sheep, InteractionHand.MAIN_HAND);
            require(helper, takeAll(helper).isEmpty(), "forecast dropped");

            seen.forget();
            ServerPlayer fake =
                    FakePlayerFactory.get(
                            helper.getLevel(), new GameProfile(UUID.randomUUID(), "eris-f-fake"));
            fake.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.SHEARS));
            seen.onShear = e -> e.cancelled(true);
            sheep.setSheared(false);
            require(helper, shear(fake, sheep, InteractionHand.MAIN_HAND), "fake player shears");
            require(helper, seen.shears.isEmpty(), "a fake player fired");
            fake.getInventory().clearContent();
            takeAll(helper);

            // A mod that refuses the conversion keeps the mooshroom: nothing may fall.
            MushroomCow cow = spawn(helper, EntityType.MOOSHROOM, new BlockPos(3, 2, 3));
            spawned.add(cow);
            seen.forget();
            seen.onShear = e -> e.drops(List.of(ItemSnapshot.of("minecraft:diamond", 1)));
            Consumer<LivingConversionEvent.Pre> mod =
                    e -> {
                        if (e.getEntity() == cow) {
                            e.setCanceled(true);
                        }
                    };
            NeoForge.EVENT_BUS.addListener(mod);
            try {
                shear(player, cow, InteractionHand.MAIN_HAND);
            } finally {
                NeoForge.EVENT_BUS.unregister(mod);
            }
            require(helper, take(helper, Items.DIAMOND) == 0, "drops from a refused conversion");
        } finally {
            spawned.forEach(Entity::discard);
            takeAll(helper);
            remove(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void shearingByDispenser(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(1, 2, 3));
        level.setBlock(
                pos,
                Blocks.DISPENSER
                        .defaultBlockState()
                        .setValue(DispenserBlock.FACING, Direction.EAST),
                2 | 16);
        BlockSource source =
                new BlockSource(
                        level,
                        pos,
                        level.getBlockState(pos),
                        (DispenserBlockEntity) level.getBlockEntity(pos));
        takeAll(helper);
        Sheep sheep = spawn(helper, EntityType.SHEEP, new BlockPos(2, 2, 3));
        ShearsDispenseItemBehavior behavior = new ShearsDispenseItemBehavior();
        ItemStack shears = new ItemStack(Items.SHEARS);
        try (Seen seen = new Seen(bridge)) {
            seen.onShear = e -> e.cancelled(true);
            behavior.dispense(source, shears);
            require(helper, !sheep.isSheared(), "refused");
            require(helper, shears.getDamageValue() == 0, "refused wore shears");
            require(helper, seen.shears.size() == 1, "events " + seen.shears.size());
            require(
                    helper,
                    seen.shears.get(0).player().isEmpty()
                            && seen.shears.get(0).dispenser().orElseThrow().pos().x() == pos.getX(),
                    "the dispenser");

            seen.forget();
            seen.onShear = e -> e.drops(List.of(ItemSnapshot.of("minecraft:stick", 2)));
            behavior.dispense(source, shears);
            require(helper, sheep.isSheared(), "allowed");
            require(helper, take(helper, Items.STICK) == 2, "set drops");
            require(helper, take(helper, Items.WHITE_WOOL) == 0, "game's drops fell too");
            require(helper, shears.getDamageValue() == 1, "wear");

            // A second sheep in the same block: a refusal of one goes on to the next.
            Sheep first = spawn(helper, EntityType.SHEEP, new BlockPos(2, 2, 3));
            Sheep second = spawn(helper, EntityType.SHEEP, new BlockPos(2, 2, 3));
            seen.forget();
            UUID[] refused = new UUID[1];
            seen.onShear =
                    e -> {
                        if (refused[0] == null) {
                            refused[0] = e.entity().uuid();
                            e.cancelled(true);
                        }
                    };
            behavior.dispense(source, shears);
            require(helper, first.isSheared() != second.isSheared(), "exactly the other one");
            first.discard();
            second.discard();
        } finally {
            sheep.discard();
            level.removeBlock(pos, false);
            takeAll(helper);
        }
        helper.succeed();
    }

    // --- fishing -----------------------------------------------------------------------------

    private static void set(Object target, String name, Object value) {
        try {
            Field field = FishingHook.class.getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
        } catch (NoSuchFieldException | IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private static int get(FishingHook hook, String name) {
        try {
            Field field = FishingHook.class.getDeclaredField(name);
            field.setAccessible(true);
            return field.getInt(hook);
        } catch (NoSuchFieldException | IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void catchingFish(FishingHook hook) {
        try {
            Method method = FishingHook.class.getDeclaredMethod("catchingFish", BlockPos.class);
            method.setAccessible(true);
            method.invoke(hook, hook.blockPosition());
        } catch (NoSuchMethodException | IllegalAccessException | InvocationTargetException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void use(ServerPlayer player) {
        player.getMainHandItem().use(player.level(), player, InteractionHand.MAIN_HAND);
    }

    private static FishingHook cast(GameTestHelper helper, ServerPlayer player) {
        use(player);
        require(helper, player.fishing != null && player.fishing.isAlive(), "no bobber");
        return player.fishing;
    }

    private static int bobbers(GameTestHelper helper) {
        return helper.getLevel()
                .getEntitiesOfClass(FishingHook.class, area(helper).inflate(8))
                .size();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void castingBitingAndReelingIn(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mock(helper);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.FISHING_ROD));
        try (Seen seen = new Seen(bridge)) {
            seen.onFish = e -> e.cancelled(true);
            use(player);
            require(helper, player.fishing == null, "a refused cast left a bobber");
            require(helper, bobbers(helper) == 0, "bobber in the world");
            require(helper, seen.states().equals(List.of(PlayerFish.State.FISHING)), "cast event");

            seen.forget();
            FishingHook hook = cast(helper, player);
            require(helper, seen.fish.get(0).hook() instanceof FishingHookBridge, "hook type");

            // Reeling in with nothing.
            seen.forget();
            seen.onFish = e -> e.cancelled(true);
            use(player);
            require(helper, hook.isAlive() && player.fishing == hook, "refused reel in");
            require(helper, player.getMainHandItem().getDamageValue() == 0, "refused wore the rod");
            require(helper, seen.states().equals(List.of(PlayerFish.State.REEL_IN)), "reel in");

            // A fish approaches: refused, it is gone.
            seen.forget();
            seen.onFish = e -> e.cancelled(true);
            set(hook, "timeUntilLured", 1);
            set(hook, "timeUntilHooked", 0);
            set(hook, "nibble", 0);
            catchingFish(hook);
            require(helper, seen.states().equals(List.of(PlayerFish.State.LURED)), "lured");
            require(helper, get(hook, "timeUntilHooked") == 0, "the fish is still coming");

            // A bite refused: no nibble.
            seen.forget();
            seen.onFish = e -> e.cancelled(true);
            set(hook, "timeUntilLured", 0);
            set(hook, "timeUntilHooked", 1);
            catchingFish(hook);
            require(helper, seen.states().equals(List.of(PlayerFish.State.BITE)), "bite");
            require(helper, get(hook, "nibble") == 0, "it bit anyway");

            // Allowed bite, then missed.
            seen.forget();
            set(hook, "timeUntilLured", 0);
            set(hook, "timeUntilHooked", 1);
            catchingFish(hook);
            require(helper, get(hook, "nibble") > 0, "no bite");
            set(hook, "nibble", 1);
            catchingFish(hook);
            require(
                    helper,
                    seen.states()
                            .equals(
                                    List.of(
                                            PlayerFish.State.BITE,
                                            PlayerFish.State.FAILED_ATTEMPT)),
                    "failed attempt " + seen.states());

            // A hooked entity.
            seen.forget();
            Sheep sheep = spawn(helper, EntityType.SHEEP, new BlockPos(3, 2, 3));
            set(hook, "hookedIn", sheep);
            seen.onFish = e -> e.cancelled(true);
            use(player);
            require(helper, hook.isAlive(), "refused entity reel");
            require(
                    helper,
                    seen.states().equals(List.of(PlayerFish.State.CAUGHT_ENTITY))
                            && seen.fish
                                    .get(0)
                                    .caught()
                                    .orElseThrow()
                                    .uuid()
                                    .equals(sheep.getUUID()),
                    "caught entity");
            require(helper, seen.fish.get(0).hook().hookedEntity().isPresent(), "hooked entity");
            seen.forget();
            use(player);
            require(helper, !hook.isAlive(), "allowed entity reel");
            sheep.discard();
        } finally {
            if (player.fishing != null) {
                player.fishing.discard();
            }
            remove(helper, player);
        }
        helper.succeed();
    }

    /** Item conservation: every catch gives exactly what the plugin's answers imply. */
    @GameTest(template = "empty", batch = BATCH)
    public static void thousandCatchesNeitherLoseNorDoubleItems(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mock(helper);
        Random random = new Random(7);
        takeAll(helper);
        orbs(helper);
        try (Seen seen = new Seen(bridge)) {
            for (int i = 0; i < 1000; i++) {
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.FISHING_ROD));
                seen.forget();
                FishingHook hook = cast(helper, player);
                set(hook, "nibble", 20);
                int choice = random.nextInt(4);
                List<ItemSnapshot> offered = new ArrayList<>();
                seen.onFish =
                        e -> {
                            if (e.state() != PlayerFish.State.CAUGHT_FISH) {
                                return;
                            }
                            offered.add(
                                    bridge.items()
                                            .entityItem(e.caught().orElseThrow())
                                            .orElseThrow());
                            require(
                                    helper,
                                    e.experience() >= 1 && e.experience() <= 6,
                                    "experience " + e.experience());
                            switch (choice) {
                                case 1 -> e.cancelled(true);
                                case 2 -> {
                                    bridge.items()
                                            .setEntityItem(
                                                    e.caught().orElseThrow(),
                                                    ItemSnapshot.of("minecraft:diamond", 2));
                                    e.experience(0);
                                }
                                default -> {}
                            }
                        };
                ItemStack rod = player.getMainHandItem();
                if (choice == 3) {
                    Consumer<ItemFishedEvent> mod =
                            e -> {
                                if (e.getHookEntity() == hook) {
                                    e.setCanceled(true);
                                }
                            };
                    NeoForge.EVENT_BUS.addListener(mod);
                    try {
                        hook.retrieve(rod);
                    } finally {
                        NeoForge.EVENT_BUS.unregister(mod);
                    }
                    require(helper, offered.isEmpty(), "a mod's cancel fired");
                    require(helper, !hook.isAlive(), "a mod's cancel removes the bobber");
                    require(helper, takeAll(helper).isEmpty(), "items after a mod's cancel");
                    continue;
                }
                int damage = hook.retrieve(rod);
                require(helper, !offered.isEmpty(), "no catch offered");
                if (choice == 1) {
                    require(helper, damage == 0, "refused catch damaged the rod " + damage);
                    require(helper, hook.isAlive(), "refused catch removed the bobber");
                    require(helper, takeAll(helper).isEmpty(), "items after a refusal");
                    require(helper, orbs(helper) == 0, "experience after a refusal");
                    hook.discard();
                    continue;
                }
                require(helper, !hook.isAlive(), "bobber stayed");
                List<ItemEntity> fell = takeAll(helper);
                require(
                        helper,
                        fell.size() == offered.size(),
                        "catch " + i + ": " + fell.size() + " of " + offered.size());
                for (ItemEntity entity : fell) {
                    if (choice == 2) {
                        require(
                                helper,
                                entity.getItem().is(Items.DIAMOND)
                                        && entity.getItem().getCount() == 2,
                                "changed catch: " + entity.getItem());
                    } else {
                        require(
                                helper,
                                offered.stream()
                                        .anyMatch(s -> s.count() == entity.getItem().getCount()),
                                "untouched catch: " + entity.getItem());
                    }
                }
                int orbs = orbs(helper);
                // Orbs near each other may merge, so only none and some are told apart.
                require(helper, (orbs == 0) == (choice == 2), "orbs " + orbs);
            }
        } finally {
            if (player.fishing != null) {
                player.fishing.discard();
            }
            takeAll(helper);
            remove(helper, player);
        }
        helper.succeed();
    }
}
