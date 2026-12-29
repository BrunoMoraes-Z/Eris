// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.EggThrow;
import dev.brms.eris.bridge.EntityBlockChange;
import dev.brms.eris.bridge.EntitySpawn;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.AmmoRefund;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.TestModBows;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Chicken;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.ThrownEgg;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingGetProjectileEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Refused projectiles cost neither ammunition nor durability, the egg hook and the falling block
 * hooks. Hooks are global, so every listener looks only at what is near its own test.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings({"try", "removal"}) // a subscription is held open; the mock server player
public final class ProjectileGameTests {

    private static final String BATCH = "eris_items";

    private static final BlockPos FLOOR = new BlockPos(2, 1, 2);

    private ProjectileGameTests() {}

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

    private static boolean near(GameTestHelper helper, double x, double z) {
        Vec3 at = Vec3.atCenterOf(helper.absolutePos(FLOOR));
        return Math.abs(x - at.x) < 4 && Math.abs(z - at.z) < 4;
    }

    private static Subscription refuse(GameTestHelper helper) {
        Consumer<EntitySpawn> listener =
                spawn -> {
                    var where = spawn.entity().location();
                    if (near(helper, where.x(), where.z())) {
                        spawn.cancelled(true);
                    }
                };
        return bridge(helper).entityHooks().spawn().subscribe(listener, () -> true);
    }

    private static <E extends Entity> List<E> around(GameTestHelper helper, Class<E> type) {
        Vec3 at = Vec3.atCenterOf(helper.absolutePos(FLOOR));
        return helper.getLevel()
                .getEntitiesOfClass(type, new AABB(at, at).inflate(3, 6, 3), e -> !e.isRemoved());
    }

