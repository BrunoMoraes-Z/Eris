// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.BucketEntity;
import dev.brms.eris.bridge.EntityDropItem;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.ItemUseHooks;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.ItemUseMixinSupport;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CaveVines;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * ADR-071 track I4: the bucket, harvest, shear, name tag, placement and drop hooks, with item
 * counts for accept, cancel, edit and a handler that closes the window, empties or swaps the hand,
 * or removes the entity or block. Each test subscribes, acts and closes in one tick.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // held subscriptions
public final class ItemUseGameTests {

    private static final BlockPos FLOOR = new BlockPos(2, 1, 2);
    private static final BlockPos AT = new BlockPos(2, 2, 2);

    private ItemUseGameTests() {}

    private static ErisGameBridge bridge() {
        return PluginService.bridge();
    }

    private static ItemUseHooks hooks() {
        return bridge().hooks().items();
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static ItemSnapshot snapshot(Item item, int count) {
        return bridge().itemCodec().snapshot(new ItemStack(item, count));
    }

    private static ServerPlayer join(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-i-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        Vec3 at = helper.absoluteVec(new Vec3(0.5, 2, 0.5));
        player.teleportTo(at.x, at.y, at.z);
        return player;
    }

    private static void leave(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    private static void hold(ServerPlayer player, ItemStack stack) {
        player.getInventory().clearContent();
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
    }

    private static int held(ServerPlayer player, Item item) {
        return player.getInventory().countItem(item);
    }

    private static AABB area(GameTestHelper helper) {
        return new AABB(helper.absolutePos(AT)).inflate(4);
    }

    private static <T extends Entity> List<T> around(GameTestHelper helper, Class<T> type) {
        return helper.getLevel().getEntitiesOfClass(type, area(helper));
    }

    private static int lying(GameTestHelper helper, Item item) {
        return around(helper, ItemEntity.class).stream()
                .filter(entity -> entity.getItem().is(item))
                .mapToInt(entity -> entity.getItem().getCount())
                .sum();
    }

    private static void sweep(GameTestHelper helper) {
        helper.getLevel()
                .getEntities((Entity) null, area(helper), e -> !(e instanceof ServerPlayer))
                .forEach(Entity::discard);
    }

    /** A stone floor with air above it, and {@code state} on it. */
    private static void reset(GameTestHelper helper, BlockState floor, BlockState state) {
        helper.setBlock(AT, Blocks.AIR);
        helper.setBlock(AT.above(), Blocks.AIR);
        helper.setBlock(FLOOR, floor);
        sweep(helper);
        helper.setBlock(AT, state);
    }

    private static BlockHitResult hit(GameTestHelper helper, BlockPos at, Direction face) {
        BlockPos pos = helper.absolutePos(at);
        return new BlockHitResult(Vec3.atCenterOf(pos), face, pos, false);
    }

    // --- bucket ---------------------------------------------------------------------------

    @SuppressWarnings("unchecked") // the fish types are all mobs
    private static Entity fish(GameTestHelper helper, EntityType<?> type) {
        sweep(helper);
        return helper.spawn((EntityType<net.minecraft.world.entity.Mob>) type, AT);
    }

    /** One water bucket and no filled one, the fish alive: nothing moved. */
    private static void kept(GameTestHelper helper, ServerPlayer player, Entity fish, String when) {
        require(helper, held(player, Items.WATER_BUCKET) == 1, when + ": water bucket");
        require(helper, held(player, Items.COD_BUCKET) == 0, when + ": fish bucket");
        require(helper, !fish.isRemoved(), when + ": fish");
    }

    @GameTest(template = "empty", batch = "eris_item_use")
    public static void aFishGoesIntoTheBucketOrNeitherMoves(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        try {
            Entity fish = fish(helper, EntityType.COD);
            List<BucketEntity> asked = new ArrayList<>();
            hold(player, new ItemStack(Items.WATER_BUCKET));
            try (Subscription s = hooks().bucketEntity().subscribe(asked::add)) {
                player.interactOn(fish, InteractionHand.MAIN_HAND);
            }
            require(helper, asked.size() == 1, "asked " + asked.size());
            require(
                    helper,
                    asked.get(0).result().typeKey().equals("minecraft:cod_bucket"),
                    "result");
            require(helper, fish.isRemoved(), "accept: fish");
            require(helper, held(player, Items.COD_BUCKET) == 1, "accept: fish bucket");
            require(helper, held(player, Items.WATER_BUCKET) == 0, "accept: water bucket");

            Entity second = fish(helper, EntityType.COD);
            hold(player, new ItemStack(Items.WATER_BUCKET));
            try (Subscription s = hooks().bucketEntity().subscribe(e -> e.cancelled(true))) {
                player.interactOn(second, InteractionHand.MAIN_HAND);
            }
            kept(helper, player, second, "cancel");

            try (Subscription s =
                    hooks().bucketEntity()
                            .subscribe(e -> e.result(snapshot(Items.SALMON_BUCKET, 1)))) {
                player.interactOn(second, InteractionHand.MAIN_HAND);
            }
            require(helper, second.isRemoved(), "edit: fish");
            require(helper, held(player, Items.SALMON_BUCKET) == 1, "edit: bucket");
            require(helper, held(player, Items.WATER_BUCKET) == 0, "edit: water bucket");

            Entity third = fish(helper, EntityType.COD);
            hold(player, new ItemStack(Items.WATER_BUCKET));
            try (Subscription s =
                    hooks().bucketEntity()
                            .subscribe(e -> e.result(ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0)))) {
                player.interactOn(third, InteractionHand.MAIN_HAND);
            }
            kept(helper, player, third, "empty result");

            try (Subscription s = hooks().bucketEntity().subscribe(e -> player.closeContainer())) {
                player.interactOn(third, InteractionHand.MAIN_HAND);
            }
            require(helper, third.isRemoved(), "close: fish");
            require(helper, held(player, Items.COD_BUCKET) == 1, "close: bucket");

            Entity fourth = fish(helper, EntityType.COD);
            hold(player, new ItemStack(Items.WATER_BUCKET));
            try (Subscription s =
                    hooks().bucketEntity()
                            .subscribe(e -> {
                                ItemStack water = player.getMainHandItem();
                                player.setItemInHand(
                                        InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND, 3));
                                player.getInventory().add(water);
                            })) {
                player.interactOn(fourth, InteractionHand.MAIN_HAND);
            }
            kept(helper, player, fourth, "swapped hand");
            require(helper, held(player, Items.DIAMOND) == 3, "swapped hand: diamonds");

            hold(player, new ItemStack(Items.WATER_BUCKET));
            try (Subscription s = hooks().bucketEntity().subscribe(e -> fourth.discard())) {
                player.interactOn(fourth, InteractionHand.MAIN_HAND);
            }
            require(helper, held(player, Items.WATER_BUCKET) == 1, "removed: water bucket");
            require(helper, held(player, Items.COD_BUCKET) == 0, "removed: fish bucket");

            Entity fifth = fish(helper, EntityType.COD);
            hold(player, new ItemStack(Items.WATER_BUCKET));
            try (Subscription s =
                    hooks().bucketEntity()
                            .subscribe(e -> e.result(snapshot(Items.COD_BUCKET, 200)))) {
                player.interactOn(fifth, InteractionHand.MAIN_HAND);
            }
            require(helper, held(player, Items.COD_BUCKET) == 99, "a stack that can be saved");
            player.saveWithoutId(new net.minecraft.nbt.CompoundTag());
            hold(player, new ItemStack(Items.WATER_BUCKET));

            // An axolotl goes the same way, without the fish.
            Entity axolotl = fish(helper, EntityType.AXOLOTL);
            try (Subscription s = hooks().bucketEntity().subscribe(e -> e.cancelled(true))) {
                player.interactOn(axolotl, InteractionHand.MAIN_HAND);
            }
            require(helper, !axolotl.isRemoved(), "axolotl cancel");
            require(helper, held(player, Items.WATER_BUCKET) == 1, "axolotl: water bucket");
        } finally {
            sweep(helper);
            leave(helper, player);
        }
        require(helper, MixinAudit.isApplied("BucketableMixin"), "mixin not applied");
        require(helper, MixinAudit.isApplied("TrackedEntityAccess"), "accessor not applied");
        helper.succeed();
    }

