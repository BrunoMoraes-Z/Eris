// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.EntitySpawn;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DispenseItemBehavior;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * A spawn a plugin refuses keeps the item on the paths where Paper keeps it (1.21.1), and uses it
 * up where Paper does; a mod's cancel behaves as on NeoForge. Hooks are global, so every listener
 * looks only at entities near its own test.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class SpawnRefusalGameTests {

    private static final String BATCH = "eris_items";

    private static final BlockPos FLOOR = new BlockPos(2, 1, 2);

    private SpawnRefusalGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static boolean near(GameTestHelper helper, double x, double y, double z) {
        Vec3 at = Vec3.atCenterOf(helper.absolutePos(FLOOR));
        return Math.abs(x - at.x) < 4 && Math.abs(y - at.y) < 5 && Math.abs(z - at.z) < 4;
    }

    /** A plugin that refuses every spawn around this test. */
    private static Subscription refuse(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        Consumer<EntitySpawn> listener =
                spawn -> {
                    var where = spawn.entity().location();
                    if (near(helper, where.x(), where.y(), where.z())) {
                        spawn.cancelled(true);
                    }
                };
        return bridge.entityHooks().spawn().subscribe(listener, () -> true);
    }

    private static Player player(GameTestHelper helper, ItemStack held) {
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        Vec3 above = Vec3.atBottomCenterOf(helper.absolutePos(FLOOR.above(2)));
        player.moveTo(above.x, above.y, above.z, 0.0F, 90.0F); // looking straight down
        player.setItemInHand(InteractionHand.MAIN_HAND, held);
        return player;
    }

    private static UseOnContext click(GameTestHelper helper, Player player, BlockPos relative) {
        BlockPos pos = helper.absolutePos(relative);
        return new UseOnContext(
                player,
                InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
    }

    private static int entities(GameTestHelper helper) {
        Vec3 at = Vec3.atCenterOf(helper.absolutePos(FLOOR));
        return helper.getLevel()
                .getEntities(
                        (Entity) null,
                        new AABB(at, at).inflate(3, 4, 3),
                        e -> !(e instanceof Player))
                .size();
    }

    private static void clear(GameTestHelper helper) {
        Vec3 at = Vec3.atCenterOf(helper.absolutePos(FLOOR));
        helper.getLevel()
                .getEntities(
                        (Entity) null,
                        new AABB(at, at).inflate(3, 4, 3),
                        e -> !(e instanceof Player))
                .forEach(Entity::discard);
    }

    /** Uses the item on the floor block; answers the count left. */
    private static int useOn(GameTestHelper helper, ItemStack held) {
        Player player = player(helper, held);
        held.useOn(click(helper, player, FLOOR));
        return held.getCount();
    }

    /** Uses the item in the air, looking down at the floor; answers the count left. */
    private static int use(GameTestHelper helper, ItemStack held) {
        Player player = player(helper, held);
        held.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
        return held.getCount();
    }

    private interface Use {
        int left(GameTestHelper helper, ItemStack held);
    }

    /** Refused: the stack keeps both items and nothing appears. Allowed: one is used. */
    private static void keptWhenRefused(
            GameTestHelper helper, String name, ItemStack held, Use use) {
        clear(helper);
        try (Subscription plugin = refuse(helper)) {
            int left = use.left(helper, held.copy());
            require(helper, left == held.getCount(), name + " refused: left " + left);
            require(helper, entities(helper) == 0, name + " refused: an entity appeared");
        }
        int left = use.left(helper, held.copy());
        require(helper, left == held.getCount() - 1, name + " allowed: left " + left);
        require(helper, entities(helper) > 0, name + " allowed: no entity");
        clear(helper);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void spawnRefusalMixinsAreApplied(GameTestHelper helper) {
        for (String mixin :
                new String[] {
                    "PluginRefusedEntityMixin",
                    "SpawnEggRefusalMixin",
                    "ArmorStandDispenseRefusalMixin",
                    "ThrownItemRefusalMixin",
                    "BoatItemRefusalMixin",
                    "MinecartItemRefusalMixin",
                    "FireworkItemRefusalMixin",
                    "FireworkPlaceRefusalMixin",
                    "TridentItemRefusalMixin",
                    "BoatDispenseRefusalMixin",
                    "MinecartDispenseRefusalMixin",
                    "ProjectileDispenseRefusalMixin"
                }) {
            require(helper, MixinAudit.isApplied(mixin), mixin);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void refusedSpawnEggStaysInTheHand(GameTestHelper helper) {
        helper.setBlock(FLOOR, Blocks.STONE);
        keptWhenRefused(
                helper,
                "egg on a block",
                new ItemStack(Items.COW_SPAWN_EGG, 2),
                SpawnRefusalGameTests::useOn);
        helper.setBlock(FLOOR, Blocks.WATER);
        keptWhenRefused(
                helper,
                "egg on water",
                new ItemStack(Items.COD_SPAWN_EGG, 2),
                SpawnRefusalGameTests::use);
        helper.setBlock(FLOOR, Blocks.AIR);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void refusedVehiclesStayInTheHand(GameTestHelper helper) {
        helper.setBlock(FLOOR, Blocks.STONE);
        keptWhenRefused(
                helper, "boat", new ItemStack(Items.OAK_BOAT, 2), SpawnRefusalGameTests::use);
        helper.setBlock(FLOOR, Blocks.RAIL);
        keptWhenRefused(
                helper, "minecart", new ItemStack(Items.MINECART, 2), SpawnRefusalGameTests::useOn);
        helper.setBlock(FLOOR, Blocks.AIR);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void refusedThrowsStayInTheHand(GameTestHelper helper) {
        helper.setBlock(FLOOR, Blocks.STONE);
        for (var item :
                new net.minecraft.world.item.Item[] {
                    Items.SNOWBALL,
                    Items.EGG,
                    Items.ENDER_PEARL,
                    Items.EXPERIENCE_BOTTLE,
                    Items.SPLASH_POTION,
                    Items.LINGERING_POTION,
                    Items.WIND_CHARGE
                }) {
            keptWhenRefused(
                    helper, item.toString(), new ItemStack(item, 2), SpawnRefusalGameTests::use);
        }
        keptWhenRefused(
                helper,
                "placed rocket",
                new ItemStack(Items.FIREWORK_ROCKET, 2),
                SpawnRefusalGameTests::useOn);
        helper.setBlock(FLOOR, Blocks.AIR);
        helper.succeed();
    }

    /** The client predicted the used item, so a real player is sent the inventory again. */
    @GameTest(template = "empty", batch = BATCH)
    @SuppressWarnings({"removal", "try"}) // the only way to a player with a connection
    public static void aRefusedThrowOfARealPlayerKeepsItemAndCooldown(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        try (Subscription plugin = refuse(helper)) {
            Vec3 at = Vec3.atBottomCenterOf(helper.absolutePos(FLOOR.above(2)));
            player.moveTo(at.x, at.y, at.z, 0.0F, 90.0F);
            player.setGameMode(GameType.SURVIVAL);
            ItemStack pearls = new ItemStack(Items.ENDER_PEARL, 2);
            player.setItemInHand(InteractionHand.MAIN_HAND, pearls);
            pearls.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
            require(helper, pearls.getCount() == 2, "left " + pearls.getCount());
            require(
                    helper,
                    !player.getCooldowns().isOnCooldown(Items.ENDER_PEARL),
                    "a refused pearl left a cooldown");
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedTridentStaysInTheInventory(GameTestHelper helper) {
        clear(helper);
        try (Subscription plugin = refuse(helper)) {
            Player player = player(helper, new ItemStack(Items.TRIDENT));
            release(helper, player);
            require(helper, player.getMainHandItem().is(Items.TRIDENT), "refused: trident gone");
            require(
                    helper,
                    player.getMainHandItem().getDamageValue() == 0,
                    "refused: durability taken");
            require(helper, entities(helper) == 0, "refused: an entity appeared");
        }
        Player player = player(helper, new ItemStack(Items.TRIDENT));
        release(helper, player);
        require(helper, player.getMainHandItem().isEmpty(), "allowed: trident kept");
        require(helper, entities(helper) > 0, "allowed: no entity");
        clear(helper);
        helper.succeed();
    }

    private static void release(GameTestHelper helper, Player player) {
        ItemStack trident = player.getMainHandItem();
        int held = trident.getUseDuration(player) - 20;
        trident.releaseUsing(helper.getLevel(), player, held);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedElytraRocketStaysInTheHand(GameTestHelper helper) {
        keptWhenRefused(
                helper,
                "elytra rocket",
                new ItemStack(Items.FIREWORK_ROCKET, 2),
                (test, held) -> {
                    Player flying = player(test, held);
                    flying.startFallFlying();
                    held.use(test.getLevel(), flying, InteractionHand.MAIN_HAND);
                    return held.getCount();
                });
        helper.succeed();
    }

    private static final BlockPos DISPENSER = new BlockPos(2, 2, 1);

    /** Dispenses south onto the block in front; answers the count left. */
    private static int dispense(GameTestHelper helper, ItemStack stack) {
        helper.setBlock(
                DISPENSER,
                Blocks.DISPENSER
                        .defaultBlockState()
                        .setValue(DispenserBlock.FACING, Direction.SOUTH));
        BlockPos pos = helper.absolutePos(DISPENSER);
        DispenserBlockEntity entity = (DispenserBlockEntity) helper.getBlockEntity(DISPENSER);
        DispenseItemBehavior behavior = DispenserBlock.DISPENSER_REGISTRY.get(stack.getItem());
        behavior.dispense(
                new BlockSource(
                        helper.getLevel(), pos, helper.getLevel().getBlockState(pos), entity),
                stack);
        int left = stack.getCount();
        helper.setBlock(DISPENSER, Blocks.AIR);
        return left;
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void refusedDispensesStayInTheDispenser(GameTestHelper helper) {
        BlockPos front = DISPENSER.south();
        helper.setBlock(front, Blocks.WATER);
        keptWhenRefused(
                helper,
                "dispensed boat",
                new ItemStack(Items.OAK_BOAT, 2),
                SpawnRefusalGameTests::dispense);
        helper.setBlock(front.below(), Blocks.STONE); // the rail needs a support
        helper.setBlock(front, Blocks.RAIL);
        keptWhenRefused(
                helper,
                "dispensed minecart",
                new ItemStack(Items.MINECART, 2),
                SpawnRefusalGameTests::dispense);
        helper.setBlock(front, Blocks.AIR);
        keptWhenRefused(
                helper,
                "dispensed armor stand",
                new ItemStack(Items.ARMOR_STAND, 2),
                SpawnRefusalGameTests::dispense);
        keptWhenRefused(
                helper,
                "dispensed arrow",
                new ItemStack(Items.ARROW, 2),
                SpawnRefusalGameTests::dispense);
        helper.succeed();
    }

    /** A plugin that removes every spawn around this test without cancelling it. */
    private static Subscription remove(GameTestHelper helper, List<UUID> removed) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        Consumer<EntitySpawn> listener =
                spawn -> {
                    var where = spawn.entity().location();
                    if (near(helper, where.x(), where.y(), where.z())) {
                        removed.add(spawn.entity().uuid());
                        spawn.entity().remove();
                    }
                };
        return bridge.entityHooks().spawn().subscribe(listener, () -> true);
    }

    private static void keptWhenRemoved(
            GameTestHelper helper, String name, ItemStack held, Use use) {
        clear(helper);
        List<UUID> removed = new ArrayList<>();
        try (Subscription plugin = remove(helper, removed)) {
            int left = use.left(helper, held.copy());
            require(helper, !removed.isEmpty(), name + " removed: nothing spawned");
            require(helper, left == held.getCount(), name + " removed: left " + left);
            require(helper, entities(helper) == 0, name + " removed: an entity appeared");
        }
        for (UUID id : removed) {
            require(helper, helper.getLevel().getEntity(id) == null, name + " removed: found");
        }
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void vehiclesAHandlerRemovesStayInTheHand(GameTestHelper helper) {
        helper.setBlock(FLOOR, Blocks.STONE);
        for (var item :
                new net.minecraft.world.item.Item[] {Items.OAK_BOAT, Items.OAK_CHEST_BOAT}) {
            keptWhenRemoved(
                    helper, item.toString(), new ItemStack(item, 2), SpawnRefusalGameTests::use);
        }
        keptWhenRemoved(
                helper, "snowball", new ItemStack(Items.SNOWBALL, 2), SpawnRefusalGameTests::use);
        helper.setBlock(FLOOR, Blocks.RAIL);
        for (var item :
                new net.minecraft.world.item.Item[] {
                    Items.MINECART, Items.CHEST_MINECART, Items.TNT_MINECART
                }) {
            keptWhenRemoved(
                    helper, item.toString(), new ItemStack(item, 2), SpawnRefusalGameTests::useOn);
        }
        helper.setBlock(FLOOR, Blocks.AIR);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void dispensesAHandlerRemovesStayInTheDispenser(GameTestHelper helper) {
        BlockPos front = DISPENSER.south();
        helper.setBlock(front, Blocks.WATER);
        keptWhenRemoved(
                helper,
                "dispensed boat",
                new ItemStack(Items.OAK_BOAT, 2),
                SpawnRefusalGameTests::dispense);
        helper.setBlock(front.below(), Blocks.STONE);
        helper.setBlock(front, Blocks.RAIL);
        keptWhenRemoved(
                helper,
                "dispensed minecart",
                new ItemStack(Items.MINECART, 2),
                SpawnRefusalGameTests::dispense);
        helper.setBlock(front, Blocks.AIR);
        helper.succeed();
    }

    /** As Paper: the shot is spent, unlike a cancelled one. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aDispensedArrowAHandlerRemovesIsSpent(GameTestHelper helper) {
        clear(helper);
        List<UUID> removed = new ArrayList<>();
        try (Subscription plugin = remove(helper, removed)) {
            int left = dispense(helper, new ItemStack(Items.ARROW, 2));
            require(helper, removed.size() == 1, "nothing dispensed");
            require(helper, left == 1, "left " + left);
            require(helper, entities(helper) == 0, "an arrow flew");
        }
        require(helper, helper.getLevel().getEntity(removed.get(0)) == null, "found");
        helper.succeed();
    }

    /** Paper uses these up although the spawn is refused, so Eris does too. */
    @GameTest(template = "empty", batch = BATCH)
    public static void whatPaperUsesUpIsUsedUp(GameTestHelper helper) {
        helper.setBlock(FLOOR, Blocks.STONE);
        clear(helper);
        try (Subscription plugin = refuse(helper)) {
            require(
                    helper,
                    useOn(helper, new ItemStack(Items.ARMOR_STAND, 2)) == 1,
                    "armor stand placed by hand");
            require(
                    helper,
                    dispense(helper, new ItemStack(Items.COW_SPAWN_EGG, 2)) == 1,
                    "dispensed spawn egg");
            require(helper, entities(helper) == 0, "an entity appeared");
        }
        helper.setBlock(FLOOR, Blocks.AIR);
        helper.succeed();
    }

    /** A mod's cancel is not a plugin's: NeoForge uses the item up, with or without plugins. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aModCancelStillUsesTheItem(GameTestHelper helper) {
        helper.setBlock(FLOOR, Blocks.STONE);
        clear(helper);
        Consumer<EntityJoinLevelEvent> mod =
                event -> {
                    Entity e = event.getEntity();
                    if (!(e instanceof Player) && near(helper, e.getX(), e.getY(), e.getZ())) {
                        event.setCanceled(true);
                    }
                };
        NeoForge.EVENT_BUS.addListener(
                EventPriority.NORMAL, false, EntityJoinLevelEvent.class, mod);
        try {
            require(
                    helper,
                    useOn(helper, new ItemStack(Items.COW_SPAWN_EGG, 2)) == 1,
                    "egg, nobody listening");
            try (Subscription plugin = refuse(helper)) {
                require(
                        helper,
                        useOn(helper, new ItemStack(Items.COW_SPAWN_EGG, 2)) == 1,
                        "egg, a plugin listening");
                require(
                        helper,
                        use(helper, new ItemStack(Items.SNOWBALL, 2)) == 1,
                        "snowball, a plugin listening");
            }
        } finally {
            NeoForge.EVENT_BUS.unregister(mod);
        }
        helper.setBlock(FLOOR, Blocks.AIR);
        helper.succeed();
    }
}
