// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.AreaEffectCloudBridge;
import dev.brms.eris.bridge.CloudPotion;
import dev.brms.eris.bridge.EffectInfo;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.LingeringSplash;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.PotionSplash;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.mixin.AreaEffectCloudAccess;
import dev.brms.eris.mc1211.platform.mixin.ArrowAccess;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.ThrownPotion;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The potion hooks of ADR-065, each with no other hook subscribed. Every test runs within one tick,
 * ticking its potion itself.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open
public final class ProjectilePotionGameTests {

    private static final String BATCH = "eris_items";

    private static final BlockPos FLOOR = new BlockPos(2, 1, 2);

    private ProjectilePotionGameTests() {}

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

    private static Subscription splashes(GameTestHelper helper, Consumer<PotionSplash> handler) {
        return bridge(helper)
                .entityHooks()
                .projectiles()
                .potionSplash()
                .subscribe(handler, () -> false);
    }

    private static Subscription clouds(GameTestHelper helper, Consumer<LingeringSplash> handler) {
        return bridge(helper)
                .entityHooks()
                .projectiles()
                .lingeringSplash()
                .subscribe(handler, () -> false);
    }

    private static <E extends Entity> List<E> around(GameTestHelper helper, Class<E> type) {
        Vec3 at = Vec3.atCenterOf(helper.absolutePos(FLOOR));
        return helper.getLevel()
                .getEntitiesOfClass(type, new AABB(at, at).inflate(12, 8, 12), e -> !e.isRemoved());
    }

    private static void clear(GameTestHelper helper) {
        around(helper, Pig.class).forEach(Entity::discard);
        around(helper, AreaEffectCloud.class).forEach(Entity::discard);
        around(helper, ThrownPotion.class).forEach(Entity::discard);
    }

    private static Pig pig(GameTestHelper helper, int x) {
        return helper.spawnWithNoFreeWill(EntityType.PIG, FLOOR.offset(x, 1, 0));
    }

    /** Drops a potion onto the floor beside the pigs and ticks it until it breaks. */
    private static ThrownPotion shatter(GameTestHelper helper, Item item, Holder<Potion> potion) {
        helper.setBlock(FLOOR.offset(0, 0, 1), Blocks.STONE);
        ThrownPotion thrown = new ThrownPotion(EntityType.POTION, helper.getLevel());
        thrown.setItem(PotionContents.createItemStack(item, potion));
        Vec3 from = Vec3.atBottomCenterOf(helper.absolutePos(FLOOR.offset(0, 2, 1)));
        thrown.moveTo(from.x, from.y, from.z, 0.0F, 90.0F);
        thrown.setDeltaMovement(0.0, -0.5, 0.0);
        for (int i = 0; i < 8 && !thrown.isRemoved(); i++) {
            thrown.tick();
        }
        require(helper, thrown.isRemoved(), "the potion did not break");
        return thrown;
    }

