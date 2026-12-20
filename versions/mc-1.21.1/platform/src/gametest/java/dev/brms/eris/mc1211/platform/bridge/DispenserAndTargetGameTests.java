// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockDispense;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.Vec3d;
import dev.brms.eris.mc1211.platform.DispenserMixinSupport;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.TestModEntities;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DefaultDispenseItemBehavior;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * In-game tests of ADR-027: the mob target, AI and leash members (a vanilla mob and a mod-style
 * subclass, with and without a {@code LivingChangeTargetEvent} veto), the dispenser block source of
 * a dispensed projectile, and {@code BlockDispenseEvent} (cancel, item replacement, velocity, and
 * the no-listener path), together with the proof that the Mixins applied.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class DispenserAndTargetGameTests {

    private DispenserAndTargetGameTests() {}

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        // Other tests build and close private bridges, which replace the shared handler; the
        // service's own bridge is the one a server with plugins has.
        DispenserMixinSupport.handler(bridge.mcBlocks().hooksImpl());
        return bridge;
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    // ---- target, AI, leash ----------------------------------------------------------------

    @GameTest(template = "empty")
    public static void aMobTakesATargetWithoutAVetoAndKeepsItWhenSetAgain(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        var cow = helper.spawn(EntityType.COW, 4, 2, 4);
        List<Mob> mobs =
                List.of(
                        helper.spawn(EntityType.ZOMBIE, 2, 2, 2),
                        helper.spawn(TestModEntities.GRUMBLER, 3, 2, 2));
        LivingEntityBridge target = bridge.living(cow);
        AtomicInteger events = new AtomicInteger();
        Consumer<LivingChangeTargetEvent> counter = event -> events.incrementAndGet();
        NeoForge.EVENT_BUS.addListener(
                EventPriority.LOWEST, false, LivingChangeTargetEvent.class, counter);
        try {
            for (Mob mob : mobs) {
                LivingEntityBridge view = bridge.living(mob);
                String name = mob.getType().toShortString();
                require(helper, view.target().isEmpty(), name + " starts without a target");
                int before = events.get();
                view.setTarget(target);
                require(helper, mob.getTarget() == cow, name + " game target");
                require(helper, view.target().isPresent(), name + " bridge target");
                require(helper, view.target().get().equals(target), name + " same entity");
                require(helper, events.get() == before + 1, name + " the game event fired once");
                // Paper's early exit: the same target again does not call the game.
                view.setTarget(target);
                require(helper, events.get() == before + 1, name + " no second game call");
                view.setTarget(null);
                require(
                        helper,
                        mob.getTarget() == null && view.target().isEmpty(),
                        name + " cleared");
            }
        } finally {
            NeoForge.EVENT_BUS.unregister(counter);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aModVetoOnTheTargetIsAResultNotAnError(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        var cow = helper.spawn(EntityType.COW, 4, 2, 4);
        var grumbler = helper.spawn(TestModEntities.GRUMBLER, 3, 2, 2);
        var zombie = helper.spawn(EntityType.ZOMBIE, 2, 2, 2);
        Consumer<LivingChangeTargetEvent> veto =
                event -> {
                    if (event.getEntity() instanceof TestModEntities.Grumbler) {
                        event.setCanceled(true);
                    }
                };
        NeoForge.EVENT_BUS.addListener(
                EventPriority.NORMAL, false, LivingChangeTargetEvent.class, veto);
        try {
            LivingEntityBridge target = bridge.living(cow);
            bridge.living(grumbler).setTarget(target);
            require(helper, grumbler.getTarget() == null, "the mod's veto holds");
            require(helper, bridge.living(grumbler).target().isEmpty(), "getTarget shows the veto");
            bridge.living(zombie).setTarget(target);
            require(helper, zombie.getTarget() == cow, "another mob is unaffected");
        } finally {
            NeoForge.EVENT_BUS.unregister(veto);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aDeadOrRemovedTargetIsStoredAsPaperDoes(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        var cow = helper.spawn(EntityType.COW, 4, 2, 4);
        var zombie = helper.spawn(EntityType.ZOMBIE, 2, 2, 2);
        LivingEntityBridge target = bridge.living(cow);
        cow.discard();
        bridge.living(zombie).setTarget(target);
        require(helper, zombie.getTarget() == cow, "a removed target is stored");
        require(helper, bridge.living(zombie).target().isPresent(), "and read back");
        // A non-mob has nothing to target with.
        var stand = helper.spawn(EntityType.ARMOR_STAND, 6, 2, 2);
        bridge.living(stand).setTarget(target);
        require(helper, bridge.living(stand).target().isEmpty(), "an armor stand has no target");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void setAiSwitchesTheGameFlagOnVanillaAndModMobs(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        for (Mob mob :
                List.of(
                        helper.spawn(EntityType.ZOMBIE, 2, 2, 2),
                        helper.spawn(TestModEntities.GRUMBLER, 3, 2, 2),
                        helper.spawn(TestModEntities.HOUND, 4, 2, 2))) {
            LivingEntityBridge view = bridge.living(mob);
            String name = mob.getType().toShortString();
            require(helper, view.hasAi() && !mob.isNoAi(), name + " has AI");
            view.setAi(false);
            require(helper, mob.isNoAi() && !view.hasAi(), name + " AI off");
            view.setAi(true);
            require(helper, !mob.isNoAi() && view.hasAi(), name + " AI on");
        }
        var stand = helper.spawn(EntityType.ARMOR_STAND, 6, 2, 2);
        LivingEntityBridge standView = bridge.living(stand);
        standView.setAi(false);
        require(helper, !standView.hasAi(), "a non-mob never has AI");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aLeashIsSetAndClearedAsPaperLeashableDoes(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        var cow = helper.spawn(EntityType.COW, 2, 2, 2);
        var holder = helper.spawn(EntityType.ZOMBIE, 5, 2, 2);
        EntityBridge view = bridge.entity(cow);
        EntityBridge holderView = bridge.entity(holder);
        require(helper, !view.leashed() && view.leashHolder().isEmpty(), "not leashed");
        require(helper, !view.setLeashHolder(null), "clearing nothing answers false");

        require(helper, view.setLeashHolder(holderView), "leashed to a mob");
        require(helper, cow.isLeashed() && cow.getLeashHolder() == holder, "the game agrees");
        require(helper, view.leashed(), "bridge leashed");
        require(helper, view.leashHolder().equals(java.util.Optional.of(holderView)), "holder");

        var other = helper.spawn(EntityType.PIG, 6, 2, 2);
        require(helper, view.setLeashHolder(bridge.entity(other)), "re-leashed to another holder");
        require(helper, cow.getLeashHolder() == other, "the holder changed");

        require(helper, view.setLeashHolder(null), "cleared");
        require(helper, !cow.isLeashed() && !view.leashed(), "no longer leashed");
        require(helper, !view.setLeashHolder(null), "clearing again answers false");

        other.discard();
        require(helper, !view.setLeashHolder(bridge.entity(other)), "a dead holder answers false");

        var stand = helper.spawn(EntityType.ARMOR_STAND, 6, 2, 4);
        require(helper, !bridge.entity(stand).setLeashHolder(holderView), "not leashable");
        require(helper, !bridge.entity(stand).leashed(), "an armor stand is never leashed");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void theWritesRefuseToRunOffTheServerThread(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        var zombie = helper.spawn(EntityType.ZOMBIE, 2, 2, 2);
        LivingEntityBridge view = bridge.living(zombie);
        Throwable[] thrown = new Throwable[3];
        Thread thread =
                new Thread(() -> {
                    try {
                        view.setLeashHolder(null);
                    } catch (Throwable t) {
                        thrown[0] = t;
                    }
                    try {
                        view.setTarget(null);
                    } catch (Throwable t) {
                        thrown[1] = t;
                    }
                    try {
                        view.setAi(false);
                    } catch (Throwable t) {
                        thrown[2] = t;
                    }
                });
        thread.start();
        try {
            thread.join(5000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        require(
                helper,
                thrown[0] instanceof IllegalStateException e0
                        && e0.getMessage().equals("Asynchronous leash!"),
                "leash: " + thrown[0]);
        require(
                helper,
                thrown[1] instanceof IllegalStateException e1
                        && e1.getMessage().equals("Asynchronous mob target!"),
                "target: " + thrown[1]);
        require(
                helper,
                thrown[2] instanceof IllegalStateException e2
                        && e2.getMessage().equals("Asynchronous mob AI!"),
                "AI: " + thrown[2]);
        require(helper, !zombie.isNoAi(), "the game was not touched");
        helper.succeed();
    }

    // ---- dispenser ------------------------------------------------------------------------

    /** Counts what a dispense behaviour is asked to do. */
    private static final class Counting extends DefaultDispenseItemBehavior {
        final AtomicInteger executed = new AtomicInteger();
        final AtomicInteger sounds = new AtomicInteger();
        final AtomicInteger animations = new AtomicInteger();

        @Override
        protected ItemStack execute(BlockSource source, ItemStack stack) {
            executed.incrementAndGet();
            stack.shrink(1);
            return stack;
        }

        @Override
        protected void playSound(BlockSource source) {
            sounds.incrementAndGet();
        }

        @Override
        protected void playAnimation(BlockSource source, Direction direction) {
            animations.incrementAndGet();
        }
    }

    private static BlockPos placeDispenser(
            GameTestHelper helper, net.minecraft.world.level.block.Block block, ItemStack stack) {
        BlockPos relative = new BlockPos(2, 2, 2);
        helper.setBlock(
                relative,
                block.defaultBlockState().setValue(DispenserBlock.FACING, Direction.EAST));
        BlockPos absolute = helper.absolutePos(relative);
        ((DispenserBlockEntity) helper.getLevel().getBlockEntity(absolute)).setItem(0, stack);
        return absolute;
    }

    // The ids of the projectiles and item entities that already stood around a dispenser when it
    // was last triggered. Test bodies are synchronous (no tick runs between the dispense and the
    // assertions), so whatever appears afterwards was spawned by that dispense; an arrow in flight
    // from another test, or an item it left behind, was there before and is not the dispenser's.
    // Main thread only, like every test body.
    private static java.util.Set<Integer> before = java.util.Set.of();

    private static void dispense(GameTestHelper helper, BlockPos pos) {
        var level = helper.getLevel();
        java.util.Set<Integer> ids = new java.util.HashSet<>();
        AABB box = new AABB(pos).inflate(REACH);
        level.getEntitiesOfClass(Projectile.class, box).forEach(e -> ids.add(e.getId()));
        level.getEntitiesOfClass(ItemEntity.class, box).forEach(e -> ids.add(e.getId()));
        before = ids;
        level.getBlockState(pos).tick(level, pos, level.random);
    }

    private static ItemStack slot(GameTestHelper helper, BlockPos pos) {
        return ((DispenserBlockEntity) helper.getLevel().getBlockEntity(pos)).getItem(0);
    }

    // Everything a dispense spawns appears within a block and a half of the dispenser in the same
    // tick (it is synchronous).
    private static final double REACH = 1.5;

    private static List<Projectile> projectiles(GameTestHelper helper, BlockPos pos) {
        return helper
                .getLevel()
                .getEntitiesOfClass(Projectile.class, new AABB(pos).inflate(REACH))
                .stream()
                .filter(entity -> !before.contains(entity.getId()))
                .toList();
    }

    private static String describe(List<? extends net.minecraft.world.entity.Entity> found) {
        StringBuilder text = new StringBuilder();
        for (var entity : found) {
            text.append(entity.getType())
                    .append(" at ")
                    .append(entity.blockPosition())
                    .append(" age ")
                    .append(entity.tickCount)
                    .append(" motion ")
                    .append(entity.getDeltaMovement())
                    .append("; ");
        }
        return text.toString();
    }

    private static List<ItemEntity> items(GameTestHelper helper, BlockPos pos) {
        return helper
                .getLevel()
                .getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(REACH))
                .stream()
                .filter(entity -> !before.contains(entity.getId()))
                .toList();
    }

    private static void discardAround(GameTestHelper helper, BlockPos pos) {
        projectiles(helper, pos).forEach(net.minecraft.world.entity.Entity::discard);
        items(helper, pos).forEach(net.minecraft.world.entity.Entity::discard);
    }

    private static String worldKey(GameTestHelper helper) {
        return helper.getLevel().dimension().location().toString();
    }

    @GameTest(template = "empty")
    public static void theDispenserMixinsWereApplied(GameTestHelper helper) {
        require(helper, MixinAudit.isApplied("ProjectileDispenseBehaviorMixin"), "projectile");
        require(helper, MixinAudit.isApplied("DispenserMixin"), "dispenser");
        require(helper, MixinAudit.isApplied("DefaultDispenseItemBehaviorAccess"), "invoker");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aDispensedProjectileRecordsItsDispenser(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        for (Item item : List.of(Items.ARROW, Items.FIRE_CHARGE, Items.SNOWBALL)) {
            BlockPos pos = placeDispenser(helper, Blocks.DISPENSER, new ItemStack(item, 3));
            dispense(helper, pos);
            List<Projectile> fired = projectiles(helper, pos);
            require(helper, fired.size() == 1, item + " fired one projectile: " + fired.size());
            require(helper, slot(helper, pos).getCount() == 2, item + " consumed one");
            EntityBridge view = bridge.entity(fired.get(0));
            BlockRef expected =
                    new BlockRef(
                            worldKey(helper), new BlockCoord(pos.getX(), pos.getY(), pos.getZ()));
            require(
                    helper,
                    view.shooterBlock().equals(java.util.Optional.of(expected)),
                    item + " block source: " + view.shooterBlock());
            require(helper, view.shooterUuid().isEmpty(), item + " has no entity shooter");
            view.setShooter(null);
            require(helper, view.shooterBlock().isEmpty(), item + " setShooter clears the block");
            discardAround(helper, pos);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void withNoListenerTheDispenseIsTheVanillaOne(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Counting counting = new Counting();
        DispenserBlock.DISPENSER_REGISTRY.put(Items.STICK, counting);
        DispenserMixinSupport.Handler installed = DispenserMixinSupport.handler();
        try {
            for (boolean handler : new boolean[] {true, false}) {
                DispenserMixinSupport.handler(handler ? installed : null);
                BlockPos pos =
                        placeDispenser(helper, Blocks.DISPENSER, new ItemStack(Items.ARROW, 3));
                dispense(helper, pos);
                List<Projectile> fired = projectiles(helper, pos);
                require(helper, fired.size() == 1, "an arrow flies (handler " + handler + ")");
                require(helper, slot(helper, pos).getCount() == 2, "one consumed");
                require(
                        helper,
                        fired.get(0).getDeltaMovement().x > 0.5,
                        "it flies east: " + fired.get(0).getDeltaMovement());
                require(
                        helper,
                        bridge.entity(fired.get(0)).shooterBlock().isPresent() == handler,
                        "the source is recorded only while a handler is installed");
                discardAround(helper, pos);

                // A fire charge is another projectile behaviour, a water bucket the optional
                // behaviour that changes the block in front of the dispenser.
                BlockPos fire =
                        placeDispenser(
                                helper, Blocks.DISPENSER, new ItemStack(Items.FIRE_CHARGE, 3));
                dispense(helper, fire);
                require(helper, projectiles(helper, fire).size() == 1, "a fireball flies");
                require(helper, slot(helper, fire).getCount() == 2, "one charge consumed");
                discardAround(helper, fire);
                BlockPos water =
                        placeDispenser(helper, Blocks.DISPENSER, new ItemStack(Items.WATER_BUCKET));
                BlockPos front = water.east();
                helper.getLevel().setBlockAndUpdate(front, Blocks.AIR.defaultBlockState());
                dispense(helper, water);
                require(
                        helper,
                        helper.getLevel().getBlockState(front).is(Blocks.WATER),
                        "the bucket poured (handler " + handler + ")");
                require(helper, slot(helper, water).is(Items.BUCKET), "an empty bucket is left");
                helper.getLevel().setBlockAndUpdate(front, Blocks.AIR.defaultBlockState());

                int before = counting.executed.get();
                BlockPos plain =
                        placeDispenser(helper, Blocks.DISPENSER, new ItemStack(Items.STICK, 3));
                dispense(helper, plain);
                require(helper, counting.executed.get() == before + 1, "the behaviour ran once");
                require(helper, slot(helper, plain).getCount() == 2, "the plain item consumed one");
            }
        } finally {
            DispenserMixinSupport.handler(installed);
            DispenserBlock.DISPENSER_REGISTRY.remove(Items.STICK);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aCancelledDispenseKeepsTheStackTheClickAndTheAnimation(
            GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Counting counting = new Counting();
        DispenserBlock.DISPENSER_REGISTRY.put(Items.STICK, counting);
        AtomicInteger events = new AtomicInteger();
        Subscription subscription =
                bridge.blocks()
                        .hooks()
                        .dispense()
                        .subscribe((BlockDispense event) -> {
                            events.incrementAndGet();
                            event.setCancelled(true);
                        });
        try {
            BlockPos pos = placeDispenser(helper, Blocks.DISPENSER, new ItemStack(Items.STICK, 3));
            dispense(helper, pos);
            require(helper, events.get() == 1, "one event");
            require(helper, counting.executed.get() == 0, "the behaviour did not run");
            require(helper, slot(helper, pos).getCount() == 3, "the stack is untouched");
            require(helper, counting.sounds.get() == 1, "the click still plays");
            require(helper, counting.animations.get() == 1, "the animation still plays");

            // A projectile behaviour: nothing flies, nothing is consumed.
            BlockPos arrows =
                    placeDispenser(helper, Blocks.DISPENSER, new ItemStack(Items.ARROW, 3));
            dispense(helper, arrows);
            require(
                    helper,
                    projectiles(helper, arrows).isEmpty(),
                    "no arrow was fired: " + describe(projectiles(helper, arrows)));
            require(helper, slot(helper, arrows).getCount() == 3, "the arrows are untouched");

            // A dropper goes through the same hook.
            BlockPos dropper = placeDispenser(helper, Blocks.DROPPER, new ItemStack(Items.DIRT, 3));
            // Replacing the dispenser spilled its contents.
            discardAround(helper, dropper);
            dispense(helper, dropper);
            require(helper, slot(helper, dropper).getCount() == 3, "the dropper kept its item");
            require(helper, items(helper, dropper).isEmpty(), "and dropped nothing");
        } finally {
            subscription.close();
            DispenserBlock.DISPENSER_REGISTRY.remove(Items.STICK);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aReplacedItemFiresOneEventAndRunsTheNewBehaviour(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Counting counting = new Counting();
        DispenserBlock.DISPENSER_REGISTRY.put(Items.STICK, counting);
        AtomicInteger events = new AtomicInteger();
        Subscription subscription =
                bridge.blocks()
                        .hooks()
                        .dispense()
                        .subscribe((BlockDispense event) -> {
                            events.incrementAndGet();
                            if (event.item().typeKey().equals("minecraft:arrow")) {
                                event.setItem(ItemSnapshot.of("minecraft:stick", 1));
                            }
                        });
        try {
            BlockPos pos = placeDispenser(helper, Blocks.DISPENSER, new ItemStack(Items.ARROW, 3));
            dispense(helper, pos);
            require(helper, events.get() == 1, "exactly one event: " + events.get());
            require(helper, counting.executed.get() == 1, "the stick behaviour ran once");
            require(helper, projectiles(helper, pos).isEmpty(), "no arrow was fired");
            require(helper, slot(helper, pos).getCount() == 3, "the original stack is the result");
        } finally {
            subscription.close();
            DispenserBlock.DISPENSER_REGISTRY.remove(Items.STICK);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aProjectileTakesTheEditedVelocityAndItem(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        AtomicInteger events = new AtomicInteger();
        Vec3d[] original = new Vec3d[1];
        Subscription subscription =
                bridge.blocks()
                        .hooks()
                        .dispense()
                        .subscribe((BlockDispense event) -> {
                            events.incrementAndGet();
                            original[0] = event.velocity();
                            event.setVelocity(new Vec3d(0, 1, 0));
                            ItemSnapshot item = event.item();
                            event.setItem(
                                    new ItemSnapshot(
                                            item.typeKey(),
                                            item.count(),
                                            Map.of("minecraft:rarity", "\"epic\""),
                                            Set.of(),
                                            item.origin()));
                        });
        try {
            BlockPos pos = placeDispenser(helper, Blocks.DISPENSER, new ItemStack(Items.ARROW, 3));
            dispense(helper, pos);
            require(helper, events.get() == 1, "one event");
            require(
                    helper,
                    new Vec3d(1, 0, 0).equals(original[0]),
                    "the event carries the facing: " + original[0]);
            List<Projectile> fired = projectiles(helper, pos);
            require(helper, fired.size() == 1, "an arrow flies");
            var motion = fired.get(0).getDeltaMovement();
            require(helper, motion.y > 0.7 && Math.abs(motion.x) < 0.5, "flies up: " + motion);
            require(helper, slot(helper, pos).getCount() == 2, "the real stack lost one");
            require(
                    helper,
                    fired.get(0) instanceof AbstractArrow arrow
                            && arrow.getPickupItemStackOrigin().getRarity()
                                    == net.minecraft.world.item.Rarity.EPIC,
                    "the arrow was built from the edited item");
        } finally {
            subscription.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aRemovedMobStillTakesATargetAndALeashAsPaperDoes(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        var cow = helper.spawn(EntityType.COW, 4, 2, 4);
        var zombie = helper.spawn(EntityType.ZOMBIE, 2, 2, 2);
        var holder = helper.spawn(EntityType.PIG, 6, 2, 2);
        EntityBridge zombieView = bridge.entity(zombie);
        EntityBridge cowView = bridge.entity(cow);
        zombie.discard();
        cow.discard();
        ((LivingEntityBridge) zombieView).setTarget(bridge.living(holder));
        require(helper, zombie.getTarget() == holder, "a removed mob takes the target");
        require(helper, cowView.setLeashHolder(bridge.entity(holder)), "a removed cow is leashed");
        require(helper, cow.getLeashHolder() == holder, "the game agrees");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aSwappedPlainDropConsumesOneAndDropsTheEventItem(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Subscription subscription =
                bridge.blocks()
                        .hooks()
                        .dispense()
                        .subscribe((BlockDispense event) ->
                                event.setItem(ItemSnapshot.of("minecraft:stone", 1)));
        try {
            BlockPos pos = placeDispenser(helper, Blocks.DISPENSER, new ItemStack(Items.DIRT, 3));
            discardAround(helper, pos);
            dispense(helper, pos);
            require(helper, slot(helper, pos).getCount() == 2, "one original consumed");
            List<ItemEntity> dropped = items(helper, pos);
            require(
                    helper,
                    dropped.size() == 1 && dropped.get(0).getItem().is(Items.STONE),
                    "the event item dropped: " + dropped);
        } finally {
            subscription.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aDropperRedispatchesALaterItem(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Subscription subscription =
                bridge.blocks()
                        .hooks()
                        .dispense()
                        .subscribe((BlockDispense event) ->
                                event.setItem(ItemSnapshot.of("minecraft:arrow", 1)));
        try {
            BlockPos pos = placeDispenser(helper, Blocks.DROPPER, new ItemStack(Items.DIRT, 3));
            discardAround(helper, pos);
            dispense(helper, pos);
            require(helper, projectiles(helper, pos).size() == 1, "the dropper shot an arrow");
            require(helper, slot(helper, pos).getCount() == 3, "the original is the result");
            require(helper, items(helper, pos).isEmpty(), "nothing dropped");
        } finally {
            subscription.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aNestedDispenseFiresOneEventPerDispense(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        DispenserBlock.DISPENSER_REGISTRY.put(
                Items.STICK,
                new DefaultDispenseItemBehavior() {
                    @Override
                    protected ItemStack execute(BlockSource source, ItemStack stack) {
                        DispenserBlock.DISPENSER_REGISTRY
                                .get(Items.ARROW)
                                .dispense(source, new ItemStack(Items.ARROW));
                        stack.shrink(1);
                        return stack;
                    }
                });
        AtomicInteger events = new AtomicInteger();
        Subscription subscription =
                bridge.blocks().hooks().dispense().subscribe(e -> events.incrementAndGet());
        try {
            BlockPos pos = placeDispenser(helper, Blocks.DISPENSER, new ItemStack(Items.STICK, 3));
            dispense(helper, pos);
            require(helper, events.get() == 1, "one event for a nested dispense: " + events.get());
            require(helper, projectiles(helper, pos).size() == 1, "the nested arrow flew");
            dispense(helper, pos);
            require(helper, events.get() == 2, "the scope was left: " + events.get());
        } finally {
            subscription.close();
            DispenserBlock.DISPENSER_REGISTRY.remove(Items.STICK);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aListenerThatDoesNotEditKeepsAProjectilesData(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        AtomicInteger events = new AtomicInteger();
        Subscription subscription =
                bridge.blocks().hooks().dispense().subscribe(e -> events.incrementAndGet());
        try {
            ItemStack tipped =
                    net.minecraft.world.item.alchemy.PotionContents.createItemStack(
                            Items.TIPPED_ARROW, net.minecraft.world.item.alchemy.Potions.POISON);
            tipped.setCount(3);
            BlockPos pos = placeDispenser(helper, Blocks.DISPENSER, tipped);
            dispense(helper, pos);
            require(helper, events.get() == 1, "one event");
            List<Projectile> fired = projectiles(helper, pos);
            require(
                    helper,
                    fired.size() == 1
                            && fired.get(0) instanceof AbstractArrow arrow
                            && net.minecraft.world.item.ItemStack.isSameItemSameComponents(
                                    arrow.getPickupItemStackOrigin(), tipped.copyWithCount(1)),
                    "the arrow keeps its potion data");
        } finally {
            subscription.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aVelocityWriteIsIgnoredOnANonProjectile(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Subscription subscription =
                bridge.blocks()
                        .hooks()
                        .dispense()
                        .subscribe((BlockDispense event) -> event.setVelocity(new Vec3d(0, 5, 0)));
        try {
            BlockPos pos = placeDispenser(helper, Blocks.DISPENSER, new ItemStack(Items.DIRT, 3));
            discardAround(helper, pos);
            dispense(helper, pos);
            List<ItemEntity> dropped = items(helper, pos);
            require(helper, dropped.size() == 1, "one drop");
            require(
                    helper,
                    dropped.get(0).getDeltaMovement().y < 1,
                    "the write was ignored: " + dropped.get(0).getDeltaMovement());
            require(helper, slot(helper, pos).getCount() == 2, "one consumed");
        } finally {
            subscription.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aThrowingListenerFailsOpen(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Subscription subscription =
                bridge.blocks()
                        .hooks()
                        .dispense()
                        .subscribe((BlockDispense event) -> {
                            throw new IllegalStateException("expected by the test");
                        });
        try {
            BlockPos pos = placeDispenser(helper, Blocks.DISPENSER, new ItemStack(Items.ARROW, 3));
            dispense(helper, pos);
            require(helper, projectiles(helper, pos).size() == 1, "the arrow still flew");
            require(helper, slot(helper, pos).getCount() == 2, "and was consumed");
        } finally {
            subscription.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aSourceWithNoWorldFailsOpen(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Subscription subscription = bridge.blocks().hooks().dispense().subscribe(e -> {});
        try {
            BlockPos pos = placeDispenser(helper, Blocks.DISPENSER, new ItemStack(Items.ARROW, 3));
            BlockSource broken =
                    new BlockSource(
                            null,
                            pos,
                            helper.getLevel().getBlockState(pos),
                            (DispenserBlockEntity) helper.getLevel().getBlockEntity(pos));
            var handler = bridge.mcBlocks().hooksImpl();
            require(helper, handler.fire(broken, new ItemStack(Items.ARROW)) == null, "fire");
            handler.projectileSource(broken, EntityType.ARROW.create(helper.getLevel()));
        } finally {
            subscription.close();
        }
        helper.succeed();
    }
}