    // --- harvest --------------------------------------------------------------------------

    private static void pick(GameTestHelper helper, ServerPlayer player) {
        helper.getBlockState(AT)
                .useWithoutItem(helper.getLevel(), player, hit(helper, AT, Direction.UP));
    }

    @GameTest(template = "empty", batch = "eris_item_use")
    public static void berriesAreAskedForBeforeTheyLeaveTheBush(GameTestHelper helper) {
        BlockState dirt = Blocks.GRASS_BLOCK.defaultBlockState();
        BlockState ripe =
                Blocks.SWEET_BERRY_BUSH.defaultBlockState().setValue(SweetBerryBushBlock.AGE, 3);
        ServerPlayer player = join(helper);
        try {
            hold(player, ItemStack.EMPTY);
            reset(helper, dirt, ripe);
            List<Object> asked = new ArrayList<>();
            try (Subscription s = hooks().harvest().subscribe(asked::add)) {
                pick(helper, player);
            }
            require(helper, asked.size() == 1, "asked " + asked.size());
            require(helper, lying(helper, Items.SWEET_BERRIES) >= 2, "accept: berries");
            require(helper, age(helper) == 1, "accept: age");

            reset(helper, dirt, ripe);
            try (Subscription s = hooks().harvest().subscribe(e -> e.cancelled(true))) {
                pick(helper, player);
            }
            require(helper, lying(helper, Items.SWEET_BERRIES) == 0, "cancel: berries");
            require(helper, age(helper) == 3, "cancel: age");

            try (Subscription s =
                    hooks().harvest()
                            .subscribe(e -> e.items(List.of(snapshot(Items.DIAMOND, 5))))) {
                pick(helper, player);
            }
            require(helper, lying(helper, Items.SWEET_BERRIES) == 0, "edit: berries");
            require(helper, lying(helper, Items.DIAMOND) == 5, "edit: diamonds");
            require(helper, age(helper) == 1, "edit: age");

            reset(helper, dirt, ripe);
            try (Subscription s = hooks().harvest().subscribe(e -> e.items(List.of()))) {
                pick(helper, player);
            }
            require(helper, around(helper, ItemEntity.class).isEmpty(), "empty list: drops");
            require(helper, age(helper) == 1, "empty list: age");

            reset(helper, dirt, ripe);
            try (Subscription s =
                    hooks().harvest().subscribe(e -> helper.setBlock(AT, Blocks.AIR))) {
                pick(helper, player);
            }
            require(helper, lying(helper, Items.SWEET_BERRIES) == 0, "removed: berries");
            helper.assertBlockPresent(Blocks.AIR, AT);

            BlockState vines =
                    Blocks.CAVE_VINES.defaultBlockState().setValue(CaveVines.BERRIES, true);
            helper.setBlock(AT.above(), Blocks.STONE);
            sweep(helper);
            helper.setBlock(AT, vines);
            try (Subscription s = hooks().harvest().subscribe(e -> e.cancelled(true))) {
                pick(helper, player);
            }
            require(helper, lying(helper, Items.GLOW_BERRIES) == 0, "vines cancel: berries");
            require(
                    helper,
                    helper.getBlockState(AT).getValue(CaveVines.BERRIES),
                    "vines cancel: state");
            try (Subscription s = hooks().harvest().subscribe(e -> {})) {
                pick(helper, player);
            }
            require(helper, lying(helper, Items.GLOW_BERRIES) == 1, "vines accept: berries");
            require(
                    helper,
                    !helper.getBlockState(AT).getValue(CaveVines.BERRIES),
                    "vines accept: state");
        } finally {
            reset(helper, Blocks.STONE.defaultBlockState(), Blocks.AIR.defaultBlockState());
            leave(helper, player);
        }
        require(helper, MixinAudit.isApplied("SweetBerryHarvestMixin"), "bush mixin");
        require(helper, MixinAudit.isApplied("CaveVinesHarvestMixin"), "vine mixin");
        helper.succeed();
    }

