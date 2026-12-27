// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.EntityBlockChange;
import dev.brms.eris.bridge.EntityBlockForm;
import dev.brms.eris.bridge.EntityBlockUse;
import dev.brms.eris.bridge.EntityWorldHooks;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.EntityWorldMixinSupport;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.TestModSeeds;
import io.netty.channel.embedded.EmbeddedChannel;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.ResourceBundle;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Vec3i;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.BreakDoorGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.animal.Fox;
import net.minecraft.world.entity.animal.Rabbit;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.entity.animal.SnowGolem;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.Ravager;
import net.minecraft.world.entity.monster.Silverfish;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.projectile.ThrownPotion;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.enchantment.LevelBasedValue;
import net.minecraft.world.item.enchantment.effects.ReplaceBlock;
import net.minecraft.world.item.enchantment.effects.ReplaceDisk;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CarrotBlock;
import net.minecraft.world.level.block.CaveVines;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.TurtleEggBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.entity.EntityMobGriefingEvent;
import net.neoforged.neoforge.event.entity.living.LivingDestroyBlockEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The hooks of entities that change blocks (ADR-045). Each site is driven through the game's own
 * method or goal, inside one tick: the test subscribes, acts, closes its listeners and removes what
 * it built before anything else runs. Each site is run three times: with a listener that refuses,
 * with one that allows, and with none, so that a test that passes only because the mob never acted
 * fails.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class EntityWorldGameTests {

    private static final String BATCH = "eris_entity_world";

    /** Enough tries for the sites that roll before they act. */
    private static final int TRIES = 4000;

    private EntityWorldGameTests() {}

    // --- fixture -----------------------------------------------------------------------------

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static EntityWorldHooks hooks(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge.entityHooks().entityWorld();
    }

    /** What a run of a site does with the plugin. */
    private enum Mode {
        REFUSE,
        ALLOW,
        NONE
    }

    /** What the listeners saw; {@code cancel} is what they answer. */
    private static final class Seen implements AutoCloseable {
        final List<EntityBlockChange> changes = new ArrayList<>();
        final List<EntityBlockUse> uses = new ArrayList<>();
        final List<EntityBlockForm> forms = new ArrayList<>();
        final List<String> order = new ArrayList<>();
        boolean cancel;
        Consumer<EntityBlockForm> editor = e -> {};
        private final List<Subscription> subscriptions = new ArrayList<>();

        Seen(EntityWorldHooks hooks, Mode mode) {
            if (mode == Mode.NONE) {
                return;
            }
            cancel = mode == Mode.REFUSE;
            subscriptions.add(
                    hooks.changeBlock()
                            .subscribe(e -> {
                                changes.add(e);
                                order.add("change");
                                e.cancelled(cancel);
                            }));
            subscriptions.add(
                    hooks.useBlock()
                            .subscribe(e -> {
                                uses.add(e);
                                order.add("use");
                                e.cancelled(cancel);
                            }));
            subscriptions.add(
                    hooks.formBlock()
                            .subscribe(e -> {
                                forms.add(e);
                                order.add("form");
                                editor.accept(e);
                                e.cancelled(cancel);
                            }));
        }

        int total() {
            return changes.size() + uses.size() + forms.size();
        }

        String counts() {
            return changes.size() + " change, " + uses.size() + " use, " + forms.size() + " form";
        }

        @Override
        public void close() {
            subscriptions.forEach(Subscription::close);
        }
    }

    /** A piece of the test world, cleared with its entities when closed. */
    private static final class Stage implements AutoCloseable {
        final GameTestHelper helper;
        final ServerLevel level;

        /** The air block above the middle of the floor. */
        final BlockPos feet;

        private final List<Entity> entities = new ArrayList<>();

        Stage(GameTestHelper helper) {
            this.helper = helper;
            this.level = helper.getLevel();
            this.feet = helper.absolutePos(new BlockPos(4, 3, 4));
            clear();
            for (BlockPos pos :
                    BlockPos.betweenClosed(feet.offset(-4, -1, -4), feet.offset(4, -1, 4))) {
                set(pos, Blocks.STONE.defaultBlockState());
            }
        }

        BlockPos at(int x, int y, int z) {
            return feet.offset(x, y, z);
        }

        void set(BlockPos pos, BlockState state) {
            level.setBlock(pos, state, 2 | 16);
        }

        void set(BlockPos pos, Block block) {
            set(pos, block.defaultBlockState());
        }

        BlockState get(BlockPos pos) {
            return level.getBlockState(pos);
        }

        /** A mob standing in the middle of {@code pos}, not yet ticked and in no water. */
        <T extends Entity> T spawn(EntityType<T> type, BlockPos pos) {
            T entity = type.create(level);
            entity.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0, 0);
            level.addFreshEntity(entity);
            entities.add(entity);
            return entity;
        }

        List<ItemEntity> items() {
            return level.getEntitiesOfClass(ItemEntity.class, box());
        }

        private AABB box() {
            return new AABB(feet).inflate(8);
        }

        private void clear() {
            for (BlockPos pos :
                    BlockPos.betweenClosed(feet.offset(-5, 6, -5), feet.offset(5, -1, 5))) {
                set(pos, Blocks.AIR.defaultBlockState());
            }
            level.getEntitiesOfClass(Entity.class, box(), e -> !(e instanceof ServerPlayer))
                    .forEach(Entity::discard);
        }

        @Override
        public void close() {
            entities.forEach(Entity::discard);
            clear();
        }
    }

    private static Goal goal(GameTestHelper helper, Mob mob, String name) {
        Optional<Goal> goal =
                mob.goalSelector.getAvailableGoals().stream()
                        .map(WrappedGoal::getGoal)
                        .filter(g -> g.getClass().getSimpleName().equals(name))
                        .findFirst();
        require(helper, goal.isPresent(), mob + " has no goal " + name);
        return goal.get();
    }

    /** Runs {@code step} until {@code done}, at most {@link #TRIES} times. */
    private static void until(Runnable step, BooleanSupplier done) {
        for (int i = 0; i < TRIES && !done.getAsBoolean(); i++) {
            step.run();
        }
    }

    private static String at(BlockPos pos) {
        return pos.getX() + "," + pos.getY() + "," + pos.getZ();
    }

    private static String at(dev.brms.eris.bridge.BlockCoord c) {
        return c.x() + "," + c.y() + "," + c.z();
    }

    private static void requireChange(
            GameTestHelper helper,
            EntityBlockChange event,
            Entity actor,
            BlockPos pos,
            String newState) {
        require(
                helper,
                event.kind() == EntityBlockChange.Kind.CHANGE
                        && event.entity().uuid().equals(actor.getUUID())
                        && at(event.position()).equals(at(pos))
                        && event.newState().startsWith(newState),
                "Wrong change: "
                        + event.kind()
                        + " "
                        + at(event.position())
                        + " -> "
                        + event.newState()
                        + ", expected "
                        + at(pos)
                        + " -> "
                        + newState);
    }

    // --- wiring ------------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void everyEntityWorldMixinIsApplied(GameTestHelper helper) {
        // Loading the targets applies their Mixins: the other tests spawn most of these mobs, but
        // this one must not depend on their order.
        try (Stage stage = new Stage(helper)) {
            for (EntityType<?> type :
                    List.of(
                            EntityType.ENDERMAN,
                            EntityType.ZOMBIE,
                            EntityType.RAVAGER,
                            EntityType.SILVERFISH,
                            EntityType.RABBIT,
                            EntityType.SHEEP,
                            EntityType.FOX,
                            EntityType.SNOW_GOLEM,
                            EntityType.VILLAGER,
                            EntityType.POTION)) {
                stage.spawn(type, stage.feet);
            }
            for (String target :
                    List.of(
                            "net.minecraft.world.entity.ai.behavior.HarvestFarmland",
                            "net.minecraft.world.item.enchantment.effects.ReplaceDisk",
                            "net.minecraft.world.item.enchantment.effects.ReplaceBlock")) {
                try {
                    Class.forName(target, true, EntityWorldGameTests.class.getClassLoader());
                } catch (ClassNotFoundException e) {
                    helper.fail(e.toString());
                }
            }
        }
        for (String mixin :
                List.of(
                        "BreakDoorGoalMixin",
                        "EatBlockGoalMixin",
                        "EndermanLeaveBlockMixin",
                        "EndermanTakeBlockMixin",
                        "EntityDestroyBlockMixin",
                        "FarmlandTrampleMixin",
                        "FoxEatBerriesMixin",
                        "HarvestFarmlandMixin",
                        "PowderSnowMeltMixin",
                        "RabbitRaidGardenMixin",
                        "RavagerCropMixin",
                        "RavagerMixin",
                        "RemoveBlockGoalMixin",
                        "ReplaceBlockMixin",
                        "ReplaceDiskMixin",
                        "SilverfishMergeMixin",
                        "SilverfishWakeUpMixin",
                        "SnowGolemMixin",
                        "ThrownPotionDouseMixin",
                        "TurtleEggMixin",
                        "WitherRoseMixin")) {
            require(helper, MixinAudit.isApplied(mixin), mixin + " was not applied");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aSwitchIsOnOnlyWhileAPluginListens(GameTestHelper helper) {
        EntityWorldHooks hooks = hooks(helper);
        requireSwitches(helper, false, false, false, "before");
        try (Subscription change = hooks.changeBlock().subscribe(e -> {}, () -> false)) {
            requireSwitches(helper, true, false, false, "with a change listener");
        }
        try (Subscription use = hooks.useBlock().subscribe(e -> {}, () -> false)) {
            requireSwitches(helper, false, true, false, "with a use listener");
        }
        try (Subscription form = hooks.formBlock().subscribe(e -> {}, () -> false)) {
            requireSwitches(helper, false, false, true, "with a form listener");
        }
        requireSwitches(helper, false, false, false, "after");
        helper.succeed();
    }

    private static void requireSwitches(
            GameTestHelper helper, boolean change, boolean use, boolean form, String when) {
        require(
                helper,
                (EntityWorldMixinSupport.change() != null) == change
                        && (EntityWorldMixinSupport.use() != null) == use
                        && (EntityWorldMixinSupport.form() != null) == form,
                "Wrong switches " + when);
    }

    // --- the wither and mod mobs -------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void aWitherAsksOncePerBlockItDigs(GameTestHelper helper) {
        for (Mode mode : Mode.values()) {
            try (Stage stage = new Stage(helper)) {
                BlockPos one = stage.at(1, 1, 0);
                BlockPos two = stage.at(0, 2, 1);
                BlockPos bedrock = stage.at(-1, 1, 0);
                stage.set(one, Blocks.DIRT);
                stage.set(two, Blocks.DIRT);
                stage.set(bedrock, Blocks.BEDROCK);
                WitherBoss wither = stage.spawn(EntityType.WITHER, stage.feet);
                wither.setDeltaMovement(Vec3.ZERO);
                wither.setNoGravity(true);
                try (Seen seen = new Seen(hooks(helper), mode)) {
                    wither.hurt(stage.level.damageSources().generic(), 1);
                    for (int i = 0; i < 20; i++) {
                        wither.aiStep();
                        wither.moveTo(
                                stage.feet.getX() + 0.5,
                                stage.feet.getY(),
                                stage.feet.getZ() + 0.5);
                    }
                    boolean kept = stage.get(one).is(Blocks.DIRT) && stage.get(two).is(Blocks.DIRT);
                    boolean dug = stage.get(one).isAir() && stage.get(two).isAir();
                    require(helper, mode == Mode.REFUSE ? kept : dug, mode + ": blocks wrong");
                    require(helper, stage.get(bedrock).is(Blocks.BEDROCK), "bedrock went");
                    if (mode != Mode.NONE) {
                        for (BlockPos pos : List.of(one, two)) {
                            long asked =
                                    seen.changes.stream()
                                            .filter(e -> at(e.position()).equals(at(pos)))
                                            .count();
                            require(helper, asked == 1, mode + ": asked " + asked + " times");
                        }
                        require(
                                helper,
                                seen.changes.stream()
                                        .allMatch(e ->
                                                e.newState().equals("minecraft:air")
                                                        && e.entity()
                                                                .uuid()
                                                                .equals(wither.getUUID())),
                                "wrong payload");
                        // Air and what the wither cannot break are not reported.
                        require(
                                helper,
                                seen.changes.stream()
                                        .noneMatch(e -> at(e.position()).equals(at(bedrock))),
                                "bedrock was reported");
                        require(
                                helper,
                                seen.changes.stream()
                                        .noneMatch(e -> at(e.position()).equals(at(stage.feet))),
                                "air was reported");
                    }
                }
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aModVetoOfADestroyWinsAndCannotUndoAPlugin(GameTestHelper helper) {
        try (Stage stage = new Stage(helper)) {
            BlockPos pos = stage.at(1, 0, 0);
            stage.set(pos, Blocks.DIRT);
            Cow cow = stage.spawn(EntityType.COW, stage.feet);
            Consumer<LivingDestroyBlockEvent> veto = e -> e.setCanceled(true);
            NeoForge.EVENT_BUS.addListener(veto);
            try (Seen seen = new Seen(hooks(helper), Mode.ALLOW)) {
                require(
                        helper,
                        !EventHooks.onEntityDestroyBlock(cow, pos, stage.get(pos)),
                        "a mod's cancel did not hold");
                require(helper, seen.total() == 0, "asked about a mod's refusal");
            } finally {
                NeoForge.EVENT_BUS.unregister(veto);
            }
            Consumer<LivingDestroyBlockEvent> allow = e -> e.setCanceled(false);
            NeoForge.EVENT_BUS.addListener(
                    EventPriority.LOWEST, true, LivingDestroyBlockEvent.class, allow);
            try (Seen seen = new Seen(hooks(helper), Mode.REFUSE)) {
                require(
                        helper,
                        !EventHooks.onEntityDestroyBlock(cow, pos, stage.get(pos)),
                        "a mod undid a plugin's refusal");
                require(helper, seen.changes.size() == 1, seen.counts());
            } finally {
                NeoForge.EVENT_BUS.unregister(allow);
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theDragonAndTheStartOfADoorAreNotReported(GameTestHelper helper) {
        try (Stage stage = new Stage(helper)) {
            BlockPos door = placeDoor(stage);
            BlockPos dirt = stage.at(-2, 0, 0);
            stage.set(dirt, Blocks.DIRT);
            Zombie zombie = stage.spawn(EntityType.ZOMBIE, stage.feet);
            zombie.setCanBreakDoors(true);
            EnderDragon dragon = EntityType.ENDER_DRAGON.create(stage.level);
            Cow cow = stage.spawn(EntityType.COW, stage.at(0, 0, 2));
            try (Seen seen = new Seen(hooks(helper), Mode.REFUSE)) {
                require(
                        helper,
                        CommonHooks.canEntityDestroy(stage.level, door, zombie),
                        "the start of a door was refused");
                require(
                        helper,
                        EventHooks.onEntityDestroyBlock(dragon, dirt, stage.get(dirt)),
                        "the dragon was refused");
                require(helper, seen.total() == 0, seen.counts());
                // A mob without that goal is reported for a door like for any block.
                require(
                        helper,
                        !CommonHooks.canEntityDestroy(stage.level, door, cow),
                        "a cow's door was not asked about");
                require(helper, seen.changes.size() == 1, seen.counts());
            }
        }
        helper.succeed();
    }

    // --- what a listener does to the world itself --------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void aListenerThatRemovesTheEntityOrChangesTheBlockIsARefusal(
            GameTestHelper helper) {
        for (boolean remove : new boolean[] {true, false}) {
            String when = remove ? "entity removed" : "block changed";
            try (Stage stage = new Stage(helper)) {
                BlockPos dirt = stage.at(1, 0, 0);
                stage.set(dirt, Blocks.DIRT);
                Cow cow = stage.spawn(EntityType.COW, stage.feet);
                try (Subscription s =
                        hooks(helper)
                                .changeBlock()
                                .subscribe(
                                        e -> {
                                            if (remove) {
                                                cow.discard();
                                            } else {
                                                stage.set(dirt, Blocks.GLASS);
                                            }
                                        },
                                        () -> false)) {
                    require(
                            helper,
                            !EventHooks.onEntityDestroyBlock(cow, dirt, stage.get(dirt)),
                            when + ": the change went on");
                }
            }
            try (Stage stage = new Stage(helper)) {
                BlockPos soil = farmland(stage);
                Cow cow = stage.spawn(EntityType.COW, stage.feet);
                try (Subscription s =
                        hooks(helper)
                                .useBlock()
                                .subscribe(
                                        e -> {
                                            if (remove) {
                                                cow.discard();
                                            } else {
                                                stage.set(soil, Blocks.GLASS);
                                            }
                                        },
                                        () -> false)) {
                    trample(stage, soil, cow);
                    require(
                            helper,
                            stage.get(soil).is(remove ? Blocks.FARMLAND : Blocks.GLASS),
                            when + ": " + stage.get(soil));
                }
            }
            // One ask only: the golem asks once per corner, and a later ask of a removed golem is
            // a new question.
            try (Stage stage = new Stage(helper)) {
                BlockPos ice = stage.at(2, 0, 0);
                Cow cow = stage.spawn(EntityType.COW, stage.feet);
                try (Subscription s =
                        hooks(helper)
                                .formBlock()
                                .subscribe(
                                        e -> {
                                            if (remove) {
                                                cow.discard();
                                            } else {
                                                stage.set(ice, Blocks.TORCH);
                                            }
                                        },
                                        () -> false)) {
                    frost().apply(stage.level, 1, null, cow, Vec3.atBottomCenterOf(ice));
                    require(
                            helper,
                            stage.get(ice).is(remove ? Blocks.AIR : Blocks.TORCH),
                            when + ": " + stage.get(ice));
                }
            }
        }
        helper.succeed();
    }

    // --- failures and state ------------------------------------------------------------------

    /** Keeps the warnings of one hooks instance. */
    private static final class Warnings implements System.Logger {
        final List<String> lines = new ArrayList<>();

        @Override
        public String getName() {
            return "eris-test";
        }

        @Override
        public boolean isLoggable(Level level) {
            return true;
        }

        @Override
        public void log(Level level, ResourceBundle bundle, String message, Throwable thrown) {
            lines.add(level + " " + message);
        }

        @Override
        public void log(Level level, ResourceBundle bundle, String format, Object... params) {
            lines.add(level + " " + format);
        }
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aFailureOfThePlatformLetsTheGameGoOnAndWarnsOnce(GameTestHelper helper) {
        Warnings warnings = new Warnings();
        ErisEntityWorldHooks own = new ErisEntityWorldHooks(PluginService.bridge(), warnings);
        try (Stage stage = new Stage(helper);
                Subscription change = own.changeBlock().subscribe(e -> {}, () -> false);
                Subscription use = own.useBlock().subscribe(e -> {}, () -> false);
                Subscription form = own.formBlock().subscribe(e -> {}, () -> false)) {
            BlockState air = Blocks.AIR.defaultBlockState();
            // No entity: the platform's own code throws, which no listener can make it do.
            for (int i = 0; i < 2; i++) {
                require(
                        helper,
                        !own.changeRefused(
                                stage.level, null, stage.feet, air, EntityBlockChange.Kind.CHANGE),
                        "a failed change was refused");
                require(
                        helper,
                        !own.useRefused(stage.level, null, stage.feet),
                        "a failed use was refused");
                require(
                        helper,
                        own.formed(stage.level, null, stage.feet, air) == air,
                        "a failed form changed the state");
            }
            require(
                    helper,
                    warnings.lines.size() == 3
                            && warnings.lines.stream().allMatch(l -> l.startsWith("WARNING ")),
                    "warnings: " + warnings.lines);
        } finally {
            own.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anUnknownReplacedStateFormsTheGamesOwnAndWarnsOnce(GameTestHelper helper) {
        Warnings warnings = new Warnings();
        ErisEntityWorldHooks own = new ErisEntityWorldHooks(PluginService.bridge(), warnings);
        try (Stage stage = new Stage(helper);
                Subscription form =
                        own.formBlock()
                                .subscribe(e -> e.newState("eris:no_such_block"), () -> false)) {
            SnowGolem golem = stage.spawn(EntityType.SNOW_GOLEM, stage.feet);
            golem.setNoAi(true);
            for (int i = 0; i < 2; i++) {
                stage.set(stage.feet, Blocks.AIR);
                golem.aiStep();
                require(
                        helper,
                        stage.get(stage.feet).is(Blocks.SNOW),
                        "not the game's state: " + stage.get(stage.feet));
            }
            require(helper, warnings.lines.size() == 1, "warnings: " + warnings.lines);
        } finally {
            own.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void blockCaptureIsSuspendedWhilePluginsRun(GameTestHelper helper) {
        List<Boolean> during = new ArrayList<>();
        ServerLevel level = helper.getLevel();
        try (Stage stage = new Stage(helper);
                Subscription change =
                        hooks(helper)
                                .changeBlock()
                                .subscribe(
                                        e -> during.add(level.captureBlockSnapshots), () -> false);
                Subscription use =
                        hooks(helper)
                                .useBlock()
                                .subscribe(
                                        e -> during.add(level.captureBlockSnapshots), () -> false);
                Subscription form =
                        hooks(helper)
                                .formBlock()
                                .subscribe(
                                        e -> during.add(level.captureBlockSnapshots),
                                        () -> false)) {
            Cow cow = stage.spawn(EntityType.COW, stage.feet);
            BlockPos pos = stage.at(1, 0, 0);
            BlockState dirt = Blocks.DIRT.defaultBlockState();
            boolean before = level.captureBlockSnapshots;
            level.captureBlockSnapshots = true;
            try {
                EntityWorldMixinSupport.changeRefused(
                        EntityWorldMixinSupport.change(), level, cow, pos, dirt);
                require(helper, level.captureBlockSnapshots, "not restored after a change");
                EntityWorldMixinSupport.useRefused(EntityWorldMixinSupport.use(), level, cow, pos);
                require(helper, level.captureBlockSnapshots, "not restored after a use");
                EntityWorldMixinSupport.formed(
                        EntityWorldMixinSupport.form(), level, cow, pos, dirt);
                require(helper, level.captureBlockSnapshots, "not restored after a form");
            } finally {
                level.captureBlockSnapshots = before;
            }
            require(
                    helper,
                    during.equals(List.of(false, false, false)),
                    "capturing while the plugins ran: " + during);
        }
        helper.succeed();
    }

    // --- waterlogged, young carrots, a seed planted two ways ---------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void waterloggedLeavesAreReportedAsTheWaterTheyLeave(GameTestHelper helper) {
        try (Stage stage = new Stage(helper)) {
            BlockPos leaves = stage.at(1, 1, 0);
            stage.set(
                    leaves,
                    Blocks.OAK_LEAVES
                            .defaultBlockState()
                            .setValue(BlockStateProperties.WATERLOGGED, true));
            Ravager ravager = stage.spawn(EntityType.RAVAGER, stage.feet);
            ravager.setNoAi(true);
            try (Seen seen = new Seen(hooks(helper), Mode.REFUSE)) {
                ravager.horizontalCollision = true;
                ravager.aiStep();
                require(helper, seen.changes.size() == 1, seen.counts());
                requireChange(helper, seen.changes.get(0), ravager, leaves, "minecraft:water");
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRabbitTakesTheLastBiteOnlyWhenAllowed(GameTestHelper helper) {
        CarrotBlock block = (CarrotBlock) Blocks.CARROTS;
        for (Mode mode : Mode.values()) {
            try (Stage stage = new Stage(helper)) {
                BlockPos carrot = stage.feet;
                stage.set(carrot.below(), Blocks.FARMLAND);
                stage.set(carrot, block.getStateForAge(block.getMaxAge()));
                Rabbit rabbit = stage.spawn(EntityType.RABBIT, carrot);
                Goal raid = goal(helper, rabbit, "RaidGardenGoal");
                try (Seen seen = new Seen(hooks(helper), mode)) {
                    require(helper, raid.canUse(), "the rabbit found no carrot");
                    raid.start();
                    stage.set(carrot, block.getStateForAge(0));
                    raid.tick();
                    raid.tick();
                    require(
                            helper,
                            stage.get(carrot).is(Blocks.CARROTS) == (mode == Mode.REFUSE),
                            mode + ": " + stage.get(carrot));
                    if (mode != Mode.NONE) {
                        require(helper, seen.changes.size() == 1, seen.counts());
                        requireChange(helper, seen.changes.get(0), rabbit, carrot, "minecraft:air");
                    }
                }
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedSeedIsNotPlantedTheOtherWayEither(GameTestHelper helper) {
        for (Mode mode : Mode.values()) {
            try (Stage stage = new Stage(helper)) {
                BlockPos crop = stage.feet;
                stage.set(crop.below(), Blocks.FARMLAND);
                Villager villager = farmer(stage, crop);
                villager.getInventory().setItem(0, new ItemStack(TestModSeeds.SEED, 2));
                try (Seen seen = new Seen(hooks(helper), mode)) {
                    farm(helper, stage, villager);
                    int left = villager.getInventory().getItem(0).getCount();
                    require(
                            helper,
                            stage.get(crop).is(mode == Mode.REFUSE ? Blocks.AIR : Blocks.WHEAT)
                                    && left == (mode == Mode.REFUSE ? 2 : 1),
                            mode + ": " + stage.get(crop) + ", " + left + " seeds");
                    require(
                            helper,
                            seen.total() == (mode == Mode.NONE ? 0 : 1),
                            mode + ": " + seen.counts());
                }
            }
        }
        helper.succeed();
    }

    // --- load --------------------------------------------------------------------------------

    private static final String LOAD_BATCH = "eris_entity_load";
    private static final int LOAD_WITHERS = 10;
    private static final int LOAD_SWEEPS = 10;
    private static final int LOAD_RUNS = 5;
    private static final int EVENT_CALLS = 100_000;

    private record Load(long nanos, long bytes, int events) {}

    /** Keeps the measured answers alive. */
    private static volatile boolean answer;

    /**
     * Ten withers in one box of dirt dig in the same tick, several times over. Only the digging
     * step is measured.
     */
    private static Load dig(Stage stage, int[] events) {
        var bean = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        List<WitherBoss> withers = new ArrayList<>();
        for (int i = 0; i < LOAD_WITHERS; i++) {
            WitherBoss wither = stage.spawn(EntityType.WITHER, stage.feet);
            wither.setNoGravity(true);
            withers.add(wither);
        }
        long nanos = 0;
        long bytes = 0;
        events[0] = 0;
        for (int sweep = 0; sweep < LOAD_SWEEPS; sweep++) {
            // The boxes of the withers do not overlap: each digs its own 3x4x3 blocks.
            for (int i = 0; i < LOAD_WITHERS; i++) {
                BlockPos at = stage.at(-12 + 6 * (i % 5), 2, -3 + 6 * (i / 5));
                for (BlockPos pos :
                        BlockPos.betweenClosed(at.offset(-1, 0, -1), at.offset(1, 3, 1))) {
                    stage.set(pos.immutable(), Blocks.DIRT);
                }
                WitherBoss wither = withers.get(i);
                wither.setDeltaMovement(Vec3.ZERO);
                wither.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
                wither.invulnerableTime = 0;
                wither.setHealth(wither.getMaxHealth());
                wither.hurt(stage.level.damageSources().generic(), 1);
                for (int tick = 0; tick < 19; tick++) {
                    wither.aiStep();
                    wither.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
                }
            }
            long allocated = bean.getCurrentThreadAllocatedBytes();
            long start = System.nanoTime();
            for (WitherBoss wither : withers) {
                wither.aiStep();
            }
            nanos += System.nanoTime() - start;
            bytes += bean.getCurrentThreadAllocatedBytes() - allocated;
            stage.level
                    .getEntitiesOfClass(
                            Entity.class,
                            new AABB(stage.feet).inflate(24),
                            e -> !(e instanceof WitherBoss || e instanceof ServerPlayer))
                    .forEach(Entity::discard);
        }
        withers.forEach(Entity::discard);
        for (BlockPos pos : BlockPos.betweenClosed(stage.at(-13, 2, -4), stage.at(13, 5, 4))) {
            stage.set(pos.immutable(), Blocks.AIR);
        }
        return new Load(nanos, bytes, events[0]);
    }

    private static Load best(Stage stage, int[] events) {
        Load best = dig(stage, events);
        for (int run = 1; run < LOAD_RUNS; run++) {
            Load load = dig(stage, events);
            best =
                    new Load(
                            Math.min(best.nanos(), load.nanos()),
                            Math.min(best.bytes(), load.bytes()),
                            load.events());
        }
        return best;
    }

    /**
     * ADR-045 section 4, the wither: some hundreds of blocks in one tick without and with an empty
     * listener (reported), and Eris's share of one event, whose bytes are asserted against the
     * budget of 400 B. Times are only reported.
     */
    @GameTest(template = "empty", batch = LOAD_BATCH, timeoutTicks = 1200)
    public static void aWitherDigsUnderLoad(GameTestHelper helper) {
        int[] events = {0};
        try (Stage stage = new Stage(helper)) {
            Load none = best(stage, events);
            Load listened;
            try (Subscription change =
                    hooks(helper).changeBlock().subscribe(e -> events[0]++, () -> false)) {
                listened = best(stage, events);
            }
            require(
                    helper,
                    listened.events() >= 300 * LOAD_SWEEPS,
                    "too few events: " + listened.events());
            System.out.println(
                    "ERIS-LOAD wither sweeps="
                            + LOAD_SWEEPS
                            + " events="
                            + listened.events()
                            + " none[ns="
                            + none.nanos()
                            + " B="
                            + none.bytes()
                            + "] listened[ns="
                            + listened.nanos()
                            + " B="
                            + listened.bytes()
                            + "]");

            WitherBoss wither = stage.spawn(EntityType.WITHER, stage.feet);
            BlockPos pos = stage.at(1, 0, 0);
            stage.set(pos, Blocks.DIRT);
            BlockState dirt = stage.get(pos);
            try (Subscription change =
                    hooks(helper).changeBlock().subscribe(e -> {}, () -> false)) {
                EntityWorldMixinSupport.Handler handler = EntityWorldMixinSupport.change();
                Runnable event =
                        () ->
                                answer =
                                        EntityWorldMixinSupport.removalRefused(
                                                handler, stage.level, wither, pos, dirt);
                for (int i = 0; i < 3 * EVENT_CALLS; i++) {
                    event.run();
                }
                var bean = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
                long bytes = Long.MAX_VALUE;
                long nanos = Long.MAX_VALUE;
                for (int round = 0; round < 5; round++) {
                    long allocated = bean.getCurrentThreadAllocatedBytes();
                    long start = System.nanoTime();
                    for (int i = 0; i < EVENT_CALLS; i++) {
                        event.run();
                    }
                    nanos = Math.min(nanos, System.nanoTime() - start);
                    bytes = Math.min(bytes, bean.getCurrentThreadAllocatedBytes() - allocated);
                }
                System.out.println(
                        "ERIS-LOAD wither event B="
                                + bytes / EVENT_CALLS
                                + " ns="
                                + nanos / EVENT_CALLS);
                require(
                        helper,
                        bytes / EVENT_CALLS <= 400,
                        "one event costs " + bytes / EVENT_CALLS + " B");
                require(helper, stage.get(pos) == dirt, "the measurement changed blocks");
            }
        }
        helper.succeed();
    }

    // --- enderman ----------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void anEndermanTakesOnlyWhenAllowed(GameTestHelper helper) {
        for (Mode mode : Mode.values()) {
            try (Stage stage = new Stage(helper)) {
                for (BlockPos pos :
                        BlockPos.betweenClosed(stage.at(-1, 0, -1), stage.at(1, 2, 1))) {
                    if (pos.getX() != stage.feet.getX() || pos.getZ() != stage.feet.getZ()) {
                        stage.set(pos.immutable(), Blocks.DIRT);
                    }
                }
                EnderMan enderman = stage.spawn(EntityType.ENDERMAN, stage.feet);
                Goal take = goal(helper, enderman, "EndermanTakeBlockGoal");
                try (Seen seen = new Seen(hooks(helper), mode)) {
                    until(
                            take::tick,
                            () -> enderman.getCarriedBlock() != null || seen.total() >= 3);
                    if (mode == Mode.REFUSE) {
                        require(helper, enderman.getCarriedBlock() == null, "it took a block");
                        require(helper, seen.changes.size() >= 3, seen.counts());
                        for (EntityBlockChange e : seen.changes) {
                            BlockPos pos =
                                    new BlockPos(
                                            e.position().x(), e.position().y(), e.position().z());
                            require(helper, stage.get(pos).is(Blocks.DIRT), "a block went");
                            requireChange(helper, e, enderman, pos, "minecraft:air");
                        }
                    } else {
                        require(helper, enderman.getCarriedBlock() != null, "it took nothing");
                        require(
                                helper,
                                seen.changes.size() == (mode == Mode.ALLOW ? 1 : 0),
                                mode + ": " + seen.counts());
                    }
                }
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anEndermanPutsDownOnlyWhenAllowed(GameTestHelper helper) {
        for (Mode mode : Mode.values()) {
            try (Stage stage = new Stage(helper)) {
                EnderMan enderman = stage.spawn(EntityType.ENDERMAN, stage.feet);
                enderman.setCarriedBlock(Blocks.DIRT.defaultBlockState());
                Goal leave = goal(helper, enderman, "EndermanLeaveBlockGoal");
                try (Seen seen = new Seen(hooks(helper), mode)) {
                    until(
                            leave::tick,
                            () -> enderman.getCarriedBlock() == null || seen.total() >= 3);
                    if (mode == Mode.REFUSE) {
                        require(helper, enderman.getCarriedBlock() != null, "it let go");
                        require(helper, seen.changes.size() >= 3, seen.counts());
                        for (EntityBlockChange e : seen.changes) {
                            BlockPos pos =
                                    new BlockPos(
                                            e.position().x(), e.position().y(), e.position().z());
                            require(helper, stage.get(pos).isAir(), "a block appeared");
                            requireChange(helper, e, enderman, pos, "minecraft:dirt");
                        }
                    } else {
                        require(helper, enderman.getCarriedBlock() == null, "it kept the block");
                        require(
                                helper,
                                seen.changes.size() == (mode == Mode.ALLOW ? 1 : 0),
                                mode + ": " + seen.counts());
                    }
                }
            }
        }
        // A mod that cancels the placement is the end of it: no question.
        try (Stage stage = new Stage(helper)) {
            EnderMan enderman = stage.spawn(EntityType.ENDERMAN, stage.feet);
            enderman.setCarriedBlock(Blocks.DIRT.defaultBlockState());
            Goal leave = goal(helper, enderman, "EndermanLeaveBlockGoal");
            int[] modAsked = {0};
            Consumer<BlockEvent.EntityPlaceEvent> veto =
                    e -> {
                        modAsked[0]++;
                        e.setCanceled(true);
                    };
            NeoForge.EVENT_BUS.addListener(veto);
            try (Seen seen = new Seen(hooks(helper), Mode.ALLOW)) {
                until(leave::tick, () -> modAsked[0] >= 3);
                require(helper, modAsked[0] >= 3, "the enderman never tried");
                require(helper, seen.total() == 0, seen.counts());
                require(helper, enderman.getCarriedBlock() != null, "the veto did not hold");
            } finally {
                NeoForge.EVENT_BUS.unregister(veto);
            }
        }
        helper.succeed();
    }

    // --- doors -------------------------------------------------------------------------------

    private static BlockPos placeDoor(Stage stage) {
        BlockPos door = stage.at(1, 0, 0);
        BlockState lower = Blocks.OAK_DOOR.defaultBlockState();
        stage.set(door, lower);
        stage.set(door.above(), lower.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        return door;
    }

    /** The goal of a zombie, aimed at a door without a path to it. */
    private static final class AimedDoorGoal extends BreakDoorGoal {
        AimedDoorGoal(Mob mob, BlockPos door) {
            super(mob, difficulty -> true);
            this.doorPos = door;
            this.hasDoor = true;
        }
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aDoorBreaksOnlyWhenAllowed(GameTestHelper helper) {
        for (Mode mode : Mode.values()) {
            try (Stage stage = new Stage(helper)) {
                BlockPos door = placeDoor(stage);
                Zombie zombie = stage.spawn(EntityType.ZOMBIE, stage.feet);
                AimedDoorGoal goal = new AimedDoorGoal(zombie, door);
                try (Seen seen = new Seen(hooks(helper), mode)) {
                    goal.start();
                    for (int i = 0; i < 245; i++) {
                        goal.tick();
                    }
                    require(
                            helper,
                            stage.get(door).isAir() == (mode != Mode.REFUSE),
                            mode + ": door wrong");
                    require(
                            helper,
                            seen.total() == (mode == Mode.NONE ? 0 : 1),
                            mode + ": " + seen.counts());
                    if (mode == Mode.REFUSE) {
                        EntityBlockChange e = seen.changes.get(0);
                        require(
                                helper,
                                e.kind() == EntityBlockChange.Kind.BREAK_DOOR
                                        && at(e.position()).equals(at(door))
                                        && e.newState().equals("minecraft:air")
                                        && e.entity().uuid().equals(zombie.getUUID()),
                                "wrong door event");
                        require(helper, !goal.canContinueToUse(), "the goal did not end");
                    }
                }
            }
        }
        helper.succeed();
    }

    // --- farmland ----------------------------------------------------------------------------

    private static BlockPos farmland(Stage stage) {
        BlockPos soil = stage.at(0, -1, 0);
        stage.set(soil, Blocks.FARMLAND);
        return soil;
    }

    private static void trample(Stage stage, BlockPos soil, Entity entity) {
        BlockState state = stage.get(soil);
        state.getBlock().fallOn(stage.level, state, soil, entity, 10);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aCowTramplesOnlyWhenAllowed(GameTestHelper helper) {
        for (Mode mode : Mode.values()) {
            try (Stage stage = new Stage(helper)) {
                BlockPos soil = farmland(stage);
                Cow cow = stage.spawn(EntityType.COW, stage.feet);
                try (Seen seen = new Seen(hooks(helper), mode)) {
                    trample(stage, soil, cow);
                    require(
                            helper,
                            stage.get(soil).is(mode == Mode.REFUSE ? Blocks.FARMLAND : Blocks.DIRT),
                            mode + ": " + stage.get(soil));
                    List<String> expected =
                            switch (mode) {
                                case REFUSE -> List.of("use");
                                case ALLOW -> List.of("use", "change");
                                case NONE -> List.<String>of();
                            };
                    require(helper, seen.order.equals(expected), mode + ": " + seen.order);
                    if (mode == Mode.ALLOW) {
                        requireChange(helper, seen.changes.get(0), cow, soil, "minecraft:dirt");
                        require(
                                helper,
                                seen.uses.get(0).entity().uuid().equals(cow.getUUID()),
                                "wrong user");
                    }
                }
            }
        }
        // The change alone can refuse, and a mod's cancel asks nobody.
        try (Stage stage = new Stage(helper)) {
            BlockPos soil = farmland(stage);
            Cow cow = stage.spawn(EntityType.COW, stage.feet);
            try (Subscription change =
                    hooks(helper).changeBlock().subscribe(e -> e.cancelled(true), () -> false)) {
                trample(stage, soil, cow);
                require(helper, stage.get(soil).is(Blocks.FARMLAND), "the change did not refuse");
            }
            Consumer<BlockEvent.FarmlandTrampleEvent> veto = e -> e.setCanceled(true);
            NeoForge.EVENT_BUS.addListener(veto);
            try (Seen seen = new Seen(hooks(helper), Mode.ALLOW)) {
                trample(stage, soil, cow);
                require(helper, stage.get(soil).is(Blocks.FARMLAND), "the mod veto did not hold");
                require(helper, seen.total() == 0, seen.counts());
            } finally {
                NeoForge.EVENT_BUS.unregister(veto);
            }
        }
        helper.succeed();
    }

    private record Mock(ServerPlayer player, EmbeddedChannel channel) {}

    private static Mock mock(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-e-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        return new Mock(player, channel);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPlayerTramplesOnlyWhenAllowed(GameTestHelper helper) {
        Mock mock = mock(helper);
        try {
            for (Mode mode : Mode.values()) {
                try (Stage stage = new Stage(helper)) {
                    BlockPos soil = farmland(stage);
                    try (Seen seen = new Seen(hooks(helper), mode)) {
                        trample(stage, soil, mock.player());
                        require(
                                helper,
                                stage.get(soil)
                                        .is(mode == Mode.REFUSE ? Blocks.FARMLAND : Blocks.DIRT),
                                mode + ": " + stage.get(soil));
                        if (mode != Mode.NONE) {
                            require(
                                    helper,
                                    seen.uses.size() == 1
                                            && seen.uses.get(0).entity() instanceof PlayerBridge,
                                    "no player use: " + seen.counts());
                        }
                    }
                }
            }
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(mock.player());
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aFakePlayerIsNeverAskedAbout(GameTestHelper helper) {
        try (Stage stage = new Stage(helper)) {
            ServerPlayer fake = FakePlayerFactory.getMinecraft(stage.level);
            BlockPos soil = farmland(stage);
            BlockPos dirt = stage.at(2, 0, 0);
            stage.set(dirt, Blocks.DIRT);
            BlockPos egg = stage.at(-2, 0, 0);
            stage.set(egg, Blocks.TURTLE_EGG);
            BlockPos ice = stage.at(0, 0, 2);
            try (Seen seen = new Seen(hooks(helper), Mode.REFUSE)) {
                trample(stage, soil, fake);
                require(helper, stage.get(soil).is(Blocks.DIRT), "farmland: " + stage.get(soil));
                require(
                        helper,
                        EventHooks.onEntityDestroyBlock(fake, dirt, stage.get(dirt)),
                        "destroy was refused");
                BlockState eggs = stage.get(egg);
                until(
                        () -> eggs.getBlock().fallOn(stage.level, eggs, egg, fake, 1),
                        () -> stage.get(egg).isAir());
                require(helper, stage.get(egg).isAir(), "the egg stayed");
                frost().apply(stage.level, 1, null, fake, Vec3.atBottomCenterOf(ice));
                require(helper, stage.get(ice).is(Blocks.FROSTED_ICE), "no ice");
                require(helper, seen.total() == 0, seen.counts());
            }
        }
        helper.succeed();
    }

    // --- ravager -----------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void aRavagerBreaksLeavesAndCropsOnlyWhenAllowed(GameTestHelper helper) {
        for (Mode mode : Mode.values()) {
            try (Stage stage = new Stage(helper)) {
                BlockPos leaves = stage.at(1, 1, 0);
                stage.set(leaves, Blocks.OAK_LEAVES);
                BlockPos crop = stage.at(0, 0, 0);
                stage.set(crop.below(), Blocks.FARMLAND);
                stage.set(crop, Blocks.WHEAT);
                Ravager ravager = stage.spawn(EntityType.RAVAGER, stage.feet);
                ravager.setNoAi(true);
                try (Seen seen = new Seen(hooks(helper), mode)) {
                    ravager.horizontalCollision = true;
                    ravager.aiStep();
                    boolean refuse = mode == Mode.REFUSE;
                    require(
                            helper,
                            stage.get(leaves).is(Blocks.OAK_LEAVES) == refuse,
                            mode + ": leaves " + stage.get(leaves));
                    require(
                            helper,
                            seen.changes.size() == (mode == Mode.NONE ? 0 : 1),
                            mode + " leaves: " + seen.counts());
                    if (mode != Mode.NONE) {
                        requireChange(
                                helper, seen.changes.get(0), ravager, leaves, "minecraft:air");
                    }
                    seen.changes.clear();
                    BlockState wheat = stage.get(crop);
                    require(helper, wheat.is(Blocks.WHEAT), "no wheat left to eat");
                    wheat.entityInside(stage.level, crop, ravager);
                    require(
                            helper,
                            stage.get(crop).is(Blocks.WHEAT) == refuse,
                            mode + ": crop " + stage.get(crop));
                    if (mode != Mode.NONE) {
                        requireChange(helper, seen.changes.get(0), ravager, crop, "minecraft:air");
                    }
                }
            }
        }
        // A mod that says no to mob griefing is not asked about.
        try (Stage stage = new Stage(helper)) {
            BlockPos crop = stage.at(0, 0, 0);
            stage.set(crop.below(), Blocks.FARMLAND);
            stage.set(crop, Blocks.WHEAT);
            Ravager ravager = stage.spawn(EntityType.RAVAGER, stage.feet);
            Consumer<EntityMobGriefingEvent> veto = e -> e.setCanGrief(false);
            NeoForge.EVENT_BUS.addListener(veto);
            try (Seen seen = new Seen(hooks(helper), Mode.ALLOW)) {
                stage.get(crop).entityInside(stage.level, crop, ravager);
                require(helper, stage.get(crop).is(Blocks.WHEAT), "the mod veto did not hold");
                require(helper, seen.total() == 0, seen.counts());
            } finally {
                NeoForge.EVENT_BUS.unregister(veto);
            }
        }
        helper.succeed();
    }

    // --- silverfish --------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void aSilverfishWakesFriendsOnlyWhenAllowed(GameTestHelper helper) {
        for (boolean griefing : new boolean[] {true, false}) {
            Consumer<EntityMobGriefingEvent> noGrief = e -> e.setCanGrief(false);
            if (!griefing) {
                NeoForge.EVENT_BUS.addListener(noGrief);
            }
            try {
                for (Mode mode : Mode.values()) {
                    wakeFriends(helper, mode, griefing);
                }
            } finally {
                NeoForge.EVENT_BUS.unregister(noGrief);
            }
        }
        helper.succeed();
    }

    private static void wakeFriends(GameTestHelper helper, Mode mode, boolean griefing) {
        try (Stage stage = new Stage(helper)) {
            BlockPos infested = stage.at(2, 0, 0);
            stage.set(infested, Blocks.INFESTED_STONE);
            Silverfish silverfish = stage.spawn(EntityType.SILVERFISH, stage.feet);
            Goal wake = goal(helper, silverfish, "SilverfishWakeUpFriendsGoal");
            String when = mode + ", griefing " + griefing;
            try (Seen seen = new Seen(hooks(helper), mode)) {
                silverfish.hurt(stage.level.damageSources().magic(), 0.5F);
                require(helper, wake.canUse(), "the goal was not woken");
                for (int i = 0; i < 40 && wake.canUse(); i++) {
                    wake.tick();
                }
                BlockState expected =
                        mode == Mode.REFUSE
                                ? Blocks.INFESTED_STONE.defaultBlockState()
                                : griefing
                                        ? Blocks.AIR.defaultBlockState()
                                        : Blocks.STONE.defaultBlockState();
                require(
                        helper,
                        stage.get(infested).equals(expected),
                        when + ": " + stage.get(infested));
                require(
                        helper,
                        seen.total() == (mode == Mode.NONE ? 0 : 1),
                        when + ": " + seen.counts());
                if (mode != Mode.NONE) {
                    requireChange(
                            helper,
                            seen.changes.get(0),
                            silverfish,
                            infested,
                            griefing ? "minecraft:air" : "minecraft:stone");
                }
            }
        }
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aSilverfishHidesOnlyWhenAllowed(GameTestHelper helper) {
        for (Mode mode : Mode.values()) {
            try (Stage stage = new Stage(helper)) {
                for (BlockPos pos :
                        BlockPos.betweenClosed(stage.at(-1, 0, -1), stage.at(1, 1, 1))) {
                    if (!pos.equals(stage.feet)) {
                        stage.set(pos.immutable(), Blocks.STONE);
                    }
                }
                Silverfish silverfish = stage.spawn(EntityType.SILVERFISH, stage.feet);
                Goal merge = goal(helper, silverfish, "SilverfishMergeWithStoneGoal");
                try (Seen seen = new Seen(hooks(helper), mode)) {
                    until(
                            () -> {
                                if (merge.canUse()) {
                                    merge.start();
                                }
                            },
                            () -> silverfish.isRemoved() || seen.total() >= 3);
                    if (mode == Mode.REFUSE) {
                        require(helper, !silverfish.isRemoved(), "it hid");
                        require(helper, seen.changes.size() >= 3, seen.counts());
                        for (EntityBlockChange e : seen.changes) {
                            BlockPos pos =
                                    new BlockPos(
                                            e.position().x(), e.position().y(), e.position().z());
                            require(helper, stage.get(pos).is(Blocks.STONE), "a block changed");
                            requireChange(helper, e, silverfish, pos, "minecraft:infested_stone");
                        }
                    } else {
                        require(helper, silverfish.isRemoved(), mode + ": it never hid");
                        require(
                                helper,
                                seen.changes.size() == (mode == Mode.ALLOW ? 1 : 0),
                                mode + ": " + seen.counts());
                    }
                }
            }
        }
        helper.succeed();
    }

    // --- rabbit, sheep, fox ------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void aRabbitEatsCarrotsOnlyWhenAllowed(GameTestHelper helper) {
        for (Mode mode : Mode.values()) {
            try (Stage stage = new Stage(helper)) {
                BlockPos carrot = stage.at(0, 0, 0);
                stage.set(carrot.below(), Blocks.FARMLAND);
                CarrotBlock block = (CarrotBlock) Blocks.CARROTS;
                BlockState grown = block.getStateForAge(block.getMaxAge());
                stage.set(carrot, grown);
                Rabbit rabbit = stage.spawn(EntityType.RABBIT, carrot);
                Goal raid = goal(helper, rabbit, "RaidGardenGoal");
                try (Seen seen = new Seen(hooks(helper), mode)) {
                    require(helper, raid.canUse(), "the rabbit found no carrot");
                    raid.start();
                    raid.tick();
                    raid.tick();
                    int age = stage.get(carrot).getValue(CarrotBlock.AGE);
                    require(
                            helper,
                            age == block.getMaxAge() - (mode == Mode.REFUSE ? 0 : 1),
                            mode + ": age " + age);
                    require(
                            helper,
                            seen.total() == (mode == Mode.NONE ? 0 : 1),
                            mode + ": " + seen.counts());
                    if (mode != Mode.NONE) {
                        requireChange(
                                helper,
                                seen.changes.get(0),
                                rabbit,
                                carrot,
                                "minecraft:carrots[age=" + (block.getMaxAge() - 1));
                        require(helper, raid.canContinueToUse() == false, "the goal did not end");
                    }
                }
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aBurningEntityMeltsPowderSnowOnlyWhenAllowed(GameTestHelper helper) {
        for (Mode mode : Mode.values()) {
            try (Stage stage = new Stage(helper)) {
                stage.set(stage.feet, Blocks.POWDER_SNOW);
                Cow cow = stage.spawn(EntityType.COW, stage.feet);
                cow.setRemainingFireTicks(100);
                try (Seen seen = new Seen(hooks(helper), mode)) {
                    stage.get(stage.feet).entityInside(stage.level, stage.feet, cow);
                    require(
                            helper,
                            stage.get(stage.feet).is(Blocks.POWDER_SNOW) == (mode == Mode.REFUSE),
                            mode + ": " + stage.get(stage.feet));
                    require(
                            helper,
                            seen.total() == (mode == Mode.NONE ? 0 : 1),
                            mode + ": " + seen.counts());
                    if (mode != Mode.NONE) {
                        requireChange(
                                helper, seen.changes.get(0), cow, stage.feet, "minecraft:air");
                    }
                }
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aWaterBottlePutsOutFiresOnlyWhenAllowed(GameTestHelper helper) {
        for (Mode mode : Mode.values()) {
            try (Stage stage = new Stage(helper)) {
                BlockPos fire = stage.feet;
                BlockPos candle = stage.at(1, 0, 0);
                BlockPos campfire = stage.at(-1, 0, 0);
                stage.set(fire, Blocks.FIRE);
                stage.set(
                        candle,
                        Blocks.CANDLE.defaultBlockState().setValue(BlockStateProperties.LIT, true));
                stage.set(campfire, Blocks.CAMPFIRE);
                ThrownPotion potion = new ThrownPotion(EntityType.POTION, stage.level);
                potion.setItem(PotionContents.createItemStack(Items.SPLASH_POTION, Potions.WATER));
                potion.moveTo(fire.getX() + 0.5, fire.getY() + 1.5, fire.getZ() + 0.5, 0, 90);
                potion.setDeltaMovement(0, -0.5, 0);
                try (Seen seen = new Seen(hooks(helper), mode)) {
                    for (int i = 0; i < 8 && !potion.isRemoved(); i++) {
                        potion.tick();
                    }
                    require(helper, potion.isRemoved(), "the potion did not break");
                    boolean kept = mode == Mode.REFUSE;
                    require(helper, stage.get(fire).is(Blocks.FIRE) == kept, mode + ": fire");
                    require(
                            helper,
                            stage.get(candle).getValue(BlockStateProperties.LIT) == kept,
                            mode + ": candle");
                    require(
                            helper,
                            stage.get(campfire).getValue(BlockStateProperties.LIT) == kept,
                            mode + ": campfire");
                    require(
                            helper,
                            seen.total() == (mode == Mode.NONE ? 0 : 3),
                            mode + ": " + seen.counts());
                }
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aSheepEatsOnlyWhenAllowed(GameTestHelper helper) {
        for (Mode mode : Mode.values()) {
            for (boolean plant : new boolean[] {true, false}) {
                try (Stage stage = new Stage(helper)) {
                    BlockPos target = plant ? stage.feet : stage.feet.below();
                    stage.set(stage.feet.below(), Blocks.GRASS_BLOCK);
                    if (plant) {
                        stage.set(stage.feet, Blocks.SHORT_GRASS);
                    }
                    Block before = stage.get(target).getBlock();
                    Sheep sheep = stage.spawn(EntityType.SHEEP, stage.feet);
                    sheep.setSheared(true);
                    Goal eat = goal(helper, sheep, "EatBlockGoal");
                    String when = mode + (plant ? " plant" : " grass block");
                    try (Seen seen = new Seen(hooks(helper), mode)) {
                        eat.start();
                        for (int i = 0; i < 40; i++) {
                            eat.tick();
                        }
                        require(
                                helper,
                                stage.get(target).is(before) == (mode == Mode.REFUSE),
                                when + ": " + stage.get(target));
                        require(helper, !sheep.isSheared(), when + ": not fed");
                        require(
                                helper,
                                seen.total() == (mode == Mode.NONE ? 0 : 1),
                                when + ": " + seen.counts());
                        if (mode != Mode.NONE) {
                            requireChange(
                                    helper,
                                    seen.changes.get(0),
                                    sheep,
                                    target,
                                    plant ? "minecraft:air" : "minecraft:dirt");
                        }
                    }
                }
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aFoxPicksBerriesOnlyWhenAllowed(GameTestHelper helper) {
        BlockState bush =
                Blocks.SWEET_BERRY_BUSH.defaultBlockState().setValue(SweetBerryBushBlock.AGE, 3);
        BlockState vine = Blocks.CAVE_VINES.defaultBlockState().setValue(CaveVines.BERRIES, true);
        for (Mode mode : Mode.values()) {
            for (BlockState berries : List.of(bush, vine)) {
                try (Stage stage = new Stage(helper)) {
                    BlockPos pos = stage.at(1, 0, 0);
                    stage.set(pos.below(), Blocks.GRASS_BLOCK);
                    if (berries == vine) {
                        stage.set(pos.above(), Blocks.STONE);
                    }
                    stage.set(pos, berries);
                    Fox fox = stage.spawn(EntityType.FOX, stage.feet);
                    Goal eat = goal(helper, fox, "FoxEatBerriesGoal");
                    String when = mode + " " + berries.getBlock();
                    try (Seen seen = new Seen(hooks(helper), mode)) {
                        require(helper, eat.canUse(), when + ": the fox found nothing");
                        eat.start();
                        until(eat::tick, () -> stage.get(pos) != berries || seen.total() > 0);
                        require(
                                helper,
                                (stage.get(pos) == berries) == (mode == Mode.REFUSE),
                                when + ": " + stage.get(pos));
                        require(
                                helper,
                                seen.total() == (mode == Mode.NONE ? 0 : 1),
                                when + ": " + seen.counts());
                        if (mode != Mode.NONE) {
                            requireChange(
                                    helper,
                                    seen.changes.get(0),
                                    fox,
                                    pos,
                                    berries == vine
                                            ? "minecraft:cave_vines["
                                            : "minecraft:sweet_berry_bush[age=1]");
                        }
                    }
                }
            }
        }
        helper.succeed();
    }

    // --- villager ----------------------------------------------------------------------------

    private static Villager farmer(Stage stage, BlockPos at) {
        Villager villager = stage.spawn(EntityType.VILLAGER, at);
        villager.setVillagerData(
                villager.getVillagerData().setProfession(VillagerProfession.FARMER));
        villager.getBrain()
                .setMemory(
                        MemoryModuleType.SECONDARY_JOB_SITE,
                        List.of(GlobalPos.of(stage.level.dimension(), at.below())));
        return villager;
    }

    private static void farm(GameTestHelper helper, Stage stage, Villager villager) {
        var behavior = new net.minecraft.world.entity.ai.behavior.HarvestFarmland();
        long time = stage.level.getGameTime() + 1000;
        require(helper, behavior.tryStart(stage.level, villager, time), "the farmer found no work");
        behavior.tickOrStop(stage.level, villager, time + 1);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aFarmerHarvestsOnlyWhenAllowed(GameTestHelper helper) {
        CropBlock wheat = (CropBlock) Blocks.WHEAT;
        for (Mode mode : Mode.values()) {
            try (Stage stage = new Stage(helper)) {
                BlockPos crop = stage.feet;
                stage.set(crop.below(), Blocks.FARMLAND);
                stage.set(crop, wheat.getStateForAge(wheat.getMaxAge()));
                Villager villager = farmer(stage, crop);
                try (Seen seen = new Seen(hooks(helper), mode)) {
                    farm(helper, stage, villager);
                    require(
                            helper,
                            stage.get(crop).is(Blocks.WHEAT) == (mode == Mode.REFUSE),
                            mode + ": " + stage.get(crop));
                    require(
                            helper,
                            seen.total() == (mode == Mode.NONE ? 0 : 1),
                            mode + ": " + seen.counts());
                    if (mode != Mode.NONE) {
                        requireChange(helper, seen.changes.get(0), villager, crop, "minecraft:air");
                    }
                }
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aFarmerPlantsOnlyWhenAllowed(GameTestHelper helper) {
        for (Mode mode : Mode.values()) {
            try (Stage stage = new Stage(helper)) {
                BlockPos crop = stage.feet;
                stage.set(crop.below(), Blocks.FARMLAND);
                Villager villager = farmer(stage, crop);
                villager.getInventory().setItem(0, new ItemStack(Items.WHEAT_SEEDS, 2));
                villager.getInventory().setItem(1, new ItemStack(Items.CARROT, 2));
                try (Seen seen = new Seen(hooks(helper), mode)) {
                    farm(helper, stage, villager);
                    int seeds = villager.getInventory().getItem(0).getCount();
                    int carrots = villager.getInventory().getItem(1).getCount();
                    if (mode == Mode.REFUSE) {
                        require(helper, stage.get(crop).isAir(), "planted: " + stage.get(crop));
                        require(helper, seeds == 2 && carrots == 2, "a seed was used");
                        // The next slot is tried after a refusal.
                        require(helper, seen.changes.size() == 2, seen.counts());
                        requireChange(
                                helper, seen.changes.get(0), villager, crop, "minecraft:wheat");
                        requireChange(
                                helper, seen.changes.get(1), villager, crop, "minecraft:carrots");
                    } else {
                        require(helper, stage.get(crop).is(Blocks.WHEAT), "not planted");
                        require(helper, seeds == 1 && carrots == 2, "wrong seeds used");
                        require(
                                helper,
                                seen.total() == (mode == Mode.NONE ? 0 : 1),
                                mode + ": " + seen.counts());
                    }
                }
            }
        }
        helper.succeed();
    }

    // --- turtle eggs -------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void eggsAreTrampledOnlyWhenAllowed(GameTestHelper helper) {
        for (Mode mode : Mode.values()) {
            try (Stage stage = new Stage(helper)) {
                BlockPos egg = stage.feet;
                stage.set(
                        egg,
                        Blocks.TURTLE_EGG.defaultBlockState().setValue(TurtleEggBlock.EGGS, 4));
                Cow cow = stage.spawn(EntityType.COW, stage.at(2, 0, 0));
                try (Seen seen = new Seen(hooks(helper), mode)) {
                    until(
                            () -> {
                                BlockState state = stage.get(egg);
                                state.getBlock().fallOn(stage.level, state, egg, cow, 1);
                            },
                            () ->
                                    seen.total() >= 3
                                            || stage.get(egg).getValue(TurtleEggBlock.EGGS) < 4);
                    int left = stage.get(egg).getValue(TurtleEggBlock.EGGS);
                    require(helper, left == (mode == Mode.REFUSE ? 4 : 3), mode + ": " + left);
                    require(helper, seen.changes.isEmpty(), "a change event for an egg");
                    if (mode == Mode.REFUSE) {
                        require(
                                helper,
                                seen.uses.size() >= 3
                                        && at(seen.uses.get(0).position()).equals(at(egg))
                                        && seen.uses.get(0).entity().uuid().equals(cow.getUUID()),
                                seen.counts());
                    }
                }
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aZombieStampsAnEggAwayOnlyWhenAllowed(GameTestHelper helper) {
        for (Mode mode : Mode.values()) {
            try (Stage stage = new Stage(helper)) {
                BlockPos egg = stage.feet;
                stage.set(egg, Blocks.TURTLE_EGG);
                Zombie zombie = stage.spawn(EntityType.ZOMBIE, egg);
                Goal stamp = goal(helper, zombie, "ZombieAttackTurtleEggGoal");
                try (Seen seen = new Seen(hooks(helper), mode)) {
                    until(() -> {}, () -> stamp.canUse());
                    stamp.start();
                    zombie.moveTo(egg.getX() + 0.5, egg.getY() + 0.5, egg.getZ() + 0.5);
                    for (int i = 0; i < 70; i++) {
                        stamp.tick();
                        // Half a block up: within the reach of the goal, and still in the egg.
                        zombie.moveTo(egg.getX() + 0.5, egg.getY() + 0.5, egg.getZ() + 0.5);
                    }
                    require(
                            helper,
                            stage.get(egg).is(Blocks.TURTLE_EGG) == (mode == Mode.REFUSE),
                            mode + ": " + stage.get(egg));
                    if (mode == Mode.REFUSE) {
                        require(
                                helper,
                                seen.uses.size() > 1
                                        && seen.changes.isEmpty()
                                        && at(seen.uses.get(0).position()).equals(at(egg)),
                                seen.counts());
                    } else {
                        require(
                                helper,
                                seen.total() == (mode == Mode.NONE ? 0 : 1),
                                mode + ": " + seen.counts());
                    }
                }
            }
        }
        helper.succeed();
    }

    // --- forms -------------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void aSnowGolemLaysSnowOnlyWhenAllowed(GameTestHelper helper) {
        for (Mode mode : Mode.values()) {
            try (Stage stage = new Stage(helper)) {
                SnowGolem golem = stage.spawn(EntityType.SNOW_GOLEM, stage.feet);
                golem.setNoAi(true);
                try (Seen seen = new Seen(hooks(helper), mode)) {
                    golem.aiStep();
                    require(
                            helper,
                            stage.get(stage.feet).is(Blocks.SNOW) == (mode != Mode.REFUSE),
                            mode + ": " + stage.get(stage.feet));
                    // Four asks while refused, one per corner; after the first snow no air.
                    int expected = mode == Mode.REFUSE ? 4 : mode == Mode.ALLOW ? 1 : 0;
                    require(helper, seen.forms.size() == expected, mode + ": " + seen.counts());
                    if (mode != Mode.NONE) {
                        require(
                                helper,
                                seen.forms.get(0).entity().uuid().equals(golem.getUUID())
                                        && seen.forms
                                                .get(0)
                                                .newState()
                                                .startsWith("minecraft:snow"),
                                "wrong form");
                    }
                }
            }
        }
        try (Stage stage = new Stage(helper)) {
            SnowGolem golem = stage.spawn(EntityType.SNOW_GOLEM, stage.feet);
            golem.setNoAi(true);
            try (Seen seen = new Seen(hooks(helper), Mode.ALLOW)) {
                seen.editor = e -> e.newState("minecraft:torch");
                golem.aiStep();
                require(
                        helper,
                        stage.get(stage.feet).is(Blocks.TORCH),
                        "the replaced state: " + stage.get(stage.feet));
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aWitherRoseGrowsOnlyWhenAllowed(GameTestHelper helper) {
        for (Mode mode : Mode.values()) {
            witherRose(helper, mode, false);
        }
        witherRose(helper, Mode.ALLOW, true);
        helper.succeed();
    }

    private static void witherRose(GameTestHelper helper, Mode mode, boolean edit) {
        try (Stage stage = new Stage(helper)) {
            stage.set(stage.feet.below(), Blocks.GRASS_BLOCK);
            WitherBoss wither = EntityType.WITHER.create(stage.level);
            Cow cow = stage.spawn(EntityType.COW, stage.feet);
            cow.setBaby(true);
            try (Seen seen = new Seen(hooks(helper), mode)) {
                if (edit) {
                    seen.editor = e -> e.newState("minecraft:poppy");
                }
                cow.setLastHurtByMob(wither);
                cow.die(stage.level.damageSources().mobAttack(wither));
                Block expected =
                        edit ? Blocks.POPPY : mode == Mode.REFUSE ? Blocks.AIR : Blocks.WITHER_ROSE;
                require(
                        helper,
                        stage.get(stage.feet).is(expected),
                        mode + ": " + stage.get(stage.feet));
                long roses =
                        stage.items().stream()
                                .filter(i -> i.getItem().is(Items.WITHER_ROSE))
                                .count();
                require(helper, roses == (mode == Mode.REFUSE ? 1 : 0), mode + ": " + roses);
                if (mode != Mode.NONE) {
                    require(
                            helper,
                            seen.forms.size() == 1
                                    && seen.forms.get(0).entity().uuid().equals(cow.getUUID()),
                            seen.counts());
                }
            }
        }
    }

    private static ReplaceDisk frost() {
        return new ReplaceDisk(
                LevelBasedValue.constant(1),
                LevelBasedValue.constant(1),
                Vec3i.ZERO,
                Optional.empty(),
                BlockStateProvider.simple(Blocks.FROSTED_ICE),
                Optional.empty());
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void enchantmentBlocksFormOnlyWhenAllowed(GameTestHelper helper) {
        ReplaceBlock one =
                new ReplaceBlock(
                        Vec3i.ZERO,
                        Optional.empty(),
                        BlockStateProvider.simple(Blocks.FROSTED_ICE),
                        Optional.empty());
        for (Mode mode : Mode.values()) {
            for (boolean disk : new boolean[] {true, false}) {
                try (Stage stage = new Stage(helper)) {
                    BlockPos pos = stage.at(2, 0, 0);
                    Cow cow = stage.spawn(EntityType.COW, stage.feet);
                    String when = mode + (disk ? " disk" : " block");
                    try (Seen seen = new Seen(hooks(helper), mode)) {
                        for (int i = 0; i < 2; i++) {
                            apply(stage, disk, one, cow, pos);
                        }
                        require(
                                helper,
                                stage.get(pos).is(Blocks.FROSTED_ICE) == (mode != Mode.REFUSE),
                                when + ": " + stage.get(pos));
                        // Once the ice is there, nothing would change and nobody is asked again.
                        int expected = mode == Mode.REFUSE ? 2 : mode == Mode.ALLOW ? 1 : 0;
                        require(helper, seen.forms.size() == expected, when + ": " + seen.counts());
                        if (mode != Mode.NONE) {
                            EntityBlockForm form = seen.forms.get(0);
                            require(
                                    helper,
                                    at(form.position()).equals(at(pos))
                                            && form.entity().uuid().equals(cow.getUUID())
                                            && form.newState().startsWith("minecraft:frosted_ice"),
                                    when + ": " + form.newState());
                        }
                    }
                }
            }
        }
        for (boolean disk : new boolean[] {true, false}) {
            try (Stage stage = new Stage(helper)) {
                BlockPos pos = stage.at(2, 0, 0);
                Cow cow = stage.spawn(EntityType.COW, stage.feet);
                try (Seen seen = new Seen(hooks(helper), Mode.ALLOW)) {
                    seen.editor = e -> e.newState("minecraft:glass");
                    apply(stage, disk, one, cow, pos);
                    require(helper, stage.get(pos).is(Blocks.GLASS), "" + stage.get(pos));
                }
            }
        }
        helper.succeed();
    }

    private static void apply(
            Stage stage, boolean disk, ReplaceBlock one, LivingEntity entity, BlockPos pos) {
        // A radius of one reaches only the block the effect is at.
        if (disk) {
            frost().apply(stage.level, 1, null, entity, Vec3.atBottomCenterOf(pos));
        } else {
            one.apply(stage.level, 1, null, entity, Vec3.atBottomCenterOf(pos));
        }
    }
}
