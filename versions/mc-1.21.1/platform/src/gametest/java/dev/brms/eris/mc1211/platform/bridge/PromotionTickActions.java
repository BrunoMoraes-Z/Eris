// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.entity.projectile.ThrownPotion;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.phys.Vec3;

/**
 * What a mod can do by running a block or entity tick itself, or rolling a loot table, from a
 * listener. Each block or entity is ticked directly, so it happens at once. Used by {@link
 * ChunkPromotionHookGameTests}.
 */
@SuppressWarnings("deprecation") // BoneMealItem#growCrop, as mods call it
final class PromotionTickActions {

    private PromotionTickActions() {}

    static void random(GameTestHelper helper, int x, int y, int z, int times) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(x, y, z));
        Block first = level.getBlockState(pos).getBlock();
        for (int i = 0; i < times && level.getBlockState(pos).is(first); i++) {
            level.getBlockState(pos).randomTick(level, pos, level.random);
        }
    }

    static void tick(GameTestHelper helper, int x, int y, int z) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(x, y, z));
        level.getBlockState(pos).tick(level, pos, level.random);
    }

    static void set(GameTestHelper helper, int x, int y, int z, Block block) {
        helper.setBlock(new BlockPos(x, y, z), block);
    }

    static void ticks(Entity entity, int times) {
        for (int i = 0; i < times && !entity.isRemoved(); i++) {
            entity.tickCount++;
            entity.tick();
        }
    }

    private static void clear(GameTestHelper helper) {
        for (int x = 0; x < 8; x++) {
            for (int y = 1; y < 8; y++) {
                for (int z = 0; z < 8; z++) {
                    set(helper, x, y, z, Blocks.AIR);
                }
            }
        }
        helper.getLevel()
                .getEntitiesOfClass(
                        Entity.class,
                        new net.minecraft.world.phys.AABB(helper.absolutePos(BlockPos.ZERO))
                                .inflate(16),
                        e -> !(e instanceof net.minecraft.world.entity.player.Player))
                .forEach(Entity::discard);
    }

    static void run(GameTestHelper helper, ServerPlayer owner) {
        ServerLevel level = helper.getLevel();
        clear(helper);
        for (int x = 0; x < 8; x++) {
            for (int z = 0; z < 8; z++) {
                set(helper, x, 1, z, Blocks.STONE);
            }
        }
        { // fire
            var rule = level.getGameRules().getRule(GameRules.RULE_DOFIRETICK);
            boolean was = rule.get();
            rule.set(true, null);
            set(helper, 0, 2, 0, Blocks.OAK_PLANKS);
            set(helper, 1, 2, 0, Blocks.OAK_PLANKS);
            set(helper, 0, 3, 0, Blocks.FIRE);
            for (int i = 0; i < 300; i++) {
                BlockPos p = helper.absolutePos(new BlockPos(0, 3, 0));
                if (!level.getBlockState(p).is(Blocks.FIRE)) set(helper, 0, 3, 0, Blocks.FIRE);
                if (!level.getBlockState(helper.absolutePos(new BlockPos(0, 2, 0)))
                        .is(Blocks.OAK_PLANKS)) set(helper, 0, 2, 0, Blocks.OAK_PLANKS);
                tick(helper, 0, 3, 0);
            }
            set(helper, 0, 3, 0, Blocks.AIR);
            set(helper, 0, 2, 0, Blocks.AIR);
            set(helper, 1, 2, 0, Blocks.AIR);
            rule.set(was, null);
        }
        { // growth
            set(helper, 2, 1, 0, Blocks.FARMLAND);
            set(helper, 2, 2, 0, Blocks.WHEAT);
            random(helper, 2, 2, 0, 2000);
            set(helper, 3, 1, 0, Blocks.SAND);
            set(helper, 3, 2, 0, Blocks.SUGAR_CANE);
            random(helper, 3, 2, 0, 20);
        }
        { // fade
            set(helper, 4, 2, 0, Blocks.ICE);
            set(helper, 4, 3, 0, Blocks.GLOWSTONE);
            random(helper, 4, 2, 0, 5);
            set(helper, 5, 2, 0, Blocks.FIRE_CORAL_BLOCK);
            tick(helper, 5, 2, 0);
        }
        { // leaves
            set(helper, 6, 2, 0, Blocks.OAK_LEAVES);
            random(helper, 6, 2, 0, 5);
        }
        { // moisture
            // Neither wet nor dry: it changes with water near and without.
            helper.setBlock(
                    new BlockPos(7, 1, 0),
                    Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE, 3));
            random(helper, 7, 1, 0, 1);
        }
        { // fluidLevel
            helper.setBlock(
                    new BlockPos(0, 2, 2),
                    Blocks.WATER
                            .defaultBlockState()
                            .setValue(net.minecraft.world.level.block.LiquidBlock.LEVEL, 2));
            BlockPos p = helper.absolutePos(new BlockPos(0, 2, 2));
            level.getFluidState(p).tick(level, p);
        }
        { // note
            set(helper, 2, 2, 2, Blocks.NOTE_BLOCK);
            set(helper, 2, 2, 3, Blocks.REDSTONE_BLOCK);
            var p = helper.absolutePos(new BlockPos(2, 2, 2));
            level.getBlockState(p).triggerEvent(level, p, 0, 0);
        }
        { // piston
            helper.setBlock(
                    new BlockPos(4, 2, 2),
                    Blocks.PISTON
                            .defaultBlockState()
                            .setValue(
                                    net.minecraft.world.level.block.piston.PistonBaseBlock.FACING,
                                    Direction.EAST));
            set(helper, 5, 2, 2, Blocks.STONE);
            set(helper, 3, 2, 2, Blocks.REDSTONE_BLOCK);
            var p = helper.absolutePos(new BlockPos(4, 2, 2));
            level.getBlockState(p).triggerEvent(level, p, 0, Direction.EAST.get3DDataValue());
        }
        { // dispense
            for (Block block : new Block[] {Blocks.DISPENSER, Blocks.DROPPER}) {
                set(helper, 0, 2, 4, Blocks.AIR);
                set(helper, 0, 2, 4, block);
                DispenserBlockEntity d = helper.getBlockEntity(new BlockPos(0, 2, 4));
                d.setItem(0, new ItemStack(Items.STICK, 4));
                tick(helper, 0, 2, 4);
            }
        }
        { // furnace
            set(helper, 2, 2, 4, Blocks.FURNACE);
            FurnaceBlockEntity f = helper.getBlockEntity(new BlockPos(2, 2, 4));
            f.setItem(0, new ItemStack(Items.IRON_ORE, 4));
            f.setItem(1, new ItemStack(Items.COAL, 4));
            var p = helper.absolutePos(new BlockPos(2, 2, 4));
            for (int i = 0; i < 260; i++) {
                AbstractFurnaceBlockEntity.serverTick(level, p, level.getBlockState(p), f);
            }
        }
        { // brewing
            set(helper, 3, 2, 4, Blocks.BREWING_STAND);
            BrewingStandBlockEntity b = helper.getBlockEntity(new BlockPos(3, 2, 4));
            b.setItem(0, PotionContents.createItemStack(Items.POTION, Potions.WATER));
            b.setItem(3, new ItemStack(Items.NETHER_WART));
            b.setItem(4, new ItemStack(Items.BLAZE_POWDER));
            var p = helper.absolutePos(new BlockPos(3, 2, 4));
            for (int i = 0; i < 420; i++) {
                BrewingStandBlockEntity.serverTick(level, p, level.getBlockState(p), b);
            }
        }
        { // hopper
            set(helper, 5, 2, 4, Blocks.HOPPER);
            set(helper, 5, 3, 4, Blocks.CHEST);
            ChestBlockEntity c = helper.getBlockEntity(new BlockPos(5, 3, 4));
            c.setItem(0, new ItemStack(Items.STICK, 4));
            HopperBlockEntity h = helper.getBlockEntity(new BlockPos(5, 2, 4));
            var p = helper.absolutePos(new BlockPos(5, 2, 4));
            for (int i = 0; i < 30; i++) {
                HopperBlockEntity.pushItemsTick(level, p, level.getBlockState(p), h);
            }
            c.clearContent();
            h.clearContent();
            helper.spawnItem(Items.STICK, new Vec3(5.5, 3.1, 4.5));
            set(helper, 5, 3, 4, Blocks.AIR);
            helper.spawnItem(Items.STICK, new Vec3(5.5, 3.1, 4.5));
            for (int i = 0; i < 30; i++) {
                HopperBlockEntity.pushItemsTick(level, p, level.getBlockState(p), h);
            }
        }
        { // projectile
            var cow = helper.spawnWithNoFreeWill(EntityType.COW, new BlockPos(6, 2, 6));
            for (var type :
                    List.of(EntityType.ARROW, EntityType.SNOWBALL, EntityType.EXPERIENCE_BOTTLE)) {
                var p = type.create(level);
                p.moveTo(helper.absoluteVec(new Vec3(3.5, 2.5, 6.5)));
                p.setDeltaMovement(1, 0, 0);
                level.addFreshEntity(p);
                ticks(p, 8);
            }
            for (var item : List.of(Items.SPLASH_POTION, Items.LINGERING_POTION)) {
                for (var potion : List.of(Potions.WATER, Potions.POISON)) {
                    var thrown = new ThrownPotion(level, 0, 0, 0);
                    thrown.setItem(PotionContents.createItemStack(item, potion));
                    thrown.moveTo(helper.absoluteVec(new Vec3(5.5, 2.5, 6.5)));
                    thrown.setDeltaMovement(1, 0, 0);
                    level.addFreshEntity(thrown);
                    ticks(thrown, 8);
                }
            }
            level.getEntitiesOfClass(
                            net.minecraft.world.entity.AreaEffectCloud.class,
                            cow.getBoundingBox().inflate(8))
                    .forEach(c -> ticks(c, 20));
        }
        { // targetBlock
            set(helper, 6, 2, 5, Blocks.TARGET);
            var p = EntityType.ARROW.create(level);
            p.moveTo(helper.absoluteVec(new Vec3(4.5, 2.5, 5.5)));
            p.setDeltaMovement(1, 0, 0);
            level.addFreshEntity(p);
            ticks(p, 8);
        }
        { // bow
            var s = helper.spawn(EntityType.SKELETON, new BlockPos(1, 2, 6));
            var t = helper.spawn(EntityType.COW, new BlockPos(6, 2, 6));
            s.setItemInHand(
                    net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.BOW));
            s.performRangedAttack(t, 1);
            var w = helper.spawn(EntityType.WITCH, new BlockPos(1, 2, 6));
            w.performRangedAttack(t, 1);
        }
        { // sheepEats
            set(helper, 1, 1, 7, Blocks.GRASS_BLOCK);
            var sheep = helper.spawn(EntityType.SHEEP, new BlockPos(1, 2, 7));
            var goal = new net.minecraft.world.entity.ai.goal.EatBlockGoal(sheep);
            goal.start();
            for (int i = 0; i < 40; i++) goal.tick();
        }
        { // fallingBlock
            set(helper, 7, 5, 7, Blocks.SAND);
            tick(helper, 7, 5, 7);
            level.getEntitiesOfClass(
                            net.minecraft.world.entity.item.FallingBlockEntity.class,
                            new net.minecraft.world.phys.AABB(
                                            helper.absolutePos(new BlockPos(7, 5, 7)))
                                    .inflate(2))
                    .forEach(e -> ticks(e, 40));
        }
        { // lightning
            var bolt = EntityType.LIGHTNING_BOLT.create(level);
            bolt.moveTo(helper.absoluteVec(new Vec3(7.5, 2, 2.5)));
            level.addFreshEntity(bolt);
            ticks(bolt, 5);
        }
        { // boneMeal
            set(helper, 2, 1, 6, Blocks.GRASS_BLOCK);
            BoneMealItem.growCrop(
                    new ItemStack(Items.BONE_MEAL, 4),
                    level,
                    helper.absolutePos(new BlockPos(2, 1, 6)));
            set(helper, 2, 1, 6, Blocks.DIRT);
            set(helper, 2, 2, 6, Blocks.OAK_SAPLING);
            var p = helper.absolutePos(new BlockPos(2, 2, 6));
            for (int i = 0; i < 40 && level.getBlockState(p).is(Blocks.OAK_SAPLING); i++)
                ((net.minecraft.world.level.block.SaplingBlock) Blocks.OAK_SAPLING)
                        .advanceTree(level, p, level.getBlockState(p), level.random);
        }
        { // sculk
            set(helper, 4, 1, 7, Blocks.SCULK_CATALYST);
            var z = helper.spawn(EntityType.ZOMBIE, new BlockPos(4, 2, 7));
            z.hurt(level.damageSources().genericKill(), 1000);
        }
        { // loot
            set(helper, 7, 2, 4, Blocks.CHEST);
            ChestBlockEntity c = helper.getBlockEntity(new BlockPos(7, 2, 4));
            c.setLootTable(BuiltInLootTables.SIMPLE_DUNGEON, 1L);
            c.getItem(0);
        }
        { // itemLife
            var a = helper.spawnItem(Items.STICK, new Vec3(1.5, 3.5, 1.5));
            var b = helper.spawnItem(Items.STICK, new Vec3(1.5, 3.5, 1.5));
            a.setNoGravity(true);
            b.setNoGravity(true);
            ticks(a, 85);
            var c = helper.spawnItem(Items.DIRT, new Vec3(2.5, 2.1, 1.5));
            c.lifespan = 1;
            ticks(c, 5);
        }
        { // burningEntity
            var cow = helper.spawnWithNoFreeWill(EntityType.COW, new BlockPos(3, 2, 6));
            set(helper, 3, 2, 6, Blocks.FIRE);
            ticks(cow, 40);
        }
        { // vehicles
            set(helper, 3, 2, 6, Blocks.STONE);
            for (var type :
                    List.of(
                            EntityType.MINECART,
                            EntityType.BOAT,
                            EntityType.HOPPER_MINECART,
                            EntityType.TNT_MINECART)) {
                var v = helper.spawn(type, new BlockPos(1, 2, 6));
                var cow = helper.spawnWithNoFreeWill(EntityType.COW, new BlockPos(2, 2, 6));
                v.setDeltaMovement(0.8, 0, 0);
                ticks(v, 8);
                cow.discard();
                v.discard();
            }
        }
        { // steps
            set(helper, 5, 2, 7, Blocks.STONE_PRESSURE_PLATE);
            var z = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(5, 2, 7));
            ticks(z, 3);
            var p = helper.absolutePos(new BlockPos(5, 2, 7));
            level.getBlockState(p).entityInside(level, p, z);
            set(helper, 5, 2, 7, Blocks.BIG_DRIPLEAF);
            level.getBlockState(p).entityInside(level, p, z);
            set(helper, 5, 2, 7, Blocks.TURTLE_EGG);
            for (int i = 0; i < 400; i++) {
                Blocks.TURTLE_EGG.fallOn(level, level.getBlockState(p), p, z, 3);
            }
        }
        { // snowGolem
            var golem = helper.spawnWithNoFreeWill(EntityType.SNOW_GOLEM, new BlockPos(6, 2, 7));
            golem.moveTo(new Vec3(golem.getX(), golem.getY(), golem.getZ()));
            golem.aiStep();
        }
        { // witherRose
            var w = helper.spawnWithNoFreeWill(EntityType.WITHER, new BlockPos(2, 3, 7));
            var v = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(6, 2, 2));
            v.hurt(level.damageSources().mobAttack(w), 1000);
            w.discard();
        }
        { // egg
            for (int i = 0; i < 40; i++) {
                var egg = EntityType.EGG.create(level);
                egg.moveTo(helper.absoluteVec(new Vec3(3.5, 2.5, 3.5)));
                egg.setDeltaMovement(0, -1, 0);
                level.addFreshEntity(egg);
                ticks(egg, 4);
            }
        }
        { // tameLeash
            var wolf = helper.spawnWithNoFreeWill(EntityType.WOLF, new BlockPos(4, 2, 3));
            var cow = helper.spawnWithNoFreeWill(EntityType.COW, new BlockPos(4, 2, 4));
            cow.setLeashedTo(wolf, true);
            for (int i = 0; i < 5; i++) {
                ticks(cow, 1);
            }
            cow.setPos(cow.getX() + 30, cow.getY(), cow.getZ());
            ticks(cow, 3);
            cow.dropLeash(true, true);
        }
        { // dispenseTools
            for (var item :
                    List.of(
                            Items.SHEARS,
                            Items.TNT,
                            Items.WATER_BUCKET,
                            Items.BONE_MEAL,
                            Items.IRON_HELMET,
                            Items.ARROW,
                            Items.FLINT_AND_STEEL,
                            Items.SHULKER_BOX)) {
                set(helper, 0, 2, 6, Blocks.AIR);
                helper.setBlock(
                        new BlockPos(0, 2, 6),
                        Blocks.DISPENSER
                                .defaultBlockState()
                                .setValue(
                                        net.minecraft.world.level.block.DispenserBlock.FACING,
                                        Direction.EAST));
                var sheep = helper.spawnWithNoFreeWill(EntityType.SHEEP, new BlockPos(1, 2, 6));
                DispenserBlockEntity d = helper.getBlockEntity(new BlockPos(0, 2, 6));
                d.setItem(0, new ItemStack(item));
                tick(helper, 0, 2, 6);
                sheep.discard();
            }
        }
        { // portal
            set(helper, 7, 2, 6, Blocks.NETHER_PORTAL);
            var item = helper.spawnItem(Items.DIRT, new Vec3(7.5, 2.1, 6.5));
            var p = helper.absolutePos(new BlockPos(7, 2, 6));
            level.getBlockState(p).entityInside(level, p, item);
            set(helper, 7, 2, 6, Blocks.END_GATEWAY);
            level.getBlockState(p).entityInside(level, p, item);
        }
        { // trample
            var rule = level.getGameRules().getRule(GameRules.RULE_MOBGRIEFING);
            boolean was = rule.get();
            rule.set(true, null);
            set(helper, 3, 2, 3, Blocks.FARMLAND);
            var z = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(3, 3, 3));
            var p = helper.absolutePos(new BlockPos(3, 2, 3));
            for (int i = 0; i < 20; i++) {
                Blocks.FARMLAND.fallOn(level, level.getBlockState(p), p, z, 6);
            }
            set(helper, 3, 2, 3, Blocks.TURTLE_EGG);
            for (int i = 0; i < 100; i++) {
                Blocks.TURTLE_EGG.fallOn(level, level.getBlockState(p), p, z, 3);
            }
            rule.set(was, null);
        }
        { // breakProgress: the game asks only for the id of an entity, as a mob's goal gives.
            var z = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(2, 2, 3));
            level.destroyBlockProgress(z.getId(), helper.absolutePos(new BlockPos(2, 1, 3)), 5);
        }
        { // tameAndEgg
            var horse = helper.spawnWithNoFreeWill(EntityType.HORSE, new BlockPos(3, 2, 3));
            net.neoforged.neoforge.event.EventHooks.onAnimalTame(horse, owner);
            for (int i = 0; i < 40; i++) {
                var egg = new net.minecraft.world.entity.projectile.ThrownEgg(level, owner);
                egg.moveTo(helper.absoluteVec(new Vec3(3.5, 3.5, 5.5)));
                egg.setDeltaMovement(0, -1, 0);
                level.addFreshEntity(egg);
                ticks(egg, 5);
            }
        }
        { // cauldron: rain fills it by chance, so until it does
            set(helper, 6, 2, 4, Blocks.CAULDRON);
            var p = helper.absolutePos(new BlockPos(6, 2, 4));
            for (int i = 0; i < 2000 && level.getBlockState(p).is(Blocks.CAULDRON); i++) {
                Blocks.CAULDRON.handlePrecipitation(
                        level.getBlockState(p), level, p, Biome.Precipitation.RAIN);
            }
        }
        { // firework
            var rocket =
                    new FireworkRocketEntity(
                            level,
                            helper.absoluteVec(new Vec3(4.5, 4, 4.5)).x,
                            helper.absoluteVec(new Vec3(4.5, 4, 4.5)).y,
                            helper.absoluteVec(new Vec3(4.5, 4, 4.5)).z,
                            new ItemStack(Items.FIREWORK_ROCKET));
            level.addFreshEntity(rocket);
            ticks(rocket, 100);
        }
        { // fishing: the lure, the bite and the failed attempt come with the bobber's ticks
            set(helper, 4, 2, 4, Blocks.WATER);
            owner.moveTo(helper.absoluteVec(new Vec3(4.5, 2, 2.5)));
            owner.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.FISHING_ROD));
            var hook = new FishingHook(owner, level, 0, 0);
            hook.moveTo(helper.absoluteVec(new Vec3(4.5, 2.5, 4.5)));
            hook.setDeltaMovement(Vec3.ZERO);
            level.addFreshEntity(hook);
            ticks(hook, 3000);
            hook.discard();
        }
        { // worldBorder
            var border = level.getWorldBorder();
            double x = border.getCenterX();
            double z = border.getCenterZ();
            border.setCenter(x + 1, z);
            border.setCenter(x, z);
        }
    }
}