    private static int age(GameTestHelper helper) {
        return helper.getBlockState(AT).getValue(SweetBerryBushBlock.AGE);
    }

    // --- shear ----------------------------------------------------------------------------

    private static void shear(GameTestHelper helper, ServerPlayer player) {
        helper.getBlockState(AT)
                .useItemOn(
                        player.getMainHandItem(),
                        helper.getLevel(),
                        player,
                        InteractionHand.MAIN_HAND,
                        hit(helper, AT, Direction.NORTH));
    }

    private static int honey(GameTestHelper helper) {
        return helper.getBlockState(AT).getValue(BeehiveBlock.HONEY_LEVEL);
    }

    @GameTest(template = "empty", batch = "eris_item_use")
    public static void aHiveAndAPumpkinAreAskedBeforeTheyAreSheared(GameTestHelper helper) {
        BlockState stone = Blocks.STONE.defaultBlockState();
        BlockState hive = Blocks.BEEHIVE.defaultBlockState().setValue(BeehiveBlock.HONEY_LEVEL, 5);
        BlockState pumpkin = Blocks.PUMPKIN.defaultBlockState();
        ServerPlayer player = join(helper);
        try {
            hold(player, new ItemStack(Items.SHEARS));
            reset(helper, stone, hive);
            List<Object> asked = new ArrayList<>();
            try (Subscription s = hooks().shearBlock().subscribe(asked::add)) {
                shear(helper, player);
            }
            require(helper, asked.size() == 1, "asked " + asked.size());
            require(helper, lying(helper, Items.HONEYCOMB) == 3, "accept: honeycomb");
            require(helper, honey(helper) == 0, "accept: level");
            require(helper, player.getMainHandItem().getDamageValue() == 1, "accept: wear");

            hold(player, new ItemStack(Items.SHEARS));
            reset(helper, stone, hive);
            try (Subscription s = hooks().shearBlock().subscribe(e -> e.cancelled(true))) {
                shear(helper, player);
            }
            require(helper, lying(helper, Items.HONEYCOMB) == 0, "cancel: honeycomb");
            require(helper, honey(helper) == 5, "cancel: level");
            require(helper, player.getMainHandItem().getDamageValue() == 0, "cancel: wear");

            try (Subscription s =
                    hooks().shearBlock()
                            .subscribe(e -> e.drops(List.of(snapshot(Items.DIAMOND, 2))))) {
                shear(helper, player);
            }
            require(helper, lying(helper, Items.HONEYCOMB) == 0, "edit: honeycomb");
            require(helper, lying(helper, Items.DIAMOND) == 2, "edit: diamonds");
            require(helper, honey(helper) == 0, "edit: level");

            reset(helper, stone, hive);
            hold(player, new ItemStack(Items.SHEARS));
            try (Subscription s =
                    hooks().shearBlock().subscribe(e -> hold(player, new ItemStack(Items.STICK)))) {
                shear(helper, player);
            }
            require(helper, lying(helper, Items.HONEYCOMB) == 0, "swapped hand: honeycomb");
            require(helper, honey(helper) == 5, "swapped hand: level");

            hold(player, new ItemStack(Items.SHEARS));
            reset(helper, stone, pumpkin);
            try (Subscription s = hooks().shearBlock().subscribe(e -> e.cancelled(true))) {
                shear(helper, player);
            }
            helper.assertBlockPresent(Blocks.PUMPKIN, AT);
            require(helper, lying(helper, Items.PUMPKIN_SEEDS) == 0, "pumpkin cancel: seeds");
            require(helper, player.getMainHandItem().getDamageValue() == 0, "cancel: wear");
            try (Subscription s = hooks().shearBlock().subscribe(e -> {})) {
                shear(helper, player);
            }
            helper.assertBlockPresent(Blocks.CARVED_PUMPKIN, AT);
            require(helper, lying(helper, Items.PUMPKIN_SEEDS) == 4, "pumpkin: seeds");

            reset(helper, stone, pumpkin);
            try (Subscription s =
                    hooks().shearBlock()
                            .subscribe(e -> e.drops(List.of(snapshot(Items.DIAMOND, 150))))) {
                shear(helper, player);
            }
            require(helper, lying(helper, Items.PUMPKIN_SEEDS) == 0, "pumpkin edit: seeds");
            require(helper, lying(helper, Items.DIAMOND) == 150, "pumpkin edit: split");

            reset(helper, stone, pumpkin);
            try (Subscription s =
                    hooks().shearBlock().subscribe(e -> helper.setBlock(AT, Blocks.AIR))) {
                shear(helper, player);
            }
            helper.assertBlockPresent(Blocks.AIR, AT);
            require(helper, lying(helper, Items.PUMPKIN_SEEDS) == 0, "removed: seeds");
        } finally {
            reset(helper, stone, Blocks.AIR.defaultBlockState());
            leave(helper, player);
        }
        require(helper, MixinAudit.isApplied("BeehiveShearMixin"), "hive mixin");
        require(helper, MixinAudit.isApplied("PumpkinShearMixin"), "pumpkin mixin");
        helper.succeed();
    }

