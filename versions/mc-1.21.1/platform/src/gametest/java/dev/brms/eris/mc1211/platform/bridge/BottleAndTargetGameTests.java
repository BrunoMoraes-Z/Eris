// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.ExpBottle;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.TargetHit;
import dev.brms.eris.bridge.WaterSplash;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.animal.axolotl.Axolotl;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.ThrownExperienceBottle;
import net.minecraft.world.entity.projectile.ThrownPotion;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The target block, experience bottle and water bottle hooks of ADR-071. Every test runs within one
 * tick, ticking its own projectile.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open
public final class BottleAndTargetGameTests {

    private static final String BATCH = "eris_bottles";

    private static final BlockPos FLOOR = new BlockPos(2, 1, 2);

    private BottleAndTargetGameTests() {}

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

    private static <E extends Entity> List<E> around(GameTestHelper helper, Class<E> type) {
        Vec3 at = Vec3.atCenterOf(helper.absolutePos(FLOOR));
        return helper.getLevel()
                .getEntitiesOfClass(type, new AABB(at, at).inflate(6, 5, 6), e -> !e.isRemoved());
    }

    private static void clear(GameTestHelper helper) {
        around(helper, ExperienceOrb.class).forEach(Entity::discard);
        around(helper, Pig.class).forEach(Entity::discard);
        around(helper, Blaze.class).forEach(Entity::discard);
        around(helper, Axolotl.class).forEach(Entity::discard);
    }

    private static <E extends Entity> E drop(GameTestHelper helper, E thrown) {
        helper.setBlock(FLOOR.offset(0, 0, 1), Blocks.STONE);
        Vec3 from = Vec3.atBottomCenterOf(helper.absolutePos(FLOOR.offset(0, 2, 1)));
        thrown.moveTo(from.x, from.y, from.z, 0.0F, 90.0F);
        thrown.setDeltaMovement(0.0, -0.5, 0.0);
        for (int i = 0; i < 8 && !thrown.isRemoved(); i++) {
            thrown.tick();
        }
        require(helper, thrown.isRemoved(), "the bottle did not break");
        return thrown;
    }

    private static int experience(GameTestHelper helper) {
        int total =
                around(helper, ExperienceOrb.class).stream().mapToInt(ExperienceOrbs::total).sum();
        around(helper, ExperienceOrb.class).forEach(Entity::discard);
        return total;
    }