    private static void clear(GameTestHelper helper) {
        around(helper, Entity.class).stream()
                .filter(e -> !(e instanceof Player))
                .forEach(Entity::discard);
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

    private static void shootBow(GameTestHelper helper, Player player) {
        ItemStack bow = player.getMainHandItem();
        bow.releaseUsing(helper.getLevel(), player, bow.getUseDuration(player) - 30);
    }

    private static ItemStack enchanted(
            GameTestHelper helper,
            ItemStack stack,
            net.minecraft.resources.ResourceKey<net.minecraft.world.item.enchantment.Enchantment>
                    enchantment) {
        stack.enchant(
                helper.getLevel()
                        .registryAccess()
                        .lookupOrThrow(Registries.ENCHANTMENT)
                        .getOrThrow(enchantment),
                1);
        return stack;
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void projectileMixinsAreApplied(GameTestHelper helper) {
        for (String mixin :
                new String[] {
                    "ProjectileWeaponRefusalMixin",
                    "FishingRodRefusalMixin",
                    "ThrownEggMixin",
                    "FallingBlockEntityMixin"
                }) {
            require(helper, MixinAudit.isApplied(mixin), mixin);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedArrowStaysAndTheBowIsNotWorn(GameTestHelper helper) {
        clear(helper);
        try (Subscription plugin = refuse(helper)) {
            for (int count : new int[] {1, 3}) {
                Player player =
                        archer(helper, new ItemStack(Items.BOW), new ItemStack(Items.ARROW, count));
                shootBow(helper, player);
                require(helper, arrows(player) == count, "refused: arrows " + arrows(player));
                require(
                        helper,
                        player.getInventory().getItem(5).getCount() == count,
                        "refused: the arrows left their slot");
                require(
                        helper,
                        player.getMainHandItem().getDamageValue() == 0,
                        "refused: the bow is worn");
            }
            // In the off hand, the last arrow of the stack.
            Player offHand = archer(helper, new ItemStack(Items.BOW), ItemStack.EMPTY);
            offHand.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.ARROW));
            shootBow(helper, offHand);
            require(
                    helper,
                    offHand.getOffhandItem().is(Items.ARROW)
                            && offHand.getOffhandItem().getCount() == 1
                            && arrows(offHand) == 1,
                    "refused: off hand " + offHand.getOffhandItem() + " " + arrows(offHand));
            require(helper, around(helper, AbstractArrow.class).isEmpty(), "an arrow flew");
        }
        Player player = archer(helper, new ItemStack(Items.BOW), new ItemStack(Items.ARROW, 3));
        shootBow(helper, player);
        require(helper, arrows(player) == 2, "allowed: arrows " + arrows(player));
        require(helper, player.getMainHandItem().getDamageValue() == 1, "allowed: not worn");
        require(helper, around(helper, AbstractArrow.class).size() == 1, "allowed: no arrow");
        clear(helper);
        helper.succeed();
    }

    /** As Paper: removing the arrow is no cancel, so the ammunition is spent. */
    @GameTest(template = "empty", batch = BATCH)
    public static void anArrowAHandlerRemovesIsSpentAndTheBowIsNotWorn(GameTestHelper helper) {
        clear(helper);
        Consumer<EntitySpawn> listener =
                spawn -> {
                    var where = spawn.entity().location();
                    if (near(helper, where.x(), where.z())) {
                        spawn.entity().remove();
                    }
                };
        try (Subscription plugin =
                bridge(helper).entityHooks().spawn().subscribe(listener, () -> true)) {
            Player player = archer(helper, new ItemStack(Items.BOW), new ItemStack(Items.ARROW, 3));
            shootBow(helper, player);
            require(helper, arrows(player) == 2, "arrows " + arrows(player));
            require(helper, player.getMainHandItem().getDamageValue() == 0, "the bow is worn");
            require(helper, around(helper, AbstractArrow.class).isEmpty(), "an arrow flew");
        }
        clear(helper);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedIntangibleArrowGivesNothing(GameTestHelper helper) {
        clear(helper);
        try (Subscription plugin = refuse(helper)) {
            ItemStack bow = enchanted(helper, new ItemStack(Items.BOW), Enchantments.INFINITY);
            Player infinity = archer(helper, bow, new ItemStack(Items.ARROW));
            shootBow(helper, infinity);
            require(helper, arrows(infinity) == 1, "infinity: arrows " + arrows(infinity));
            Player creative = helper.makeMockPlayer(GameType.CREATIVE);
            creative.getAbilities().instabuild = true;
            Vec3 above = Vec3.atBottomCenterOf(helper.absolutePos(FLOOR.above(2)));
            creative.moveTo(above.x, above.y, above.z, 0.0F, -90.0F);
            creative.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BOW));
            shootBow(helper, creative);
            require(helper, arrows(creative) == 0, "creative: arrows " + arrows(creative));
        }
        helper.succeed();
    }

    private static void crossbow(GameTestHelper helper, ItemStack weapon) {
        clear(helper);
        Player player = archer(helper, weapon, new ItemStack(Items.ARROW, 2));
        weapon.releaseUsing(helper.getLevel(), player, 0);
        ChargedProjectiles loaded = weapon.get(DataComponents.CHARGED_PROJECTILES);
        require(helper, loaded != null && !loaded.isEmpty(), "not loaded");
        int shots = loaded.getItems().size();
        require(helper, arrows(player) == 1, "loading took " + (2 - arrows(player)));
        try (Subscription plugin = refuse(helper)) {
            weapon.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
            ChargedProjectiles after = weapon.get(DataComponents.CHARGED_PROJECTILES);
            require(helper, after != null && after.getItems().size() == shots, "charge lost");
            require(helper, arrows(player) == 1, "refused: arrows " + arrows(player));
            require(helper, weapon.getDamageValue() == 0, "refused: worn");
            require(helper, around(helper, AbstractArrow.class).isEmpty(), "an arrow flew");
        }
        weapon.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
        require(helper, around(helper, AbstractArrow.class).size() == shots, "allowed: arrows");
        require(helper, arrows(player) == 1, "allowed: arrows " + arrows(player));
        clear(helper);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedCrossbowShotKeepsTheCharge(GameTestHelper helper) {
        crossbow(helper, new ItemStack(Items.CROSSBOW));
        crossbow(helper, enchanted(helper, new ItemStack(Items.CROSSBOW), Enchantments.MULTISHOT));
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aLaterRefusedMultishotArrowGivesNothingBack(GameTestHelper helper) {
        clear(helper);
        ItemStack weapon = enchanted(helper, new ItemStack(Items.CROSSBOW), Enchantments.MULTISHOT);
        Player player = archer(helper, weapon, new ItemStack(Items.ARROW, 2));
        weapon.releaseUsing(helper.getLevel(), player, 0);
        int[] asked = {0};
        Consumer<EntitySpawn> second =
                spawn -> {
                    var where = spawn.entity().location();
                    if (near(helper, where.x(), where.z()) && ++asked[0] == 2) {
                        spawn.cancelled(true);
                    }
                };
        try (Subscription plugin = bridge(helper).entityHooks().spawn().subscribe(second)) {
            weapon.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
        }
        ChargedProjectiles after = weapon.get(DataComponents.CHARGED_PROJECTILES);
        require(helper, after == null || after.isEmpty(), "still charged");
        require(helper, arrows(player) == 1, "arrows " + arrows(player));
        require(helper, around(helper, AbstractArrow.class).size() == 1, "one arrow flew");
        clear(helper);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aModsBowKeepsItsArrowAndDurability(GameTestHelper helper) {
        clear(helper);
        Player player =
                archer(helper, new ItemStack(TestModBows.BOW), new ItemStack(Items.ARROW, 2));
        try (Subscription plugin = refuse(helper)) {
            shootBow(helper, player);
            require(helper, arrows(player) == 2, "refused: arrows " + arrows(player));
            require(helper, player.getMainHandItem().getDamageValue() == 0, "refused: worn");
        }
        shootBow(helper, player);
        require(helper, arrows(player) == 1, "allowed: arrows " + arrows(player));
        require(helper, around(helper, AbstractArrow.class).size() == 1, "allowed: no arrow");
        clear(helper);
        helper.succeed();
    }

    /** The arrow's constructor strips the intangible marker from the drawn stack itself. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aModsUncopiedInfinityArrowIsNotGivenBack(GameTestHelper helper) {
        clear(helper);
        ItemStack bow = enchanted(helper, new ItemStack(Items.BOW), Enchantments.INFINITY);
        // Mod arrows are not intangible by Infinity; creative players draw them for free.
        Player player = helper.makeMockPlayer(GameType.CREATIVE);
        player.getAbilities().instabuild = true;
        Vec3 above = Vec3.atBottomCenterOf(helper.absolutePos(FLOOR.above(2)));
        player.moveTo(above.x, above.y, above.z, 0.0F, -90.0F);
        player.setItemInHand(InteractionHand.MAIN_HAND, bow);
        player.getInventory().setItem(5, new ItemStack(TestModBows.ARROW, 1));
        try (Subscription plugin = refuse(helper)) {
            require(
                    helper,
                    player.getProjectile(bow).is(TestModBows.ARROW),
                    "the bow does not take the mod's arrow");
            shootBow(helper, player);
        }
        int left = player.getInventory().countItem(TestModBows.ARROW);
        require(helper, left == 1, "free arrows " + left);
        helper.succeed();
    }

    /** The bow is handed a copy that is in no slot; its source is consumed elsewhere. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aDetachedCopyComesBackToTheInventory(GameTestHelper helper) {
        clear(helper);
        ItemStack elsewhere = new ItemStack(Items.ARROW, 16);
        Player player = archer(helper, new ItemStack(Items.BOW), ItemStack.EMPTY);
        Consumer<LivingGetProjectileEvent> copy =
                event -> {
                    if (event.getEntity() == player) {
                        event.setProjectileItemStack(elsewhere.copy());
                    }
                };
        NeoForge.EVENT_BUS.addListener(LivingGetProjectileEvent.class, copy);
        try (Subscription plugin = refuse(helper)) {
            elsewhere.shrink(1); // what the mod that owns the stack takes
            shootBow(helper, player);
        } finally {
            NeoForge.EVENT_BUS.unregister(copy);
        }
        require(helper, arrows(player) == 1, "arrows " + arrows(player));
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aDrawnWholeStackGivesBackOnlyWhatWasTaken(GameTestHelper helper) {
        clear(helper);
        TestModBows.quiver = new ItemStack(Items.ARROW, 16);
        Player player = archer(helper, new ItemStack(TestModBows.QUIVER_BOW), ItemStack.EMPTY);
        try (Subscription plugin = refuse(helper)) {
            shootBow(helper, player);
        }
        require(helper, arrows(player) == 1, "arrows " + arrows(player));
        require(helper, TestModBows.quiver.getCount() == 15, "quiver");
        // A draw that answers a whole stack and says how many it took (the game's draw hook).
        Player other = archer(helper, new ItemStack(Items.BOW), ItemStack.EMPTY);
        ItemStack whole = new ItemStack(Items.ARROW, 16);
        AmmoRefund.drawn(new ItemStack(Items.ARROW), other);
        AmmoRefund.took(whole, 2, other);
        AmmoRefund.refused(other, other.getMainHandItem(), List.of(whole), 0, whole, false, false);
        require(helper, arrows(other) == 2, "taken two, got " + arrows(other));
        helper.succeed();
    }

    /** Both arrows are paid for; {@code which} of them is refused. */
    private static void pair(GameTestHelper helper, int which, int left, int flew, int count) {
        clear(helper);
        Player player = archer(helper, new ItemStack(TestModBows.PAIR_BOW), ItemStack.EMPTY);
        player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.ARROW, count));
        int[] asked = {0};
        Consumer<EntitySpawn> refusing =
                spawn -> {
                    var where = spawn.entity().location();
                    if (near(helper, where.x(), where.z()) && ++asked[0] == which) {
                        spawn.cancelled(true);
                    }
                };
        try (Subscription plugin = bridge(helper).entityHooks().spawn().subscribe(refusing)) {
            shootBow(helper, player);
        }
        require(helper, arrows(player) == left, "refused " + which + ": " + arrows(player));
        require(
                helper,
                around(helper, AbstractArrow.class).size() == flew,
                "refused " + which + ": flew " + around(helper, AbstractArrow.class).size());
        require(helper, player.getMainHandItem().getDamageValue() == flew, "durability");
        clear(helper);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void everyPaidArrowOfARefusedShotComesBack(GameTestHelper helper) {
        pair(helper, 1, 5, 0, 5);
        pair(helper, 2, 4, 1, 5);
        // The draws empty the stack.
        pair(helper, 1, 2, 0, 2);
        pair(helper, 2, 1, 1, 2);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedBobberLeavesNobodyFishing(GameTestHelper helper) {
        ItemStack rod = new ItemStack(Items.FISHING_ROD);
        try (Subscription plugin = refuse(helper)) {
            Player player = archer(helper, rod, ItemStack.EMPTY);
            rod.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
            require(helper, player.fishing == null, "still fishing");
        }
        helper.succeed();
    }

    /** A real player's egg dropped on the floor; {@code plugin} answers its event. */
    private static void egg(
            GameTestHelper helper, Consumer<EggThrow> plugin, Consumer<List<EggThrow>> check) {
        helper.setBlock(FLOOR, Blocks.STONE);
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        List<EggThrow> seen = new ArrayList<>();
        Subscription subscription =
                bridge(helper)
                        .hooks()
                        .eggThrow()
                        .subscribe(thrown -> {
                            if (thrown.player().uuid().equals(player.getUUID())) {
                                seen.add(thrown);
                                plugin.accept(thrown);
                            }
                        });
        ThrownEgg egg = new ThrownEgg(helper.getLevel(), player);
        Vec3 above = Vec3.atBottomCenterOf(helper.absolutePos(FLOOR.above(2)));
        egg.setPos(above);
        egg.setDeltaMovement(0, -0.5, 0);
        helper.getLevel().addFreshEntity(egg);
        helper.runAfterDelay(
                20,
                () -> {
                    subscription.close();
                    helper.getLevel().getServer().getPlayerList().remove(player);
                    require(helper, egg.isRemoved(), "the egg did not hit");
                    require(helper, seen.size() == 1, "events: " + seen.size());
                    check.accept(seen);
                    clear(helper);
                    helper.setBlock(FLOOR, Blocks.AIR);
                    helper.succeed();
                });
    }

    @GameTest(template = "empty", batch = BATCH + "_egg_edit")
    public static void aPluginChoosesWhatAnEggHatches(GameTestHelper helper) {
        egg(
                helper,
                thrown -> thrown.outcome(true, 2, "minecraft:pig"),
                seen -> {
                    require(helper, around(helper, Pig.class).size() == 2, "pigs");
                    require(helper, around(helper, Pig.class).get(0).isBaby(), "not a baby");
                    require(helper, around(helper, Chicken.class).isEmpty(), "chickens too");
                });
    }

    @GameTest(template = "empty", batch = BATCH + "_egg_none")
    public static void aPluginStopsAnEggFromHatching(GameTestHelper helper) {
        // Whatever the game rolled, the outcome is edited to nothing.
        egg(
                helper,
                thrown -> thrown.outcome(false, 0, "minecraft:pig"),
                seen -> require(helper, around(helper, Chicken.class).isEmpty(), "hatched"));
    }

    private static Subscription onChange(GameTestHelper helper, Consumer<EntityBlockChange> then) {
        return bridge(helper)
                .entityHooks()
                .entityWorld()
                .changeBlock()
                .subscribe(change -> {
                    var at = change.position();
                    if (near(helper, at.x(), at.z())) {
                        then.accept(change);
                    }
                });
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedTakeOffLeavesTheBlock(GameTestHelper helper) {
        clear(helper);
        BlockPos sand = FLOOR.above(3);
        List<String> asked = new ArrayList<>();
        try (Subscription plugin =
                onChange(
                        helper,
                        change -> {
                            asked.add(change.newState());
                            change.cancelled(true);
                        })) {
            helper.getLevel()
                    .setBlock(helper.absolutePos(sand), Blocks.SAND.defaultBlockState(), 2);
            FallingBlockEntity.fall(
                    helper.getLevel(), helper.absolutePos(sand), Blocks.SAND.defaultBlockState());
            helper.assertBlockPresent(Blocks.SAND, sand);
            require(helper, around(helper, FallingBlockEntity.class).isEmpty(), "it fell");
            require(helper, asked.equals(List.of("minecraft:air")), "asked " + asked);
        }
        helper.getLevel().setBlock(helper.absolutePos(sand), Blocks.AIR.defaultBlockState(), 2);
        helper.succeed();
    }

    private static void landing(GameTestHelper helper, boolean refused) {
        clear(helper);
        helper.setBlock(FLOOR, Blocks.STONE);
        BlockPos from = FLOOR.above(4);
        BlockPos to = FLOOR.above();
        List<String> asked = new ArrayList<>();
        Subscription plugin =
                onChange(
                        helper,
                        change -> {
                            if (!change.newState().equals("minecraft:air")) {
                                asked.add(change.newState());
                                change.cancelled(refused);
                            }
                        });
        helper.getLevel().setBlock(helper.absolutePos(from), Blocks.SAND.defaultBlockState(), 2);
        FallingBlockEntity.fall(
                helper.getLevel(), helper.absolutePos(from), Blocks.SAND.defaultBlockState());
        helper.runAfterDelay(
                40,
                () -> {
                    plugin.close();
                    require(helper, asked.equals(List.of("minecraft:sand")), "asked " + asked);
                    helper.assertBlockPresent(refused ? Blocks.AIR : Blocks.SAND, to);
                    require(
                            helper,
                            around(helper, FallingBlockEntity.class).isEmpty(),
                            "still falling");
                    require(helper, around(helper, ItemEntity.class).isEmpty(), "a drop");
                    helper.setBlock(to, Blocks.AIR);
                    helper.setBlock(FLOOR, Blocks.AIR);
                    helper.succeed();
                });
    }

    @GameTest(template = "empty", batch = BATCH + "_land_refused")
    public static void aRefusedLandingDropsNothing(GameTestHelper helper) {
        landing(helper, true);
    }

    @GameTest(template = "empty", batch = BATCH + "_land_allowed")
    public static void anAllowedLandingPlacesTheBlock(GameTestHelper helper) {
        landing(helper, false);
    }
}