    // --- name tag -------------------------------------------------------------------------

    private static ItemStack tags() {
        ItemStack tags = new ItemStack(Items.NAME_TAG, 3);
        tags.set(DataComponents.CUSTOM_NAME, Component.literal("Rex"));
        return tags;
    }

    private static net.minecraft.world.entity.Mob mob(
            GameTestHelper helper, EntityType<? extends net.minecraft.world.entity.Mob> type) {
        sweep(helper);
        // Not GameTestHelper#spawn: it makes every mob persistent, which a naming is tested on.
        var mob = type.create(helper.getLevel());
        mob.moveTo(Vec3.atBottomCenterOf(helper.absolutePos(AT)));
        mob.setNoAi(true);
        helper.getLevel().addFreshEntity(mob);
        return mob;
    }

    private static String name(Entity entity) {
        return entity.getCustomName() == null ? null : entity.getCustomName().getString();
    }

    @GameTest(template = "empty", batch = "eris_item_use")
    public static void aNameTagNamesOrStaysWhole(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        try {
            var cow = mob(helper, EntityType.COW);
            List<Object> asked = new ArrayList<>();
            hold(player, tags());
            try (Subscription s = hooks().nameEntity().subscribe(asked::add)) {
                player.interactOn(cow, InteractionHand.MAIN_HAND);
            }
            require(helper, asked.size() == 1, "asked " + asked.size());
            require(helper, "Rex".equals(name(cow)), "accept: name " + name(cow));
            require(helper, cow.isPersistenceRequired(), "accept: persistence");
            require(helper, held(player, Items.NAME_TAG) == 2, "accept: tags");

            var second = mob(helper, EntityType.COW);
            hold(player, tags());
            try (Subscription s = hooks().nameEntity().subscribe(e -> e.cancelled(true))) {
                player.interactOn(second, InteractionHand.MAIN_HAND);
            }
            require(helper, name(second) == null, "cancel: name");
            require(helper, held(player, Items.NAME_TAG) == 3, "cancel: tags");

            try (Subscription s =
                    hooks().nameEntity()
                            .subscribe(e -> {
                                e.nameJson(java.util.Optional.of("\"Max\""));
                                e.persistent(false);
                            })) {
                player.interactOn(second, InteractionHand.MAIN_HAND);
            }
            require(helper, "Max".equals(name(second)), "edit: name " + name(second));
            require(helper, !second.isPersistenceRequired(), "edit: persistence");
            require(helper, held(player, Items.NAME_TAG) == 2, "edit: tags");

            var third = mob(helper, EntityType.COW);
            var pig = helper.spawnWithNoFreeWill(EntityType.PIG, AT.east());
            hold(player, tags());
            try (Subscription s =
                    hooks().nameEntity().subscribe(e -> e.entity(bridge().living(pig)))) {
                player.interactOn(third, InteractionHand.MAIN_HAND);
            }
            require(helper, name(third) == null && "Rex".equals(name(pig)), "other entity");
            require(helper, held(player, Items.NAME_TAG) == 2, "other entity: tags");

            var fourth = mob(helper, EntityType.COW);
            hold(player, tags());
            try (Subscription s =
                    hooks().nameEntity().subscribe(e -> hold(player, ItemStack.EMPTY))) {
                player.interactOn(fourth, InteractionHand.MAIN_HAND);
            }
            require(helper, name(fourth) == null, "cleared hand: name");

            hold(player, tags());
            try (Subscription s = hooks().nameEntity().subscribe(e -> fourth.discard())) {
                player.interactOn(fourth, InteractionHand.MAIN_HAND);
            }
            require(helper, held(player, Items.NAME_TAG) == 3, "removed: tags");

            // In creative the game hands a copy of the stack to the item.
            sweep(helper);
            var stand = helper.spawn(EntityType.ARMOR_STAND, AT);
            player.setGameMode(GameType.CREATIVE);
            hold(player, tags());
            try (Subscription s = hooks().nameEntity().subscribe(e -> {})) {
                player.interactOn(stand, InteractionHand.MAIN_HAND);
            }
            require(helper, "Rex".equals(name(stand)), "creative: name " + name(stand));
            require(helper, held(player, Items.NAME_TAG) == 3, "creative: tags");
        } finally {
            sweep(helper);
            leave(helper, player);
        }
        require(helper, MixinAudit.isApplied("NameTagItemMixin"), "mixin not applied");
        helper.succeed();
    }

