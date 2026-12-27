// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.EntityShootBow;
import dev.brms.eris.bridge.ProjectileHit;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.PluginSpawnRefusal;
import dev.brms.eris.mc1211.platform.TestModBows;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.monster.AbstractSkeleton;
import net.minecraft.world.entity.monster.Illusioner;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BellBlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The hit and bow hooks of ADR-065, each with no other hook subscribed. Every test runs within one
 * tick, ticking its projectiles itself, so no listener of another test is active meanwhile.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings({"try", "removal"}) // a subscription is held open; the mock server player
public final class ProjectileHitGameTests {

    private static final String BATCH = "eris_items";

    private static final BlockPos FLOOR = new BlockPos(2, 1, 2);

    private ProjectileHitGameTests() {}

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

    private static Subscription hits(GameTestHelper helper, Consumer<ProjectileHit> handler) {
        return bridge(helper).entityHooks().projectiles().hit().subscribe(handler, () -> false);
    }

    /**
     * Subscribes the shot hook and, until closed, takes the spawn hook's share out of the arming:
     * the test plugins of this server listen for spawns, which would hide a shot hook that does not
     * arm the ammunition refund by itself.
     */
    private static Subscription shots(GameTestHelper helper, Consumer<EntityShootBow> handler) {
        Subscription shot =
                bridge(helper)
                        .entityHooks()
                        .projectiles()
                        .shootBow()
                        .subscribe(handler, () -> false);
        PluginSpawnRefusal.armed(false);
        require(helper, PluginSpawnRefusal.armed(), "the shot hook does not arm the refund");
        return () -> {
            shot.close();
            PluginSpawnRefusal.armed(bridge(helper).entityHooks().spawn().hasSubscribers());
        };
    }

    private static <E extends Entity> List<E> around(GameTestHelper helper, Class<E> type) {
        Vec3 at = Vec3.atCenterOf(helper.absolutePos(FLOOR));
        return helper.getLevel()
                .getEntitiesOfClass(type, new AABB(at, at).inflate(3, 8, 3), e -> !e.isRemoved());
    }

    private static void clear(GameTestHelper helper) {
        around(helper, Entity.class).stream()
                .filter(e -> !(e instanceof Player))
                .forEach(Entity::discard);
    }

    /** A projectile two blocks above {@code floor}, falling. */
    private static Projectile falling(GameTestHelper helper, EntityType<?> type, BlockPos floor) {
        Projectile projectile = (Projectile) type.create(helper.getLevel());
        Vec3 from = Vec3.atBottomCenterOf(helper.absolutePos(floor)).add(0.0, 3.0, 0.0);
        projectile.moveTo(from.x, from.y, from.z, 0.0F, 90.0F);
        projectile.setDeltaMovement(0.0, -0.9, 0.0);
        return projectile;
    }

    private static void fly(Projectile projectile) {
        for (int i = 0; i < 8 && !projectile.isRemoved(); i++) {
            projectile.tick();
        }
    }

    private static int power(GameTestHelper helper) {
        return helper.getBlockState(FLOOR).getValue(BlockStateProperties.POWER);
    }

    /** A fresh target: one with a pending tick from the last hit would not react again. */
    private static void target(GameTestHelper helper) {
        BlockPos at = helper.absolutePos(FLOOR);
        helper.setBlock(FLOOR, Blocks.AIR);
        helper.getLevel().getBlockTicks().clearArea(new BoundingBox(at));
        helper.setBlock(FLOOR, Blocks.TARGET);
    }

    private static Player archer(GameTestHelper helper, ItemStack weapon, ItemStack ammo) {
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        Vec3 above = Vec3.atBottomCenterOf(helper.absolutePos(FLOOR.above(2)));
        player.moveTo(above.x, above.y, above.z, 0.0F, -90.0F); // straight up
        player.setItemInHand(InteractionHand.MAIN_HAND, weapon);
        if (!ammo.isEmpty()) {
            player.getInventory().setItem(5, ammo);
        }
        return player;
    }

    private static int arrows(Player player) {
        return player.getInventory().countItem(Items.ARROW);
    }

    private static void release(GameTestHelper helper, Player player) {
        ItemStack bow = player.getMainHandItem();
        bow.releaseUsing(helper.getLevel(), player, bow.getUseDuration(player) - 30);
    }