    private static void bottle(GameTestHelper helper) {
        drop(helper, new ThrownExperienceBottle(EntityType.EXPERIENCE_BOTTLE, helper.getLevel()));
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theBottleAndTargetMixinsAreApplied(GameTestHelper helper) {
        clear(helper);
        bottle(helper);
        Blocks.TARGET.defaultBlockState();
        for (String mixin :
                new String[] {
                    "TargetBlockMixin", "ThrownExperienceBottleMixin", "ThrownPotionMixin"
                }) {
            require(helper, MixinAudit.isApplied(mixin), mixin);
        }
        clear(helper);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theExperienceOfABottleIsThePlugins(GameTestHelper helper) {
        clear(helper);
        var hook = bridge(helper).entityHooks().projectiles().expBottle();
        List<ExpBottle> seen = new ArrayList<>();
        bottle(helper);
        int vanilla = experience(helper);
        require(helper, vanilla >= 3 && vanilla <= 11, "vanilla " + vanilla);
        try (Subscription plugin =
                hook.subscribe(
                        event -> {
                            seen.add(event);
                            event.amount(100);
                        },
                        () -> false)) {
            bottle(helper);
        }
        int edited = experience(helper);
        require(helper, edited == 100, "edited " + edited);
        require(
                helper,
                seen.size() == 1
                        && seen.get(0).effect()
                        && seen.get(0).impact().block().isPresent(),
                "event");
        try (Subscription plugin = hook.subscribe(event -> event.cancelled(true), () -> false)) {
            bottle(helper);
        }
        require(helper, experience(helper) == 0, "cancelled, but orbs");
        try (Subscription plugin =
                hook.subscribe(
                        event -> {
                            throw new IllegalStateException("plugin");
                        },
                        () -> false)) {
            bottle(helper);
        }
        require(helper, experience(helper) >= 3, "a failing plugin lost the experience");
        helper.succeed();
    }

    private static void water(GameTestHelper helper) {
        ThrownPotion thrown = new ThrownPotion(EntityType.POTION, helper.getLevel());
        thrown.setItem(PotionContents.createItemStack(Items.SPLASH_POTION, Potions.WATER));
        drop(helper, thrown);
    }

    private record Bathers(Blaze blaze, Pig burning, Axolotl axolotl) {}

    private static Bathers bathers(GameTestHelper helper) {
        clear(helper);
        Blaze blaze = helper.spawnWithNoFreeWill(EntityType.BLAZE, FLOOR.offset(1, 1, 1));
        Pig pig = helper.spawnWithNoFreeWill(EntityType.PIG, FLOOR.offset(-1, 1, 1));
        pig.igniteForSeconds(30);
        Axolotl axolotl = helper.spawnWithNoFreeWill(EntityType.AXOLOTL, FLOOR.offset(0, 1, 2));
        axolotl.setAirSupply(100);
        return new Bathers(blaze, pig, axolotl);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aWaterSplashIsRefusedOrEdited(GameTestHelper helper) {
        var hook = bridge(helper).entityHooks().projectiles().waterSplash();
        List<WaterSplash> seen = new ArrayList<>();
        Bathers bathers = bathers(helper);
        try (Subscription plugin =
                hook.subscribe(
                        event -> {
                            seen.add(event);
                            event.cancelled(true);
                        },
                        () -> false)) {
            water(helper);
        }
        require(
                helper,
                bathers.blaze().getHealth() == bathers.blaze().getMaxHealth()
                        && bathers.burning().isOnFire()
                        && bathers.axolotl().getAirSupply() == 100,
                "a refused splash acted");
        require(
                helper,
                seen.size() == 1
                        && seen.get(0).damage().size() == 1
                        && seen.get(0).extinguish().size() == 1
                        && seen.get(0).rehydrate().size() == 1,
                "lists");

        bathers = bathers(helper);
        try (Subscription plugin = hook.subscribe(event -> {}, () -> false)) {
            water(helper);
        }
        require(
                helper,
                bathers.blaze().getHealth() < bathers.blaze().getMaxHealth()
                        && !bathers.burning().isOnFire()
                        && bathers.axolotl().getAirSupply() > 100,
                "an unedited splash did not act");

        bathers = bathers(helper);
        Pig burning = bathers.burning();
        LivingEntityBridge pig = bridge(helper).living(burning);
        try (Subscription plugin =
                hook.subscribe(
                        event -> {
                            event.damage(List.of(pig));
                            event.extinguish(List.of());
                            event.rehydrate(List.of());
                        },
                        () -> false)) {
            water(helper);
        }
        require(
                helper,
                bathers.blaze().getHealth() == bathers.blaze().getMaxHealth(),
                "the spared blaze was hurt");
        require(helper, burning.getHealth() < burning.getMaxHealth(), "the named pig was not hurt");
        require(helper, bathers.axolotl().getAirSupply() == 100, "rehydrated");
        clear(helper);
        helper.succeed();
    }

    private static int power(GameTestHelper helper, BlockPos target) {
        return helper.getBlockState(target).getValue(BlockStateProperties.POWER);
    }

    private static void shoot(GameTestHelper helper, BlockPos target) {
        BlockPos at = helper.absolutePos(target);
        Arrow arrow = new Arrow(EntityType.ARROW, helper.getLevel());
        arrow.setPos(Vec3.atCenterOf(at.above()));
        helper.getBlockState(target)
                .onProjectileHit(
                        helper.getLevel(),
                        helper.getLevel().getBlockState(at),
                        new BlockHitResult(
                                Vec3.atCenterOf(at).add(0, 0.5, 0), Direction.UP, at, false),
                        arrow);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theSignalOfATargetIsThePlugins(GameTestHelper helper) {
        var hook = bridge(helper).entityHooks().projectiles().targetHit();
        BlockPos target = FLOOR.offset(1, 0, -1);
        List<TargetHit> seen = new ArrayList<>();
        Consumer<TargetHit> record = seen::add;
        helper.setBlock(target, Blocks.TARGET);
        try (Subscription plugin = hook.subscribe(record, () -> false)) {
            shoot(helper, target);
        }
        require(helper, power(helper, target) == 15, "centre " + power(helper, target));
        require(helper, seen.get(0).strength() == 15, "strength");
        helper.setBlock(target, Blocks.AIR);
        helper.setBlock(target, Blocks.TARGET);
        // A tick of the first shot may still be pending at this place, so use another one.
        BlockPos second = target.offset(-2, 0, 0);
        helper.setBlock(second, Blocks.TARGET);
        try (Subscription plugin = hook.subscribe(event -> event.strength(3), () -> false)) {
            shoot(helper, second);
        }
        require(helper, power(helper, second) == 3, "edited " + power(helper, second));
        BlockPos third = target.offset(0, 0, 2);
        helper.setBlock(third, Blocks.TARGET);
        try (Subscription plugin = hook.subscribe(event -> event.cancelled(true), () -> false)) {
            shoot(helper, third);
        }
        require(helper, power(helper, third) == 0, "refused " + power(helper, third));
        try (Subscription plugin =
                hook.subscribe(event -> helper.setBlock(third, Blocks.AIR), () -> false)) {
            shoot(helper, third);
        }
        helper.assertBlockPresent(Blocks.AIR, third);
        helper.setBlock(target, Blocks.AIR);
        helper.setBlock(second, Blocks.AIR);
        helper.succeed();
    }
}