    // --- placement ------------------------------------------------------------------------

    private record Placing(
            Item item, BlockState floor, BlockState state, Class<? extends Entity> type) {}

    @GameTest(template = "empty", batch = "eris_item_use")
    public static void anEntityIsAskedForBeforeItIsPlaced(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        BlockState air = Blocks.AIR.defaultBlockState();
        List<Placing> placings =
                List.of(
                        new Placing(
                                Items.ARMOR_STAND,
                                Blocks.STONE.defaultBlockState(),
                                air,
                                net.minecraft.world.entity.decoration.ArmorStand.class),
                        new Placing(
                                Items.END_CRYSTAL,
                                Blocks.OBSIDIAN.defaultBlockState(),
                                air,
                                net.minecraft.world.entity.boss.enderdragon.EndCrystal.class),
                        new Placing(
                                Items.MINECART,
                                Blocks.RAIL.defaultBlockState(),
                                air,
                                net.minecraft.world.entity.vehicle.Minecart.class),
                        new Placing(
                                Items.OAK_BOAT,
                                Blocks.STONE.defaultBlockState(),
                                air,
                                net.minecraft.world.entity.vehicle.Boat.class));
        try {
            for (Placing placing : placings) {
                placed(helper, player, placing);
            }
        } finally {
            reset(helper, Blocks.STONE.defaultBlockState(), air);
            leave(helper, player);
        }
        for (String mixin :
                List.of(
                        "ArmorStandItemPlaceMixin",
                        "EndCrystalItemPlaceMixin",
                        "MinecartItemRefusalMixin",
                        "BoatItemRefusalMixin")) {
            require(helper, MixinAudit.isApplied(mixin), mixin);
        }
        helper.succeed();
    }

    private static void placed(GameTestHelper helper, ServerPlayer player, Placing placing) {
        boolean boat = placing.item() == Items.OAK_BOAT;
        // A rail is the clicked block itself; the others stand on the floor.
        BlockState floor = placing.floor();
        Runnable prepare =
                () -> {
                    if (floor.is(Blocks.RAIL)) {
                        reset(helper, Blocks.STONE.defaultBlockState(), placing.state());
                        helper.setBlock(FLOOR.above(), Blocks.RAIL);
                    } else {
                        reset(helper, floor, placing.state());
                    }
                    hold(player, new ItemStack(placing.item(), 1));
                };
        BlockPos clicked = floor.is(Blocks.RAIL) ? AT : FLOOR;
        Runnable act =
                () -> {
                    if (boat) {
                        // High enough that the player does not stand where the boat goes.
                        Vec3 above = helper.absoluteVec(new Vec3(2.5, 3.5, 2.5));
                        player.teleportTo(helper.getLevel(), above.x, above.y, above.z, 0, 90);
                        player.getMainHandItem()
                                .use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
                    } else {
                        player.getMainHandItem()
                                .useOn(
                                        new UseOnContext(
                                                player,
                                                InteractionHand.MAIN_HAND,
                                                hit(helper, clicked, Direction.UP)));
                    }
                };
        String what = placing.item().toString();

        prepare.run();
        List<Object> asked = new ArrayList<>();
        try (Subscription s = hooks().placeEntity().subscribe(asked::add)) {
            act.run();
        }
        require(helper, asked.size() == 1, what + " asked " + asked.size());
        require(helper, around(helper, placing.type()).size() == 1, what + " accept: entity");
        require(helper, held(player, placing.item()) == 0, what + " accept: item");

        prepare.run();
        try (Subscription s = hooks().placeEntity().subscribe(e -> e.cancelled(true))) {
            act.run();
        }
        require(helper, around(helper, placing.type()).isEmpty(), what + " cancel: entity");
        require(helper, held(player, placing.item()) == 1, what + " cancel: item");

        prepare.run();
        try (Subscription s = hooks().placeEntity().subscribe(e -> hold(player, ItemStack.EMPTY))) {
            act.run();
        }
        require(helper, around(helper, placing.type()).isEmpty(), what + " cleared: entity");

        prepare.run();
        try (Subscription s =
                hooks().placeEntity().subscribe(e -> ((McEntity) e.entity()).handle().discard())) {
            act.run();
        }
        require(helper, around(helper, placing.type()).isEmpty(), what + " removed: entity");
        require(helper, held(player, placing.item()) == 1, what + " removed: item");

        prepare.run();
        BlockPos support = floor.is(Blocks.RAIL) ? AT : FLOOR;
        try (Subscription s =
                hooks().placeEntity().subscribe(e -> helper.setBlock(support, Blocks.AIR))) {
            act.run();
        }
        require(helper, around(helper, placing.type()).isEmpty(), what + " no block: entity");
        require(helper, held(player, placing.item()) == 1, what + " no block: item");
    }