    private static ItemStack enchanted(
            GameTestHelper helper,
            ItemStack stack,
            net.minecraft.resources.ResourceKey<Enchantment> enchantment) {
        stack.enchant(
                helper.getLevel()
                        .registryAccess()
                        .lookupOrThrow(Registries.ENCHANTMENT)
                        .getOrThrow(enchantment),
                1);
        return stack;
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theHitAndBowMixinsAreApplied(GameTestHelper helper) {
        clear(helper);
        helper.spawn(EntityType.SKELETON, FLOOR.above());
        helper.spawn(EntityType.ILLUSIONER, FLOOR.above());
        falling(helper, EntityType.ARROW, FLOOR);
        for (String mixin :
                new String[] {
                    "ProjectileImpactEventMixin",
                    "ProjectileHitMixin",
                    "AbstractArrowHitMixin",
                    "AbstractSkeletonShotMixin",
                    "IllusionerShotMixin"
                }) {
            require(helper, MixinAudit.isApplied(mixin), mixin);
        }
        clear(helper);
        helper.succeed();
    }

    private static final List<EntityType<?>> THROWN =
            List.of(
                    EntityType.ARROW,
                    EntityType.SPECTRAL_ARROW,
                    EntityType.TRIDENT,
                    EntityType.SNOWBALL,
                    EntityType.EGG,
                    EntityType.ENDER_PEARL,
                    EntityType.POTION,
                    EntityType.EXPERIENCE_BOTTLE,
                    EntityType.LLAMA_SPIT,
                    EntityType.SMALL_FIREBALL,
                    EntityType.WIND_CHARGE);

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedBlockHitLandsWithoutTheReaction(GameTestHelper helper) {
        for (EntityType<?> type : THROWN) {
            clear(helper);
            target(helper);
            Projectile control = falling(helper, type, FLOOR);
            fly(control);
            boolean reacts = power(helper) > 0;

            clear(helper);
            target(helper);
            List<ProjectileHit> seen = new ArrayList<>();
            Projectile refused = falling(helper, type, FLOOR);
            try (Subscription plugin =
                    hits(
                            helper,
                            event -> {
                                seen.add(event);
                                event.cancelled(true);
                            })) {
                fly(refused);
            }
            require(helper, !seen.isEmpty(), type + ": no event");
            require(helper, seen.get(0).impact().block().isPresent(), type + ": no block");
            require(helper, reacts && power(helper) == 0, type + ": reacts " + power(helper));
            // It must never go through the block: it ends where the game's own landing ends.
            require(
                    helper,
                    Math.abs(refused.getY() - control.getY()) < 0.05,
                    type + " flew on: " + refused.getY() + " instead of " + control.getY());
            require(
                    helper,
                    refused.isRemoved() == control.isRemoved(),
                    type + ": not the game's landing");
        }
        clear(helper);
        helper.setBlock(FLOOR, Blocks.AIR);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedHitLeavesTntAndTheChorusFlower(GameTestHelper helper) {
        clear(helper);
        try (Subscription plugin = hits(helper, event -> event.cancelled(true))) {
            helper.setBlock(FLOOR, Blocks.TNT);
            Projectile arrow = falling(helper, EntityType.ARROW, FLOOR);
            arrow.setRemainingFireTicks(200);
            fly(arrow);
            helper.assertBlockPresent(Blocks.TNT, FLOOR);
            clear(helper);
            helper.setBlock(FLOOR.below(), Blocks.END_STONE);
            helper.setBlock(FLOOR, Blocks.CHORUS_FLOWER);
            fly(falling(helper, EntityType.SNOWBALL, FLOOR));
            helper.assertBlockPresent(Blocks.CHORUS_FLOWER, FLOOR);
        }
        fly(falling(helper, EntityType.SNOWBALL, FLOOR));
        helper.assertBlockPresent(Blocks.AIR, FLOOR);
        helper.setBlock(FLOOR.below(), Blocks.AIR);
        clear(helper);
        helper.succeed();
    }

    /** Shoots an arrow at the side of a bell and says whether it swung. */
    private static boolean rings(GameTestHelper helper) {
        helper.setBlock(FLOOR, Blocks.AIR);
        helper.setBlock(FLOOR.below(), Blocks.STONE);
        helper.setBlock(FLOOR, Blocks.BELL);
        Projectile arrow = (Projectile) EntityType.ARROW.create(helper.getLevel());
        Vec3 from = Vec3.atBottomCenterOf(helper.absolutePos(FLOOR)).add(0.0, 0.4, -2.0);
        arrow.moveTo(from.x, from.y, from.z, 0.0F, 0.0F);
        arrow.setDeltaMovement(0.0, 0.0, 0.9);
        fly(arrow);
        arrow.discard();
        BellBlockEntity bell = (BellBlockEntity) helper.getBlockEntity(FLOOR);
        return bell.shaking;
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedHitDoesNotRingABell(GameTestHelper helper) {
        clear(helper);
        require(helper, rings(helper), "control: the bell did not ring");
        try (Subscription plugin = hits(helper, event -> event.cancelled(true))) {
            require(helper, !rings(helper), "the bell rang");
        }
        helper.setBlock(FLOOR, Blocks.AIR);
        helper.setBlock(FLOOR.below(), Blocks.AIR);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedEntityHitFliesOn(GameTestHelper helper) {
        for (EntityType<?> type : THROWN) {
            clear(helper);
            helper.setBlock(FLOOR.below(), Blocks.AIR);
            Pig pig = helper.spawnWithNoFreeWill(EntityType.PIG, FLOOR);
            float health = pig.getHealth();
            List<ProjectileHit> seen = new ArrayList<>();
            Projectile projectile = falling(helper, type, FLOOR);
            try (Subscription plugin =
                    hits(
                            helper,
                            event -> {
                                if (event.impact().entity().isPresent()) {
                                    seen.add(event);
                                    event.cancelled(true);
                                } else {
                                    event.projectile().remove();
                                }
                            })) {
                for (int i = 0; i < 3 && !projectile.isRemoved(); i++) {
                    projectile.tick();
                }
            }
            require(helper, !seen.isEmpty(), type + ": no event");
            require(helper, pig.getHealth() == health, type + ": the pig was hurt");
            require(helper, pig.getRemainingFireTicks() <= 0, type + ": the pig burns");
            require(helper, !projectile.isRemoved(), type + ": it did not fly on");
        }
        clear(helper);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPiercingArrowDoesNotHitARefusedEntityAgain(GameTestHelper helper) {
        clear(helper);
        Pig pig = helper.spawnWithNoFreeWill(EntityType.PIG, FLOOR);
        float health = pig.getHealth();
        Vec3 from = pig.position().add(0.0, 1.6, 0.0);
        ItemStack crossbow =
                enchanted(helper, new ItemStack(Items.CROSSBOW), Enchantments.PIERCING);
        Arrow arrow =
                new Arrow(
                        helper.getLevel(),
                        from.x,
                        from.y,
                        from.z,
                        new ItemStack(Items.ARROW),
                        crossbow);
        require(helper, arrow.getPierceLevel() > 0, "not piercing");
        arrow.setDeltaMovement(0.0, -0.3, 0.0);
        List<ProjectileHit> seen = new ArrayList<>();
        try (Subscription plugin =
                hits(
                        helper,
                        event -> {
                            if (event.impact().entity().isPresent()) {
                                seen.add(event);
                                event.cancelled(true);
                            }
                        })) {
            for (int i = 0; i < 4; i++) {
                arrow.tick();
            }
        }
        require(helper, seen.size() == 1, "events: " + seen.size());
        require(helper, pig.getHealth() == health, "the pig was hurt");
        clear(helper);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedShotCostsNothing(GameTestHelper helper) {
        clear(helper);
        List<EntityShootBow> seen = new ArrayList<>();
        try (Subscription plugin =
                shots(
                        helper,
                        event -> {
                            seen.add(event);
                            event.cancelled(true);
                        })) {
            for (int count : new int[] {1, 3}) {
                Player player =
                        archer(helper, new ItemStack(Items.BOW), new ItemStack(Items.ARROW, count));
                release(helper, player);
                require(helper, arrows(player) == count, "arrows " + arrows(player));
                require(
                        helper,
                        player.getInventory().getItem(5).getCount() == count,
                        "the arrows left their slot");
                require(helper, player.getMainHandItem().getDamageValue() == 0, "worn");
            }
            Player infinity =
                    archer(
                            helper,
                            enchanted(helper, new ItemStack(Items.BOW), Enchantments.INFINITY),
                            new ItemStack(Items.ARROW));
            release(helper, infinity);
            require(helper, arrows(infinity) == 1, "infinity: " + arrows(infinity));
            Player creative = helper.makeMockPlayer(GameType.CREATIVE);
            creative.getAbilities().instabuild = true;
            creative.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BOW));
            release(helper, creative);
            require(helper, arrows(creative) == 0, "creative: " + arrows(creative));

            // A Multishot crossbow keeps its charge and only one question is asked.
            ItemStack crossbow =
                    enchanted(helper, new ItemStack(Items.CROSSBOW), Enchantments.MULTISHOT);
            crossbow.set(
                    DataComponents.CHARGED_PROJECTILES,
                    ChargedProjectiles.of(
                            List.of(
                                    new ItemStack(Items.ARROW),
                                    new ItemStack(Items.ARROW),
                                    new ItemStack(Items.ARROW))));
            Player crossbowman = archer(helper, crossbow, ItemStack.EMPTY);
            int before = seen.size();
            crossbow.use(helper.getLevel(), crossbowman, InteractionHand.MAIN_HAND);
            require(helper, seen.size() == before + 1, "asked " + (seen.size() - before));
            require(
                    helper,
                    crossbow.getOrDefault(
                                            DataComponents.CHARGED_PROJECTILES,
                                            ChargedProjectiles.EMPTY)
                                    .getItems()
                                    .size()
                            == 3,
                    "the crossbow is not charged");
            require(helper, crossbow.getDamageValue() == 0, "the crossbow is worn");
        }
        require(helper, around(helper, AbstractArrow.class).isEmpty(), "an arrow flew");
        EntityShootBow first = seen.get(0);
        require(helper, first.bow().typeKey().equals("minecraft:bow"), "bow");
        require(helper, first.consumable().typeKey().equals("minecraft:arrow"), "consumable");
        require(helper, !first.offHand() && first.force() > 2.9F, "force " + first.force());
        clear(helper);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anArrowAHandlerAddedIsNotGivenBack(GameTestHelper helper) {
        clear(helper);
        Player player = archer(helper, new ItemStack(Items.BOW), new ItemStack(Items.ARROW, 3));
        try (Subscription plugin =
                shots(
                        helper,
                        event -> {
                            Entity arrow = ((McEntity) event.projectile()).live();
                            helper.getLevel().addFreshEntity(arrow);
                            event.cancelled(true);
                        })) {
            release(helper, player);
        }
        require(helper, around(helper, AbstractArrow.class).size() == 1, "the arrow is gone");
        require(helper, arrows(player) == 2, "duplicated: " + arrows(player));
        clear(helper);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedModBowShotCostsWhatItDrew(GameTestHelper helper) {
        clear(helper);
        try (Subscription plugin = shots(helper, event -> event.cancelled(true))) {
            Player player = archer(helper, new ItemStack(TestModBows.PAIR_BOW), ItemStack.EMPTY);
            player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.ARROW, 5));
            release(helper, player);
            require(helper, arrows(player) == 5, "pair bow: " + arrows(player));
        }
        clear(helper);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aReplacedArrowIsNotAddedButCosts(GameTestHelper helper) {
        clear(helper);
        Player player = archer(helper, new ItemStack(Items.BOW), new ItemStack(Items.ARROW, 3));
        try (Subscription plugin = shots(helper, event -> event.projectileReplaced(true))) {
            release(helper, player);
        }
        require(helper, arrows(player) == 2, "arrows " + arrows(player));
        require(helper, player.getMainHandItem().getDamageValue() == 1, "not worn");
        require(helper, around(helper, AbstractArrow.class).isEmpty(), "an arrow flew");

        try (Subscription plugin = shots(helper, event -> {})) {
            release(helper, player);
        }
        require(helper, around(helper, AbstractArrow.class).size() == 1, "allowed: no arrow");
        require(helper, arrows(player) == 1, "allowed: arrows " + arrows(player));
        clear(helper);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void skeletonsAndIllusionersAreAsked(GameTestHelper helper) {
        clear(helper);
        AbstractSkeleton skeleton = helper.spawnWithNoFreeWill(EntityType.SKELETON, FLOOR.above());
        Illusioner illusioner = helper.spawnWithNoFreeWill(EntityType.ILLUSIONER, FLOOR.above());
        Pig target = helper.spawnWithNoFreeWill(EntityType.PIG, FLOOR.above(3));
        skeleton.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BOW));
        illusioner.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BOW));
        for (int mode = 0; mode < 3; mode++) {
            final int chosen = mode;
            List<EntityShootBow> seen = new ArrayList<>();
            try (Subscription plugin =
                    shots(
                            helper,
                            event -> {
                                seen.add(event);
                                event.cancelled(chosen == 1);
                                event.projectileReplaced(chosen == 2);
                            })) {
                skeleton.performRangedAttack(target, 1.0F);
                illusioner.performRangedAttack(target, 1.0F);
            }
            require(helper, seen.size() == 2, "asked " + seen.size());
            require(helper, seen.get(0).force() == 0.8F, "force " + seen.get(0).force());
            int flew = around(helper, AbstractArrow.class).size();
            require(helper, flew == (mode == 0 ? 2 : 0), "mode " + mode + ": " + flew);
            around(helper, AbstractArrow.class).forEach(Entity::discard);
        }
        try (Subscription plugin = shots(helper, event -> event.bow().setCount(0))) {
            skeleton.performRangedAttack(target, 1.0F);
        }
        require(helper, skeleton.getMainHandItem().isEmpty(), "the mob's bow was not written");
        clear(helper);
        helper.succeed();
    }
}
