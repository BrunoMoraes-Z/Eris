// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockSide;
import dev.brms.eris.bridge.EnderDragonBridge;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LiveStack;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.PiglinBridge;
import dev.brms.eris.bridge.SheepBridge;
import dev.brms.eris.bridge.ShulkerBridge;
import dev.brms.eris.bridge.SlimeBridge;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Shulker;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.entity.npc.InventoryCarrier;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * ADR-071 "Mob data": the views of one mob each. Their bridge defaults are silent, so each one is
 * proved present and right on its mob, absent on others and present on a mod's subclass.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class MobDataGameTests {

    private static final String BATCH = "eris_mob_data";

    private MobDataGameTests() {}

    /** A mod's mob of its own class that carries items, as many as a chest row. */
    static final class CarryingZombie extends Zombie implements InventoryCarrier {
        private final SimpleContainer items = new SimpleContainer(9);

        CarryingZombie(Level level) {
            super(EntityType.ZOMBIE, level);
        }

        @Override
        public SimpleContainer getInventory() {
            return items;
        }
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theAccessorsAreApplied(GameTestHelper helper) {
        spawn(helper, EntityType.PIGLIN).discard();
        spawn(helper, EntityType.SHULKER).discard();
        require(
                helper,
                net.minecraft.world.level.dimension.end.EndDragonFight.class.getDeclaredFields()
                                .length
                        > 0,
                "the fight class");
        for (String mixin :
                new String[] {
                    "LivingEntityAccess",
                    "AbstractPiglinAccess",
                    "PiglinAccess",
                    "ShulkerAccess",
                    "EndDragonFightAccess",
                    "StriderAccess"
                }) {
            require(helper, MixinAudit.isApplied(mixin), mixin + " is not applied");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void eachViewIsThereOnlyForItsMob(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Entity[] mobs = {
            EntityType.SLIME.create(level),
            new Slime(EntityType.SLIME, level) {},
            EntityType.MAGMA_CUBE.create(level),
            EntityType.SHEEP.create(level),
            new Sheep(EntityType.SHEEP, level) {},
            EntityType.SHULKER.create(level),
            new Shulker(EntityType.SHULKER, level) {},
            EntityType.PIGLIN.create(level),
            new Piglin(EntityType.PIGLIN, level) {},
            EntityType.PIGLIN_BRUTE.create(level),
            EntityType.ENDER_DRAGON.create(level),
            EntityType.VILLAGER.create(level),
            EntityType.WANDERING_TRADER.create(level),
            EntityType.PILLAGER.create(level),
            EntityType.ALLAY.create(level),
            new CarryingZombie(level),
            EntityType.ZOMBIE.create(level),
            EntityType.ZOMBIFIED_PIGLIN.create(level),
            EntityType.PIG.create(level),
        };
        // slime, sheep, shulker, piglin, dragon, carrier
        String[] expected = {
            "100000", "100000", "100000", "010000", "010000", "001000", "001000", "000101",
            "000101", "000100", "000010", "000001", "000001", "000001", "000001", "000001",
            "000000", "000000", "000000",
        };
        for (int i = 0; i < mobs.length; i++) {
            LivingEntityBridge mob = living(helper, mobs[i]);
            String views =
                    bit(mob.slime().isPresent())
                            + bit(mob.sheep().isPresent())
                            + bit(mob.shulker().isPresent())
                            + bit(mob.piglin().isPresent())
                            + bit(mob.enderDragon().isPresent())
                            + bit(mob.carriedInventory().isPresent());
            require(
                    helper,
                    views.equals(expected[i]),
                    mobs[i].getClass().getName() + ": " + views + " not " + expected[i]);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theViewsAreRightOnAModsSubclass(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Slime slime = new Slime(EntityType.SLIME, level) {};
        SlimeBridge size = living(helper, slime).slime().orElseThrow();
        size.setSize(3);
        require(helper, slime.getSize() == 3 && size.size() == 3, "slime " + size.size());

        Sheep sheep = new Sheep(EntityType.SHEEP, level) {};
        SheepBridge wool = living(helper, sheep).sheep().orElseThrow();
        wool.setColor("blue");
        wool.setSheared(true);
        require(helper, sheep.getColor() == DyeColor.BLUE && sheep.isSheared(), "sheep");
        require(helper, wool.color().orElseThrow().equals("blue") && wool.sheared(), "read");

        Shulker shulker = new Shulker(EntityType.SHULKER, level) {};
        ShulkerBridge shell = living(helper, shulker).shulker().orElseThrow();
        shell.setColor("pink");
        shell.setPeek(25);
        shell.setAttachedFace(BlockSide.NORTH);
        require(helper, shulker.getColor() == DyeColor.PINK && shell.peek() == 25, "shulker");
        require(helper, shell.attachedFace() == BlockSide.NORTH, "" + shell.attachedFace());

        Piglin piglin = new Piglin(EntityType.PIGLIN, level) {};
        PiglinBridge view = living(helper, piglin).piglin().orElseThrow();
        view.setCanHunt(false);
        view.setImmuneToZombification(true);
        require(helper, !view.canHunt() && view.immuneToZombification(), "piglin");

        EnderDragon dragon = new EnderDragon(EntityType.ENDER_DRAGON, level) {};
        EnderDragonBridge phases = living(helper, dragon).enderDragon().orElseThrow();
        phases.setPhase("LAND_ON_PORTAL");
        require(helper, phases.phase().orElseThrow().equals("LAND_ON_PORTAL"), "dragon");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void onlyAPigAndAStriderAreSaddled(GameTestHelper helper) {
        var strider = spawn(helper, EntityType.STRIDER);
        LivingEntityBridge ridden = living(helper, strider);
        ridden.setSaddled(true);
        require(helper, strider.isSaddled() && ridden.isSaddled(), "a saddled strider");
        strider.discard();
        require(helper, ridden.isSaddled(), "read after removal");
        ridden.setSaddled(false);
        require(helper, ridden.isSaddled(), "a write after removal");

        var horse = spawn(helper, EntityType.HORSE);
        horse.equipSaddle(new ItemStack(Items.SADDLE), null);
        require(helper, horse.isSaddled(), "the horse has no saddle");
        require(helper, !living(helper, horse).isSaddled(), "a horse");
        horse.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void slimeSheepAndShulkerReadAndWrite(GameTestHelper helper) {
        Slime slime = spawn(helper, EntityType.SLIME);
        SlimeBridge size = living(helper, slime).slime().orElseThrow();
        slime.setSize(2, true);
        slime.setHealth(1);
        require(helper, size.size() == 2, "size " + size.size());
        size.setSize(4);
        require(helper, slime.getSize() == 4 && slime.getHealth() == 16, "a live slime is healed");
        size.setSize(500);
        require(helper, size.size() == 127, "limit " + size.size());
        size.setSize(3);
        slime.setHealth(0);
        size.setSize(5);
        require(helper, size.size() == 5 && slime.getHealth() == 0, "a dying slime is not healed");
        slime.discard();
        require(helper, size.size() == 5, "read after removal: " + size.size());
        size.setSize(1);
        require(helper, slime.getSize() == 5, "a write after removal");
        require(helper, size.canWander(), "wander");

        Sheep sheep = spawn(helper, EntityType.SHEEP);
        SheepBridge wool = living(helper, sheep).sheep().orElseThrow();
        sheep.setColor(DyeColor.LIGHT_BLUE);
        require(helper, wool.color().orElseThrow().equals("light_blue"), "" + wool.color());
        wool.setColor("red");
        wool.setColor("no_such_color");
        wool.setColor(null);
        require(helper, sheep.getColor() == DyeColor.RED, "color " + sheep.getColor());
        wool.setSheared(true);
        require(helper, sheep.isSheared() && wool.sheared(), "shorn");
        require(helper, wool.color().orElseThrow().equals("red"), "shorn color " + wool.color());
        wool.setSheared(false);
        require(helper, !sheep.isSheared() && !wool.sheared(), "fleece again");
        sheep.discard();
        wool.setColor("black");
        require(helper, wool.color().orElseThrow().equals("red"), "after removal " + wool.color());

        Shulker shulker = spawn(helper, EntityType.SHULKER);
        ShulkerBridge shell = living(helper, shulker).shulker().orElseThrow();
        require(helper, shell.color().isEmpty() && shell.peek() == 0, "a new shulker");
        shell.setColor("lime");
        require(helper, shulker.getColor() == DyeColor.LIME, "color " + shulker.getColor());
        require(helper, shell.color().orElseThrow().equals("lime"), "" + shell.color());
        shell.setColor("nonsense");
        require(helper, shulker.getColor() == DyeColor.LIME, "an unknown name");
        shell.setColor(null);
        require(helper, shulker.getColor() == null, "dye taken off");
        // The armour bonus of a closed shell is added by the setter, not at spawn.
        shell.setPeek(0);
        double covered = shulker.getArmorValue();
        shell.setPeek(40);
        require(helper, shell.peek() == 40, "peek " + shell.peek());
        require(helper, shulker.getArmorValue() < covered, "the open shell has no armour bonus");
        shell.setPeek(400);
        require(helper, shell.peek() == 100, "limit " + shell.peek());
        shell.setAttachedFace(BlockSide.WEST);
        require(helper, shell.attachedFace() == BlockSide.WEST, "face " + shell.attachedFace());
        require(helper, shulker.getAttachFace().getName().equals("west"), "the game's face");
        shulker.discard();
        require(helper, shell.peek() == 100, "read after removal");
        shell.setPeek(0);
        require(helper, shell.peek() == 100, "a write after removal");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPiglinReadsAndWrites(GameTestHelper helper) {
        Piglin piglin = spawn(helper, EntityType.PIGLIN);
        PiglinBridge view = living(helper, piglin).piglin().orElseThrow();
        require(helper, !view.immuneToZombification() && view.converting(), "in the overworld");
        view.setConversionTicks(7);
        require(helper, view.conversionTicks() == 7, "ticks " + view.conversionTicks());
        view.setImmuneToZombification(true);
        require(helper, view.immuneToZombification() && !view.converting(), "immune");
        require(helper, view.conversionTicks() == 0, "not converting");
        require(helper, view.canHunt(), "hunts");
        view.setCanHunt(false);
        CompoundTag saved = piglin.saveWithoutId(new CompoundTag());
        require(helper, !view.canHunt() && saved.getBoolean("CannotHunt"), "cannot hunt");
        view.setChargingCrossbow(true);
        require(helper, view.chargingCrossbow(), "charging");

        var brain = piglin.getBrain();
        view.setDancing(-1);
        require(helper, brain.hasMemoryValue(MemoryModuleType.DANCING), "dance memory");
        require(helper, brain.hasMemoryValue(MemoryModuleType.CELEBRATE_LOCATION), "where");
        view.setDancing(0);
        require(helper, !brain.hasMemoryValue(MemoryModuleType.DANCING), "stopped");
        view.setDancing(40);
        require(helper, brain.getTimeUntilExpiry(MemoryModuleType.DANCING) == 40, "expiry");
        piglin.setDancing(true);
        require(helper, view.dancing(), "dancing as the clients see it");
        piglin.discard();
        require(helper, view.immuneToZombification() && view.dancing(), "read after removal");
        view.setImmuneToZombification(false);
        require(helper, view.immuneToZombification(), "a write after removal");

        PiglinBridge brute =
                living(helper, EntityType.PIGLIN_BRUTE.create(helper.getLevel()))
                        .piglin()
                        .orElseThrow();
        brute.setCanHunt(true);
        brute.setChargingCrossbow(true);
        brute.setDancing(-1);
        require(
                helper,
                !brute.canHunt() && !brute.chargingCrossbow() && !brute.dancing(),
                "a brute");
        brute.setImmuneToZombification(true);
        require(helper, brute.immuneToZombification(), "an immune brute");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theDragonReadsAndWrites(GameTestHelper helper) {
        EnderDragon dragon = spawn(helper, EntityType.ENDER_DRAGON);
        dragon.setNoAi(true);
        EnderDragonBridge view = living(helper, dragon).enderDragon().orElseThrow();
        require(helper, view.phase().orElseThrow().equals("HOVER"), "" + view.phase());
        view.setPhase("LAND_ON_PORTAL");
        require(
                helper,
                dragon.getPhaseManager().getCurrentPhase().getPhase().getId() == 3,
                "the game's phase");
        require(helper, view.phase().orElseThrow().equals("LAND_ON_PORTAL"), "" + view.phase());
        view.setPhase("NO_SUCH_PHASE");
        require(helper, view.phase().orElseThrow().equals("LAND_ON_PORTAL"), "" + view.phase());
        dragon.dragonDeathTime = 12;
        require(helper, view.deathTicks() == 12, "death ticks " + view.deathTicks());
        require(helper, view.bossBar().isEmpty(), "no fight in the overworld");
        var end = helper.getLevel().getServer().getLevel(Level.END);
        require(helper, end != null && end.getDragonFight() != null, "no End in this server");
        dragon.setDragonFight(end.getDragonFight());
        var bar = view.bossBar().orElseThrow();
        require(helper, bar.equals(view.bossBar().orElseThrow()), "the same bar");
        require(helper, bar.key().isEmpty(), "the fight's bar has no key");
        dragon.discard();
        require(helper, view.deathTicks() == 12, "read after removal");
        view.setPhase("HOVER");
        require(helper, view.phase().orElseThrow().equals("LAND_ON_PORTAL"), "write after removal");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void whatAMobCarriesFollowsTheMobAndIsNeverDoubled(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Piglin piglin = spawn(helper, EntityType.PIGLIN);
        piglin.setImmuneToZombification(true);
        piglin.setNoAi(true);
        InventoryBridge view = living(helper, piglin).carriedInventory().orElseThrow();
        require(helper, view.size() == 8, "size " + view.size());
        require(helper, view.equals(living(helper, piglin).carriedInventory().orElseThrow()), "eq");
        require(helper, view.holderEntity().orElseThrow().uuid().equals(piglin.getUUID()), "who");
        view.set(0, item(helper, Items.NETHER_STAR, 2));
        view.set(1, item(helper, Items.HEART_OF_THE_SEA, 1));
        view.set(1, ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0));
        LiveStack live = view.live(0);
        live.setCount(3);
        require(helper, count(piglin.getInventory(), Items.NETHER_STAR) == 3, "live write");

        // Unloaded: nothing is read or taken.
        CompoundTag tag = new CompoundTag();
        require(helper, piglin.save(tag), "not saved");
        piglin.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
        require(helper, view.size() == 0 && view.get(0).isEmpty(), "a gone mob shows nothing");
        require(helper, refuses(view, item(helper, Items.EMERALD, 1)), "an item into a gone mob");
        view.clear();
        live.setCount(9);
        Piglin again = (Piglin) EntityType.create(tag, level).orElseThrow();
        require(helper, level.addFreshEntity(again), "not loaded again");
        require(helper, view.size() == 8, "the loaded mob: " + view.size());
        require(helper, count(again.getInventory(), Items.NETHER_STAR) == 3, "stars");
        require(helper, count(again.getInventory(), Items.HEART_OF_THE_SEA) == 0, "taken is gone");
        // The stale stack stands for the old object, which no one saves again.
        live.setCount(11);
        require(helper, count(again.getInventory(), Items.NETHER_STAR) == 3, "stale write");
        require(helper, view.live(0).count() == 3, "the new object");

        again.kill();
        require(helper, refuses(view, item(helper, Items.EMERALD, 1)), "an item into a dead mob");
        require(helper, count(again.getInventory(), Items.NETHER_STAR) == 0, "dropped");
        int dropped = 0;
        for (ItemEntity drop :
                level.getEntitiesOfClass(ItemEntity.class, again.getBoundingBox().inflate(4))) {
            if (drop.getItem().is(Items.NETHER_STAR)) {
                dropped += drop.getItem().getCount();
                drop.discard();
            }
        }
        require(helper, dropped == 3, "exactly once after death: " + dropped);
        again.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void whatAMobCarriesCannotBeOpened(GameTestHelper helper) {
        CarryingZombie zombie = new CarryingZombie(helper.getLevel());
        zombie.moveTo(helper.absoluteVec(new Vec3(2.5, 2, 2.5)));
        InventoryBridge view = living(helper, zombie).carriedInventory().orElseThrow();
        view.set(8, item(helper, Items.NETHER_STAR, 1));
        require(helper, zombie.items.getItem(8).is(Items.NETHER_STAR), "a mod's mob");
        ServerPlayer player = InventoryViewGameTests.mockPlayer(helper);
        try {
            var wrapped = InventoryViewGameTests.bridge(helper).wrap(player);
            require(helper, !wrapped.open(view, "x"), "a window over a mob's items");
            require(helper, player.containerMenu == player.inventoryMenu, "a screen is open");
        } finally {
            player.closeContainer();
            InventoryViewGameTests.removePlayer(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aDeadMobsStackDoesNotGrow(GameTestHelper helper) {
        var piglin = spawn(helper, EntityType.PIGLIN);
        InventoryBridge view = living(helper, piglin).carriedInventory().orElseThrow();
        view.set(0, item(helper, Items.GOLD_INGOT, 5));
        var stack = view.live(0);
        piglin.setHealth(0);
        for (Runnable grow :
                List.<Runnable>of(
                        () -> stack.setCount(40),
                        () -> stack.set(item(helper, Items.GOLD_INGOT, 40)))) {
            boolean refused = false;
            try {
                grow.run();
            } catch (IllegalStateException expected) {
                refused = true;
            }
            require(helper, refused && stack.count() == 5, "grew to " + stack.count());
        }
        stack.setCount(2);
        require(helper, stack.count() == 2, "taking from it is still allowed");
        piglin.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void arrowsAreAskedOnlyWhenWanted(GameTestHelper helper) {
        var pig = spawn(helper, EntityType.PIG);
        LivingEntityBridge view = living(helper, pig);
        List<Integer> asked = new ArrayList<>();
        try (Subscription plugin =
                InventoryViewGameTests.bridge(helper)
                        .entityHooks()
                        .combat()
                        .bodyArrows()
                        .subscribe(change -> {
                            if (change.entity().uuid().equals(pig.getUUID())) {
                                asked.add(change.newCount());
                                if (change.newCount() == 6) {
                                    change.cancelled(true);
                                }
                            }
                        })) {
            view.setArrowsInBody(4, false);
            require(helper, asked.isEmpty(), "asked without the flag: " + asked);
            require(helper, pig.getArrowCount() == 4 && view.arrowsInBody() == 4, "written");
            view.setArrowsInBody(-3, false);
            require(helper, pig.getArrowCount() == 0, "below zero");
            view.setArrowsInBody(2, true);
            require(helper, asked.equals(List.of(2)) && view.arrowsInBody() == 2, "" + asked);
            view.setArrowsInBody(6, true);
            require(helper, asked.equals(List.of(2, 6)) && view.arrowsInBody() == 2, "refusal");
        }
        pig.discard();
        view.setArrowsInBody(5, false);
        require(helper, view.arrowsInBody() == 2, "after removal " + view.arrowsInBody());
        helper.succeed();
    }

    private static String bit(boolean set) {
        return set ? "1" : "0";
    }

    private static <T extends Entity> T spawn(GameTestHelper helper, EntityType<T> type) {
        T entity = type.create(helper.getLevel());
        entity.moveTo(helper.absoluteVec(new Vec3(2.5, 2, 2.5)));
        helper.getLevel().addFreshEntity(entity);
        return entity;
    }

    private static LivingEntityBridge living(GameTestHelper helper, Entity entity) {
        return (LivingEntityBridge) InventoryViewGameTests.bridge(helper).entity(entity);
    }

    private static ItemSnapshot item(GameTestHelper helper, Item item, int count) {
        return InventoryViewGameTests.snapshot(helper, new ItemStack(item, count));
    }

    private static int count(SimpleContainer container, Item item) {
        return container.countItem(item);
    }

    private static boolean refuses(InventoryBridge view, ItemSnapshot stack) {
        try {
            view.set(2, stack);
            return false;
        } catch (IllegalStateException e) {
            return true;
        }
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }
}