    // --- a handler that kicks -------------------------------------------------------------

    private static java.util.function.Consumer<Object> kicking(
            ServerPlayer player, List<Object> asked) {
        return event -> {
            asked.add(event);
            player.connection.disconnect(Component.literal("out"));
        };
    }

    /**
     * Runs {@code use} for a new player holding {@code stack} in {@code hand}, whose handler kicks
     * it. The use is consumed, so the game does nothing more with the held stack.
     */
    /**
     * A handler kicks at the question. The action goes on (ADR-009 amendment I): once the player is
     * removed, the saved items of the kinds in {@code items} plus what {@code world} counts are
     * what was held.
     */
    private static void kicked(
            GameTestHelper helper,
            String what,
            InteractionHand hand,
            ItemStack stack,
            java.util.function.Function<java.util.function.Consumer<Object>, Subscription> listen,
            java.util.function.Function<ServerPlayer, net.minecraft.world.InteractionResult> use,
            java.util.function.IntSupplier world,
            Item... items) {
        ServerPlayer player = join(helper);
        List<Object> asked = new ArrayList<>();
        int count = stack.getCount();
        Item held = stack.getItem();
        try {
            player.getInventory().clearContent();
            player.setItemInHand(hand, stack);
            try (Subscription s = listen.apply(kicking(player, asked))) {
                use.apply(player);
            }
            String when = what + " " + hand;
            require(helper, asked.size() == 1, when + ": asked " + asked.size());
            // What the server does once the action is over.
            player.connection.getConnection().handleDisconnection();
            require(helper, player.hasDisconnected(), when + ": still connected");
            int kept = saved(helper, player, held);
            for (Item other : items) {
                kept += saved(helper, player, other);
            }
            int there = world.getAsInt();
            require(helper, kept + there == count, when + ": saved " + kept + ", world " + there);
        } finally {
            if (!player.hasDisconnected()) {
                leave(helper, player);
            }
        }
    }

    /** The entities of {@code type} around the test, removed once counted. */
    private static int taken(GameTestHelper helper, EntityType<?> type) {
        List<Entity> found =
                helper.getLevel()
                        .getEntities(
                                (Entity) null,
                                area(helper).inflate(4),
                                e -> e.getType() == type && !e.isRemoved());
        found.forEach(Entity::discard);
        return found.size();
    }

    private static int saved(GameTestHelper helper, ServerPlayer player, Item item) {
        var data = helper.getLevel().getServer().getPlayerList().load(player).orElseThrow();
        String id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item).toString();
        int count = 0;
        for (var tag : data.getList("Inventory", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            var stack = (net.minecraft.nbt.CompoundTag) tag;
            if (stack.getString("id").equals(id)) {
                count += stack.getInt("count");
            }
        }
        return count;
    }

    private static net.minecraft.world.InteractionResult onBlock(
            GameTestHelper helper, ServerPlayer player, InteractionHand hand, BlockPos at) {
        return player.gameMode.useItemOn(
                player,
                helper.getLevel(),
                player.getItemInHand(hand),
                hand,
                hit(helper, at, Direction.UP));
    }