    private static int poison(Pig pig) {
        MobEffectInstance effect = pig.getEffect(MobEffects.POISON);
        return effect == null ? 0 : effect.getDuration();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void thePotionMixinsAreApplied(GameTestHelper helper) {
        clear(helper);
        shatter(helper, Items.SPLASH_POTION, Potions.WATER);
        helper.spawn(EntityType.AREA_EFFECT_CLOUD, FLOOR.above()).discard();
        for (String mixin : new String[] {"ThrownPotionMixin", "AreaEffectCloudAccess"}) {
            require(helper, MixinAudit.isApplied(mixin), mixin);
        }
        helper.succeed();
    }

    /** What the bridge form cannot express survives a write of the effects it left as they were. */
    @GameTest(template = "empty", batch = BATCH)
    public static void writingAPotionKeepsTheEffectsItDidNotChange(GameTestHelper helper) {
        clear(helper);
        MobEffectInstance hidden =
                new MobEffectInstance(
                        MobEffects.POISON,
                        100,
                        1,
                        false,
                        true,
                        true,
                        new MobEffectInstance(MobEffects.POISON, 900));
        hidden.getCures().clear();
        MobEffectInstance changed = new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 200);
        PotionContents contents =
                new PotionContents(
                        Optional.of(Potions.SWIFTNESS), Optional.empty(), List.of(hidden, changed));
        AreaEffectCloud cloud = helper.spawn(EntityType.AREA_EFFECT_CLOUD, FLOOR.above());
        cloud.setPotionContents(contents);
        Arrow arrow = helper.spawn(EntityType.ARROW, FLOOR.above(2));
        ((ArrowAccess) arrow).eris$setPotionContents(contents);

        AreaEffectCloudBridge asCloud =
                bridge(helper).entity(cloud).areaEffectCloud().orElseThrow();
        EntityBridge asArrow = bridge(helper).entity(arrow);
        for (boolean onCloud : new boolean[] {true, false}) {
            CloudPotion read = onCloud ? asCloud.potion() : asArrow.arrowPotion().orElseThrow();
            EffectInfo speed = read.customEffects().get(1);
            CloudPotion edited =
                    new CloudPotion(
                            read.potionKey(),
                            read.color(),
                            List.of(
                                    read.customEffects().get(0),
                                    new EffectInfo(speed.key(), 50, 0, false, true, true)));
            if (onCloud) {
                asCloud.setPotion(edited);
            } else {
                asArrow.setArrowPotion(edited);
            }
            PotionContents written =
                    onCloud
                            ? ((AreaEffectCloudAccess) cloud).eris$potionContents()
                            : ((ArrowAccess) arrow).eris$potionContents();
            // customEffects() answers copies; getAllEffects() has the instances, the base first.
            List<MobEffectInstance> all = new ArrayList<>();
            written.getAllEffects().forEach(all::add);
            require(helper, all.stream().anyMatch(e -> e == hidden), "rebuilt: " + all);
            List<MobEffectInstance> now = written.customEffects();
            require(helper, now.size() == 2, "" + now);
            require(helper, now.get(1).getDuration() == 50, "not written: " + now.get(1));
        }
        cloud.discard();
        arrow.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anUneditedSplashIsTheGamesOwn(GameTestHelper helper) {
        clear(helper);
        Pig near = pig(helper, 0);
        Pig far = pig(helper, 2);
        shatter(helper, Items.SPLASH_POTION, Potions.POISON);
        int nearGame = poison(near);
        int farGame = poison(far);
        require(helper, nearGame > farGame && farGame > 0, "control " + nearGame + " " + farGame);
        clear(helper);

        near = pig(helper, 0);
        far = pig(helper, 2);
        List<PotionSplash> seen = new ArrayList<>();
        try (Subscription plugin = splashes(helper, seen::add)) {
            shatter(helper, Items.SPLASH_POTION, Potions.POISON);
        }
        require(helper, seen.size() == 1, "events " + seen.size());
        require(helper, seen.get(0).affected().size() == 2, "affected");
        require(helper, seen.get(0).impact().block().isPresent(), "impact");
        require(helper, poison(near) == nearGame && poison(far) == farGame, "not the game's");
        clear(helper);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedSplashAppliesNothing(GameTestHelper helper) {
        clear(helper);
        Pig near = pig(helper, 0);
        try (Subscription plugin = splashes(helper, event -> event.cancelled(true))) {
            ThrownPotion potion = shatter(helper, Items.SPLASH_POTION, Potions.POISON);
            require(helper, potion.isRemoved(), "the potion is gone");
        }
        require(helper, poison(near) == 0, "poisoned " + poison(near));
        clear(helper);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anEditedSplashActsOnTheList(GameTestHelper helper) {
        clear(helper);
        Pig spared = pig(helper, 0);
        Pig removed = pig(helper, 1);
        Pig added = pig(helper, 9);
        try (Subscription plugin =
                splashes(
                        helper,
                        event -> {
                            List<PotionSplash.Affected> wanted = new ArrayList<>();
                            wanted.add(
                                    new PotionSplash.Affected(bridge(helper).living(spared), 0.0));
                            wanted.add(
                                    new PotionSplash.Affected(bridge(helper).living(added), 0.5));
                            event.affected(wanted);
                        })) {
            shatter(helper, Items.SPLASH_POTION, Potions.POISON);
        }
        require(helper, poison(spared) == 0, "intensity 0: " + poison(spared));
        require(helper, poison(removed) == 0, "not listed: " + poison(removed));
        require(helper, poison(added) == 450, "added at half: " + poison(added));
        clear(helper);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anEffectlessSplashFiresAndWaterDoesNot(GameTestHelper helper) {
        clear(helper);
        List<PotionSplash> seen = new ArrayList<>();
        try (Subscription plugin = splashes(helper, seen::add)) {
            shatter(helper, Items.SPLASH_POTION, Potions.WATER);
            require(helper, seen.isEmpty(), "water fired");
            shatter(helper, Items.SPLASH_POTION, Potions.MUNDANE);
        }
        require(helper, seen.size() == 1, "events " + seen.size());
        clear(helper);
        helper.succeed();
    }

    private static AreaEffectCloud onlyCloud(GameTestHelper helper) {
        List<AreaEffectCloud> clouds = around(helper, AreaEffectCloud.class);
        require(helper, clouds.size() == 1, "clouds " + clouds.size());
        return clouds.get(0);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aLingeringCloudCanBeEditedOrRefused(GameTestHelper helper) {
        clear(helper);
        try (Subscription plugin = clouds(helper, event -> event.cancelled(true))) {
            shatter(helper, Items.LINGERING_POTION, Potions.POISON);
        }
        require(helper, around(helper, AreaEffectCloud.class).isEmpty(), "refused");

        try (Subscription plugin =
                clouds(
                        helper,
                        event -> {
                            AreaEffectCloudBridge cloud =
                                    event.cloud().areaEffectCloud().orElseThrow();
                            require(helper, cloud.radius() == 3.0F, "radius " + cloud.radius());
                            require(
                                    helper,
                                    cloud.potion()
                                            .potionKey()
                                            .equals(Optional.of("minecraft:poison")),
                                    "potion " + cloud.potion());
                            cloud.setRadius(5.0F);
                            cloud.setRadiusOnUse(-1.0F);
                            cloud.setRadiusPerTick(-0.25F);
                            cloud.setDuration(40);
                            cloud.setDurationOnUse(3);
                            cloud.setWaitTime(7);
                            cloud.setReapplicationDelay(9);
                            cloud.setPotion(
                                    new CloudPotion(
                                            Optional.of("minecraft:swiftness"),
                                            OptionalInt.of(0x123456),
                                            List.of(
                                                    new EffectInfo(
                                                            "minecraft:glowing",
                                                            100,
                                                            1,
                                                            false,
                                                            true,
                                                            true))));
                            boolean refused = false;
                            try {
                                cloud.setPotion(
                                        new CloudPotion(
                                                Optional.of("minecraft:no_such"),
                                                OptionalInt.empty(),
                                                List.of()));
                            } catch (IllegalArgumentException expected) {
                                refused = true;
                            }
                            require(helper, refused, "an unknown potion was taken");
                        })) {
            shatter(helper, Items.LINGERING_POTION, Potions.POISON);
        }
        AreaEffectCloud added = onlyCloud(helper);
        AreaEffectCloudBridge view = bridge(helper).entity(added).areaEffectCloud().orElseThrow();
        require(helper, view.radius() == 5.0F && view.radiusOnUse() == -1.0F, "radius");
        require(helper, view.radiusPerTick() == -0.25F, "per tick");
        require(helper, view.duration() == 40 && view.durationOnUse() == 3, "duration");
        require(helper, view.waitTime() == 7 && view.reapplicationDelay() == 9, "times");
        require(
                helper,
                view.potion().potionKey().equals(Optional.of("minecraft:swiftness"))
                        && view.potion().color().getAsInt() == 0x123456
                        && view.potion().customEffects().size() == 1,
                "potion " + view.potion());
        require(
                helper,
                bridge(helper).entity(pig(helper, 0)).areaEffectCloud().isEmpty(),
                "a pig is no cloud");
        clear(helper);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anEffectlessCloudNeedsAPluginToStay(GameTestHelper helper) {
        clear(helper);
        shatter(helper, Items.LINGERING_POTION, Potions.MUNDANE);
        require(helper, around(helper, AreaEffectCloud.class).isEmpty(), "the game's own");

        List<LingeringSplash> seen = new ArrayList<>();
        try (Subscription plugin = clouds(helper, seen::add)) {
            shatter(helper, Items.LINGERING_POTION, Potions.MUNDANE);
        }
        require(helper, seen.size() == 1, "events " + seen.size());
        require(helper, around(helper, AreaEffectCloud.class).isEmpty(), "listener alone");

        try (Subscription plugin = clouds(helper, event -> event.allowEmptyCloud(true))) {
            shatter(helper, Items.LINGERING_POTION, Potions.MUNDANE);
        }
        onlyCloud(helper).discard();

        try (Subscription plugin =
                clouds(
                        helper,
                        event ->
                                event.cloud()
                                        .areaEffectCloud()
                                        .orElseThrow()
                                        .setPotion(
                                                new CloudPotion(
                                                        Optional.of("minecraft:poison"),
                                                        OptionalInt.empty(),
                                                        List.of())))) {
            shatter(helper, Items.LINGERING_POTION, Potions.MUNDANE);
        }
        onlyCloud(helper).discard();

        // Effects a plugin took away leave an empty cloud too.
        Consumer<LingeringSplash> emptied =
                event -> event.cloud().areaEffectCloud().orElseThrow().setPotion(CloudPotion.EMPTY);
        try (Subscription plugin = clouds(helper, emptied)) {
            shatter(helper, Items.LINGERING_POTION, Potions.POISON);
        }
        require(helper, around(helper, AreaEffectCloud.class).isEmpty(), "emptied");
        try (Subscription plugin =
                clouds(helper, emptied.andThen(event -> event.allowEmptyCloud(true)))) {
            shatter(helper, Items.LINGERING_POTION, Potions.POISON);
        }
        onlyCloud(helper);
        clear(helper);
        helper.succeed();
    }

    /** The members protection plugins read in the damage, block-change and click events. */
    @GameTest(template = "empty", batch = BATCH)
    public static void arrowFallingBlockAndSaddleMembersActOnTheGame(GameTestHelper helper) {
        clear(helper);
        Arrow arrow = helper.spawn(EntityType.ARROW, FLOOR.above(2));
        EntityBridge view = bridge(helper).entity(arrow);
        require(helper, view.arrowPotion().orElseThrow().equals(CloudPotion.EMPTY), "no potion");
        require(helper, view.arrowColor() == -1, "no colour " + view.arrowColor());
        CloudPotion wanted =
                new CloudPotion(
                        Optional.of("minecraft:poison"),
                        OptionalInt.of(0xFF0000),
                        List.of(new EffectInfo("minecraft:slowness", 200, 1, false, true, true)));
        view.setArrowPotion(wanted);
        require(helper, view.arrowPotion().orElseThrow().equals(wanted), "read back");
        require(helper, arrow.getColor() == 0xFF0000, "colour " + arrow.getColor());
        arrow.discard();

        FallingBlockEntity falling =
                FallingBlockEntity.fall(
                        helper.getLevel(),
                        helper.absolutePos(FLOOR.above(3)),
                        Blocks.SAND.defaultBlockState());
        EntityBridge fallingView = bridge(helper).entity(falling);
        require(helper, fallingView.dropsItem(), "drops by default");
        fallingView.setDropsItem(false);
        require(helper, !falling.dropItem, "not written");
        require(helper, fallingView.arrowPotion().isEmpty(), "not an arrow");
        falling.discard();

        Pig pig = pig(helper, 0);
        LivingEntityBridge living = bridge(helper).living(pig);
        require(helper, !living.isSaddled(), "no saddle");
        living.setSaddled(true);
        require(helper, pig.isSaddled() && living.isSaddled(), "saddled");
        living.setSaddled(false);
        require(helper, !pig.isSaddled(), "taken off");
        var strider = helper.spawn(net.minecraft.world.entity.EntityType.STRIDER, 2, 2, 2);
        var ridden = (dev.brms.eris.bridge.LivingEntityBridge) bridge(helper).entity(strider);
        require(helper, !ridden.isSaddled(), "a strider without a saddle");
        ridden.setSaddled(true);
        require(helper, strider.isSaddled() && ridden.isSaddled(), "a saddled strider");
        ridden.setSaddled(false);
        require(helper, !strider.isSaddled(), "the strider's saddle taken off");
        require(
                helper,
                MixinAudit.isApplied("ArrowAccess") && MixinAudit.isApplied("PigAccess"),
                "accessors");
        clear(helper);
        helper.succeed();
    }
}