    @GameTest(template = "empty", batch = "eris_item_use")
    public static void aHandlerThatKicksLosesAndCopiesNothing(GameTestHelper helper) {
        BlockState air = Blocks.AIR.defaultBlockState();
        for (InteractionHand hand : InteractionHand.values()) {
            Entity cod = fish(helper, EntityType.COD);
            kicked(
                    helper,
                    "bucket",
                    hand,
                    new ItemStack(Items.WATER_BUCKET),
                    handler -> hooks().bucketEntity().subscribe(handler::accept),
                    player -> player.interactOn(cod, hand),
                    () -> 0,
                    Items.COD_BUCKET);

            var cow = mob(helper, EntityType.COW);
            kicked(
                    helper,
                    "name",
                    hand,
                    tags(),
                    handler -> hooks().nameEntity().subscribe(handler::accept),
                    player -> player.interactOn(cow, hand),
                    () -> name(cow) == null ? 0 : 1);

            for (BlockState block :
                    List.of(
                            Blocks.PUMPKIN.defaultBlockState(),
                            Blocks.BEEHIVE
                                    .defaultBlockState()
                                    .setValue(BeehiveBlock.HONEY_LEVEL, 5))) {
                reset(helper, Blocks.STONE.defaultBlockState(), block);
                kicked(
                        helper,
                        "shear " + block.getBlock().getName().getString(),
                        hand,
                        new ItemStack(Items.SHEARS),
                        handler -> hooks().shearBlock().subscribe(handler::accept),
                        player -> onBlock(helper, player, hand, AT),
                        () -> 0);
                // Sheared with the drops, or neither.
                require(
                        helper,
                        (helper.getBlockState(AT) == block)
                                == around(helper, ItemEntity.class).isEmpty(),
                        "shear " + hand + ": " + helper.getBlockState(AT));
            }

            reset(helper, Blocks.STONE.defaultBlockState(), air);
            kicked(
                    helper,
                    "place stand",
                    hand,
                    new ItemStack(Items.ARMOR_STAND, 2),
                    handler -> hooks().placeEntity().subscribe(handler::accept),
                    player -> onBlock(helper, player, hand, FLOOR),
                    () -> taken(helper, EntityType.ARMOR_STAND));
            reset(helper, Blocks.OBSIDIAN.defaultBlockState(), air);
            kicked(
                    helper,
                    "place crystal",
                    hand,
                    new ItemStack(Items.END_CRYSTAL, 2),
                    handler -> hooks().placeEntity().subscribe(handler::accept),
                    player -> onBlock(helper, player, hand, FLOOR),
                    () -> taken(helper, EntityType.END_CRYSTAL));
            reset(helper, Blocks.STONE.defaultBlockState(), air);
            helper.setBlock(FLOOR.above(), Blocks.RAIL);
            kicked(
                    helper,
                    "place cart",
                    hand,
                    new ItemStack(Items.MINECART),
                    handler -> hooks().placeEntity().subscribe(handler::accept),
                    player -> onBlock(helper, player, hand, AT),
                    () -> taken(helper, EntityType.MINECART));
            reset(helper, Blocks.STONE.defaultBlockState(), air);
            kicked(
                    helper,
                    "place boat",
                    hand,
                    new ItemStack(Items.OAK_BOAT),
                    handler -> hooks().placeEntity().subscribe(handler::accept),
                    player -> {
                        Vec3 above = helper.absoluteVec(new Vec3(2.5, 3.5, 2.5));
                        player.teleportTo(helper.getLevel(), above.x, above.y, above.z, 0, 90);
                        return player.gameMode.useItem(
                                player, helper.getLevel(), player.getItemInHand(hand), hand);
                    },
                    () -> taken(helper, EntityType.BOAT));
        }

        // The game picks berries only with the main hand; the held block must not follow.
        for (BlockState plant :
                List.of(
                        Blocks.SWEET_BERRY_BUSH
                                .defaultBlockState()
                                .setValue(SweetBerryBushBlock.AGE, 3),
                        Blocks.CAVE_VINES.defaultBlockState().setValue(CaveVines.BERRIES, true))) {
            boolean bush = plant.is(Blocks.SWEET_BERRY_BUSH);
            reset(helper, Blocks.GRASS_BLOCK.defaultBlockState(), air);
            if (!bush) {
                helper.setBlock(AT.above(), Blocks.STONE);
            }
            helper.setBlock(AT, plant);
            kicked(
                    helper,
                    "harvest " + plant.getBlock().getName().getString(),
                    InteractionHand.MAIN_HAND,
                    new ItemStack(Items.STONE, 4),
                    handler -> hooks().harvest().subscribe(handler::accept),
                    player -> onBlock(helper, player, InteractionHand.MAIN_HAND, AT),
                    () -> helper.getBlockState(AT.above()).is(Blocks.STONE) && bush ? 1 : 0);
            // Picked with the berries dropped, or neither.
            require(
                    helper,
                    (helper.getBlockState(AT) == plant)
                            == around(helper, ItemEntity.class).isEmpty(),
                    "harvest: " + helper.getBlockState(AT));
        }
        reset(helper, Blocks.STONE.defaultBlockState(), air);
        helper.succeed();
    }

    // --- drops ----------------------------------------------------------------------------

    @GameTest(template = "empty", batch = "eris_item_use")
    public static void aDropIsAskedForUnlessItIsADeathDrop(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var drops = bridge().entityHooks().dropItem();
        reset(helper, Blocks.STONE.defaultBlockState(), Blocks.AIR.defaultBlockState());
        var cow = mob(helper, EntityType.COW);
        List<EntityDropItem> asked = new ArrayList<>();
        try (Subscription s = drops.subscribe(asked::add)) {
            cow.spawnAtLocation(new ItemStack(Items.DIAMOND, 3));
        }
        require(helper, asked.size() == 1, "asked " + asked.size());
        require(helper, lying(helper, Items.DIAMOND) == 3, "accept");

        sweepItems(helper);
        ItemEntity[] returned = new ItemEntity[1];
        try (Subscription s = drops.subscribe(e -> e.cancelled(true))) {
            returned[0] = cow.spawnAtLocation(new ItemStack(Items.DIAMOND, 3));
        }
        require(helper, returned[0] != null, "cancel: the caller still gets an entity");
        require(helper, lying(helper, Items.DIAMOND) == 0, "cancel");

        Consumer<EntityDropItem> edit =
                e ->
                        ((ItemEntity) ((McEntity) e.item()).handle())
                                .setItem(new ItemStack(Items.EMERALD, 7));
        try (Subscription s = drops.subscribe(edit)) {
            cow.spawnAtLocation(new ItemStack(Items.DIAMOND, 3));
        }
        require(helper, lying(helper, Items.EMERALD) == 7, "edit");
        require(helper, lying(helper, Items.DIAMOND) == 0, "edit: original");

        sweepItems(helper);
        try (Subscription s = drops.subscribe(e -> ((McEntity) e.item()).handle().discard())) {
            cow.spawnAtLocation(new ItemStack(Items.DIAMOND, 3));
        }
        require(helper, around(helper, ItemEntity.class).isEmpty(), "removed item entity");

        BlockPos to = helper.absolutePos(AT.east(2));
        try (Subscription s = drops.subscribe(e -> e.cancelled(true))) {
            BehaviorUtils.throwItem(cow, new ItemStack(Items.BREAD, 2), Vec3.atCenterOf(to));
        }
        require(helper, lying(helper, Items.BREAD) == 0, "thrown: cancel");
        asked.clear();
        try (Subscription s = drops.subscribe(asked::add)) {
            BehaviorUtils.throwItem(cow, new ItemStack(Items.BREAD, 2), Vec3.atCenterOf(to));
        }
        require(helper, asked.size() == 1 && lying(helper, Items.BREAD) == 2, "thrown: accept");

        sweepItems(helper);
        Vec3 at = helper.absoluteVec(new Vec3(2.5, 2, 2.5));
        ItemEntity bundle = new ItemEntity(level, at.x, at.y, at.z, new ItemStack(Items.BUNDLE));
        List<ItemStack> contents =
                List.of(new ItemStack(Items.APPLE, 2), new ItemStack(Items.CARROT, 4));
        try (Subscription s =
                drops.subscribe(e -> {
                    var item = (ItemEntity) ((McEntity) e.item()).handle();
                    e.cancelled(item.getItem().is(Items.APPLE));
                })) {
            ItemUtils.onContainerDestroyed(bundle, contents.stream().map(ItemStack::copy).toList());
        }
        require(helper, lying(helper, Items.APPLE) == 0, "spill: cancelled");
        require(helper, lying(helper, Items.CARROT) == 4, "spill: kept");

        // Eris giving a player its own stacks back is not a drop a plugin may refuse.
        sweepItems(helper);
        ServerPlayer player = join(helper);
        asked.clear();
        try (Subscription s =
                drops.subscribe(e -> {
                    asked.add(e);
                    e.cancelled(true);
                })) {
            ItemUseMixinSupport.dropUnasked(player, new ItemStack(Items.GOLD_INGOT, 5));
        } finally {
            leave(helper, player);
        }
        require(helper, asked.isEmpty(), "own stacks were asked about");

        // Death drops are collected by captureDrops and never asked about.
        sweep(helper);
        var sheep = mob(helper, EntityType.PIG);
        sheep.setItemSlot(
                net.minecraft.world.entity.EquipmentSlot.MAINHAND,
                new ItemStack(Items.NETHER_STAR));
        sheep.setGuaranteedDrop(net.minecraft.world.entity.EquipmentSlot.MAINHAND);
        try (Subscription s = drops.subscribe(e -> e.cancelled(true))) {
            sheep.kill();
        }
        require(helper, lying(helper, Items.NETHER_STAR) == 1, "death drop");
        sweep(helper);
        for (String mixin :
                List.of(
                        "EntityDropItemMixin",
                        "BehaviorThrowItemMixin",
                        "CatMorningGiftMixin",
                        "SnifferSeedMixin",
                        "WitherRoseDropMixin",
                        "ContainerDestroyedDropMixin")) {
            // Loads the target of a Mixin no action above reaches.
            require(helper, loaded(mixin) && MixinAudit.isApplied(mixin), mixin);
        }
        helper.succeed();
    }

    private static boolean loaded(String mixin) {
        String target =
                switch (mixin) {
                    case "CatMorningGiftMixin" ->
                            "net.minecraft.world.entity.animal.Cat$CatRelaxOnOwnerGoal";
                    case "SnifferSeedMixin" -> "net.minecraft.world.entity.animal.sniffer.Sniffer";
                    default -> null;
                };
        if (target == null) {
            return true;
        }
        try {
            Class.forName(target);
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    private static void sweepItems(GameTestHelper helper) {
        around(helper, ItemEntity.class).forEach(Entity::discard);
    }
}
