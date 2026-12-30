// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.EntityLeash;
import dev.brms.eris.bridge.EntityUnleash;
import dev.brms.eris.bridge.PlayerCommand;
import dev.brms.eris.bridge.SignOpen;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.entity.decoration.LeashFenceKnotEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The sign and leash hooks of ADR-071 track B1. The hooks are global, so each test subscribes and
 * closes its listeners within one tick. Every leash test counts the leads: exactly one, on the mob,
 * with the player or on the ground.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class SignLeashGameTests {

    private static final String BATCH = "eris_signleash";

    private SignLeashGameTests() {}

    // --- fixture -----------------------------------------------------------------------------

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

    private static ServerPlayer player(GameTestHelper helper, BlockPos at) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-s-" + id.toString().substring(0, 8)), false);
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
        player.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        return player;
    }

    /** Each test works in a space of its own, high enough that nothing else is near. */
    private static BlockPos origin(GameTestHelper helper) {
        return helper.absolutePos(new BlockPos(1, 40, 1));
    }

    private static <T extends Mob> T mob(GameTestHelper helper, EntityType<T> type, BlockPos at) {
        T mob = type.create(helper.getLevel());
        mob.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        mob.setNoAi(true);
        mob.setNoGravity(true);
        helper.getLevel().addFreshEntity(mob);
        return mob;
    }

    /** Leads lying around {@code at}, leads the player holds and leashed mobs. */
    private static int leads(
            GameTestHelper helper, BlockPos at, ServerPlayer player, Leashable... mobs) {
        int count = 0;
        for (ItemEntity item :
                helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(at).inflate(20))) {
            if (item.getItem().is(Items.LEAD)) {
                count += item.getItem().getCount();
            }
        }
        for (ItemStack stack : player.getInventory().items) {
            if (stack.is(Items.LEAD)) {
                count += stack.getCount();
            }
        }
        for (ItemStack stack : player.getInventory().offhand) {
            if (stack.is(Items.LEAD)) {
                count += stack.getCount();
            }
        }
        for (Leashable mob : mobs) {
            if (mob.getLeashHolder() != null) {
                count++;
            }
        }
        return count;
    }

    private static void cleanup(GameTestHelper helper, BlockPos at, ServerPlayer player) {
        for (Entity entity :
                helper.getLevel().getEntitiesOfClass(Entity.class, new AABB(at).inflate(20))) {
            if (!(entity instanceof ServerPlayer)) {
                entity.discard();
            }
        }
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    /** What the listeners saw and what they answer. */
    private static final class Seen implements AutoCloseable {
        final List<EntityLeash> leashes = new ArrayList<>();
        final List<EntityUnleash> unleashes = new ArrayList<>();
        boolean refuse;
        Boolean drop;
        Consumer<Object> during = event -> {};
        private final List<Subscription> subscriptions = new ArrayList<>();

        Seen(ErisGameBridge bridge) {
            subscriptions.add(
                    bridge.entityHooks()
                            .leash()
                            .subscribe(e -> {
                                leashes.add(e);
                                during.accept(e);
                                e.cancelled(refuse);
                            }));
            subscriptions.add(
                    bridge.entityHooks()
                            .unleash()
                            .subscribe(e -> {
                                unleashes.add(e);
                                during.accept(e);
                                if (drop != null) {
                                    e.dropLeash(drop);
                                }
                                e.cancelled(refuse);
                            }));
        }

        @Override
        public void close() {
            subscriptions.forEach(Subscription::close);
        }
    }

    // --- leash by hand -----------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void leashByHandIsAskedBeforeTheLeadIsTaken(GameTestHelper helper) {
        BlockPos at = origin(helper);
        ServerPlayer player = player(helper, at);
        Cow cow = mob(helper, EntityType.COW, at.east());
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.LEAD));
        try (Seen seen = new Seen(bridge(helper))) {
            seen.refuse = true;
            player.interactOn(cow, InteractionHand.MAIN_HAND);
            require(helper, seen.leashes.size() == 1, "asked " + seen.leashes.size());
            require(helper, !cow.isLeashed(), "a refused cow is leashed");
            require(helper, leads(helper, at, player, cow) == 1, "refused: leads");

            // A handler that replaces the held stack gets no free leash.
            seen.refuse = false;
            seen.during =
                    e -> player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.LEAD));
            player.interactOn(cow, InteractionHand.MAIN_HAND);
            require(helper, !cow.isLeashed(), "leashed although the stack was replaced");
            require(helper, leads(helper, at, player, cow) == 1, "replaced: leads");

            seen.during = e -> {};
            player.interactOn(cow, InteractionHand.MAIN_HAND);
            require(helper, cow.getLeashHolder() == player, "not leashed");
            require(helper, leads(helper, at, player, cow) == 1, "leashed: leads");
            EntityLeash asked = seen.leashes.getLast();
            require(helper, !asked.offHand(), "main hand");

            // Taking it off again: refused, then without the item, then with it.
            seen.refuse = true;
            InteractionResult refused = cow.interact(player, InteractionHand.MAIN_HAND);
            require(helper, cow.getLeashHolder() == player, "a refused unleash came off");
            require(helper, !refused.consumesAction(), "refused result " + refused);
            require(helper, leads(helper, at, player, cow) == 1, "refused unleash: leads");
            seen.refuse = false;
            cow.interact(player, InteractionHand.MAIN_HAND);
            require(helper, !cow.isLeashed(), "still leashed");
            EntityUnleash off = seen.unleashes.getLast();
            require(
                    helper,
                    off.reason() == EntityUnleash.Reason.PLAYER_UNLEASH && off.player().isPresent(),
                    "payload " + off.reason());
            require(helper, leads(helper, at, player, cow) == 1, "unleashed: leads");
        } finally {
            cleanup(helper, at, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anEditedDropIsHonoured(GameTestHelper helper) {
        BlockPos at = origin(helper);
        ServerPlayer player = player(helper, at);
        Cow cow = mob(helper, EntityType.COW, at.east());
        cow.setLeashedTo(player, true);
        try (Seen seen = new Seen(bridge(helper))) {
            seen.drop = false;
            cow.interact(player, InteractionHand.MAIN_HAND);
            require(helper, !cow.isLeashed(), "still leashed");
            require(helper, leads(helper, at, player, cow) == 0, "a drop the plugin removed");
        } finally {
            cleanup(helper, at, player);
        }
        helper.succeed();
    }

    // --- fences ------------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void tyingToAFenceAndTakingOffTheKnot(GameTestHelper helper) {
        BlockPos at = origin(helper);
        BlockPos fence = at.south(2);
        helper.getLevel().setBlockAndUpdate(fence, Blocks.OAK_FENCE.defaultBlockState());
        ServerPlayer player = player(helper, at);
        Cow cow = mob(helper, EntityType.COW, at.east());
        cow.setLeashedTo(player, true);
        BlockHitResult hit =
                new BlockHitResult(Vec3.atCenterOf(fence), Direction.NORTH, fence, false);
        try (Seen seen = new Seen(bridge(helper))) {
            seen.refuse = true;
            InteractionResult result =
                    helper.getLevel()
                            .getBlockState(fence)
                            .useWithoutItem(helper.getLevel(), player, hit);
            require(helper, seen.leashes.size() == 1, "asked " + seen.leashes.size());
            require(helper, !result.consumesAction(), "all refused: " + result);
            require(helper, cow.getLeashHolder() == player, "the cow left the player");
            require(helper, knots(helper, fence) == 0, "the new knot stayed");

            seen.refuse = false;
            seen.leashes.clear();
            player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.LEAD, 1));
            new ItemStack(Items.LEAD)
                    .useOn(new UseOnContext(player, InteractionHand.OFF_HAND, hit));
            require(helper, cow.getLeashHolder() instanceof LeashFenceKnotEntity, "not tied");
            require(helper, seen.leashes.getLast().offHand(), "the hand of the lead");
            player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
            LeashFenceKnotEntity knot = (LeashFenceKnotEntity) cow.getLeashHolder();

            // Survival: the knot's click takes the lead off at once, unless refused.
            seen.refuse = true;
            knot.interact(player, InteractionHand.MAIN_HAND);
            require(helper, knot.isAlive() && cow.getLeashHolder() == knot, "refused: untied");
            require(helper, leads(helper, at, player, cow) == 1, "refused knot: leads");

            // Creative: the game's own loop must not take off what was refused.
            player.setGameMode(GameType.CREATIVE);
            knot.interact(player, InteractionHand.MAIN_HAND);
            require(helper, knot.isAlive() && cow.getLeashHolder() == knot, "creative: untied");
            require(helper, leads(helper, at, player, cow) == 1, "creative refused: leads");
            player.setGameMode(GameType.SURVIVAL);

            seen.refuse = false;
            seen.unleashes.clear();
            knot.interact(player, InteractionHand.MAIN_HAND);
            require(helper, seen.unleashes.size() == 1, "asked " + seen.unleashes.size());
            require(helper, !cow.isLeashed() && !knot.isAlive(), "knot or leash stayed");
            require(helper, leads(helper, at, player, cow) == 1, "knot unleash: leads");
        } finally {
            cleanup(helper, at, player);
        }
        helper.succeed();
    }

    private static int knots(GameTestHelper helper, BlockPos fence) {
        return helper.getLevel()
                .getEntitiesOfClass(LeashFenceKnotEntity.class, new AABB(fence))
                .size();
    }

    // --- without a player --------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void distanceHolderAndMounting(GameTestHelper helper) {
        BlockPos at = origin(helper);
        ServerPlayer player = player(helper, at);
        Cow cow = mob(helper, EntityType.COW, at.east(12));
        cow.setLeashedTo(player, true);
        Wolf wolf = mob(helper, EntityType.WOLF, at.west(12));
        wolf.setTame(true, false);
        wolf.setInSittingPose(true);
        wolf.setLeashedTo(player, true);
        try (Seen seen = new Seen(bridge(helper))) {
            seen.refuse = true;
            Leashable.tickLeash(cow);
            Leashable.tickLeash(wolf);
            require(helper, seen.unleashes.size() == 2, "asked " + seen.unleashes.size());
            require(
                    helper,
                    seen.unleashes.stream()
                            .allMatch(e -> e.reason() == EntityUnleash.Reason.DISTANCE),
                    "reasons");
            require(helper, cow.isLeashed() && wolf.isLeashed(), "refused distance came off");
            seen.refuse = false;
            Leashable.tickLeash(cow);
            Leashable.tickLeash(wolf);
            require(helper, !cow.isLeashed() && !wolf.isLeashed(), "distance stayed");
            require(helper, leads(helper, at, player, cow, wolf) == 2, "one lead each");

            // Mounting: a boat is near, the cow gets on it.
            Cow rider = mob(helper, EntityType.COW, at.east(2));
            rider.setLeashedTo(player, true);
            var boat = EntityType.BOAT.create(helper.getLevel());
            boat.moveTo(rider.position());
            helper.getLevel().addFreshEntity(boat);
            seen.unleashes.clear();
            require(helper, rider.startRiding(boat, true), "did not mount");
            require(
                    helper,
                    seen.unleashes.size() == 1
                            && seen.unleashes.get(0).reason() == EntityUnleash.Reason.UNKNOWN,
                    "mount payload");
            require(helper, !rider.isLeashed(), "still leashed on the boat");
            require(helper, leads(helper, at, player, cow, wolf, rider) == 3, "mount: leads");

            // The holder goes: not refusable, and the drop can be removed.
            var stand = EntityType.ARMOR_STAND.create(helper.getLevel());
            stand.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 3.5);
            helper.getLevel().addFreshEntity(stand);
            Cow held = mob(helper, EntityType.COW, at.south(2));
            held.setLeashedTo(stand, true);
            stand.discard();
            seen.unleashes.clear();
            seen.refuse = true;
            seen.drop = false;
            Leashable.tickLeash(held);
            require(
                    helper,
                    seen.unleashes.size() == 1
                            && seen.unleashes.get(0).reason() == EntityUnleash.Reason.HOLDER_GONE,
                    "holder gone payload");
            require(helper, !held.isLeashed(), "a gone holder kept the lead");
            require(helper, leads(helper, at, player, cow, wolf, rider, held) == 3, "no drop");
        } finally {
            cleanup(helper, at, player);
        }
        helper.succeed();
    }

    // --- signs -------------------------------------------------------------------------------

    private static SignBlockEntity sign(GameTestHelper helper, BlockPos pos) {
        helper.getLevel().setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        helper.getLevel().setBlockAndUpdate(pos, Blocks.OAK_SIGN.defaultBlockState());
        return (SignBlockEntity) helper.getLevel().getBlockEntity(pos);
    }

    private static Component run(String text, String command) {
        return Component.literal(text)
                .withStyle(style ->
                        style.withClickEvent(
                                new ClickEvent(ClickEvent.Action.RUN_COMMAND, command)));
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theEditorIsAskedForAndAPlacementFirst(GameTestHelper helper) {
        BlockPos at = origin(helper);
        BlockPos pos = at.south(2);
        ServerPlayer player = player(helper, at);
        SignBlockEntity sign = sign(helper, pos);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.NORTH, pos, false);
        List<SignOpen> seen = new ArrayList<>();
        boolean[] refuse = {true};
        try (Subscription opens =
                bridge(helper)
                        .blocks()
                        .hooks()
                        .signOpen()
                        .subscribe(e -> {
                            seen.add(e);
                            e.cancelled(refuse[0]);
                        })) {
            helper.getLevel().getBlockState(pos).useWithoutItem(helper.getLevel(), player, hit);
            require(helper, seen.size() == 1, "asked " + seen.size());
            require(helper, seen.get(0).cause() == SignOpen.Cause.INTERACT, "cause");
            require(helper, sign.getPlayerWhoMayEdit() == null, "a refused editor was granted");
            refuse[0] = false;
            helper.getLevel().getBlockState(pos).useWithoutItem(helper.getLevel(), player, hit);
            require(
                    helper,
                    player.getUUID().equals(sign.getPlayerWhoMayEdit()),
                    "no editor after an accepted open");

            // Placing: asked once, after the block is in place.
            seen.clear();
            BlockPos floor = at.north(2);
            helper.getLevel().setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.OAK_SIGN, 2));
            player.gameMode.useItemOn(
                    player,
                    helper.getLevel(),
                    player.getMainHandItem(),
                    InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(floor), Direction.UP, floor, false));
            require(helper, seen.size() == 1, "placing asked " + seen.size());
            require(helper, seen.get(0).cause() == SignOpen.Cause.PLACE, "place cause");
            require(
                    helper,
                    helper.getLevel().getBlockEntity(floor.above())
                                    instanceof SignBlockEntity placed
                            && player.getUUID().equals(placed.getPlayerWhoMayEdit()),
                    "the placed sign has no editor");
            require(helper, player.getMainHandItem().getCount() == 1, "one sign used");
        } finally {
            cleanup(helper, at, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedPlacementOpensNoEditor(GameTestHelper helper) {
        BlockPos at = origin(helper);
        BlockPos floor = at.north(2);
        ServerPlayer player = player(helper, at);
        helper.getLevel().setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.OAK_SIGN, 2));
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(floor), Direction.UP, floor, false);
        List<String> order = new ArrayList<>();
        boolean[] refuse = {true};
        try (Subscription places =
                        bridge(helper)
                                .blocks()
                                .hooks()
                                .placeBlock()
                                .subscribe(e -> {
                                    order.add("place");
                                    e.cancelled(refuse[0]);
                                });
                Subscription opens =
                        bridge(helper)
                                .blocks()
                                .hooks()
                                .signOpen()
                                .subscribe(e -> order.add("open"))) {
            player.gameMode.useItemOn(
                    player,
                    helper.getLevel(),
                    player.getMainHandItem(),
                    InteractionHand.MAIN_HAND,
                    hit);
            require(helper, order.equals(List.of("place")), "refused: " + order);
            require(helper, helper.getLevel().getBlockState(floor.above()).isAir(), "a sign stays");
            require(helper, player.getMainHandItem().getCount() == 2, "the sign was used up");
            refuse[0] = false;
            order.clear();
            player.gameMode.useItemOn(
                    player,
                    helper.getLevel(),
                    player.getMainHandItem(),
                    InteractionHand.MAIN_HAND,
                    hit);
            require(helper, order.equals(List.of("place", "open")), "accepted: " + order);
        } finally {
            helper.getLevel().setBlockAndUpdate(floor.above(), Blocks.AIR.defaultBlockState());
            cleanup(helper, at, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPlayerSentAwayWhilePlacingGetsNoEditor(GameTestHelper helper) {
        BlockPos at = origin(helper);
        // A height both the overworld and the nether have.
        BlockPos floor = new BlockPos(at.getX(), 100, at.getZ() - 2);
        ServerPlayer player = player(helper, floor.above());
        var nether = helper.getLevel().getServer().getLevel(Level.NETHER);
        helper.getLevel().setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
        nether.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
        nether.setBlockAndUpdate(floor.above(), Blocks.OAK_SIGN.defaultBlockState());
        SignBlockEntity other = (SignBlockEntity) nether.getBlockEntity(floor.above());
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.OAK_SIGN, 2));
        List<SignOpen> opened = new ArrayList<>();
        try (Subscription places =
                        bridge(helper)
                                .blocks()
                                .hooks()
                                .placeBlock()
                                .subscribe(e ->
                                        player.teleportTo(
                                                nether,
                                                floor.getX() + 0.5,
                                                floor.getY() + 1,
                                                floor.getZ() + 1.5,
                                                0,
                                                0));
                Subscription opens =
                        bridge(helper).blocks().hooks().signOpen().subscribe(opened::add)) {
            player.gameMode.useItemOn(
                    player,
                    helper.getLevel(),
                    player.getMainHandItem(),
                    InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(floor), Direction.UP, floor, false));
            require(helper, player.level() == nether, "the handler did not move the player");
            require(helper, opened.isEmpty(), "asked about " + opened.size() + " editors");
            require(helper, other.getPlayerWhoMayEdit() == null, "editor of the other sign");
        } finally {
            for (var level : List.of(helper.getLevel(), nether)) {
                level.setBlockAndUpdate(floor.above(), Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(floor, Blocks.AIR.defaultBlockState());
            }
            cleanup(helper, at, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aFenceKeepsOnlyTheAcceptedOnes(GameTestHelper helper) {
        BlockPos at = origin(helper);
        BlockPos fence = at.south(2);
        helper.getLevel().setBlockAndUpdate(fence, Blocks.OAK_FENCE.defaultBlockState());
        ServerPlayer player = player(helper, at);
        BlockHitResult hit =
                new BlockHitResult(Vec3.atCenterOf(fence), Direction.NORTH, fence, false);
        try (Seen seen = new Seen(bridge(helper))) {
            // Whichever is asked first, and then whichever is asked second.
            for (int refused = 0; refused < 2; refused++) {
                Cow one = mob(helper, EntityType.COW, at.east());
                Cow two = mob(helper, EntityType.COW, at.west());
                one.setLeashedTo(player, true);
                two.setLeashedTo(player, true);
                int nth = refused;
                seen.leashes.clear();
                seen.during = e -> seen.refuse = seen.leashes.size() - 1 == nth;
                InteractionResult result =
                        helper.getLevel()
                                .getBlockState(fence)
                                .useWithoutItem(helper.getLevel(), player, hit);
                require(helper, seen.leashes.size() == 2, "asked " + seen.leashes.size());
                require(helper, result.consumesAction(), "one tied: " + result);
                require(helper, knots(helper, fence) == 1, "no knot");
                long tied =
                        java.util.stream.Stream.of(one, two)
                                .filter(c -> c.getLeashHolder() instanceof LeashFenceKnotEntity)
                                .count();
                require(helper, tied == 1, "tied " + tied);
                require(helper, leads(helper, at, player, one, two) == 2, "leads");
                one.dropLeash(true, false);
                two.dropLeash(true, false);
                one.discard();
                two.discard();
                helper.getLevel()
                        .getEntitiesOfClass(LeashFenceKnotEntity.class, new AABB(fence))
                        .forEach(Entity::discard);
            }
        } finally {
            cleanup(helper, at, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aSignsCommandsKeepTheSignsSourceAndStopAtARefusal(GameTestHelper helper) {
        BlockPos at = origin(helper);
        BlockPos pos = at.south(2);
        BlockPos first = at.above(3);
        BlockPos second = at.above(4);
        ServerPlayer player = player(helper, at);
        SignBlockEntity sign = sign(helper, pos);
        String place = "setblock %d %d %d minecraft:%s";
        SignText text =
                sign.getFrontText()
                        .setMessage(
                                0,
                                run(
                                        "one",
                                        place.formatted(
                                                first.getX(), first.getY(), first.getZ(), "stone")))
                        .setMessage(
                                1,
                                run(
                                        "two",
                                        "/"
                                                + place.formatted(
                                                        second.getX(),
                                                        second.getY(),
                                                        second.getZ(),
                                                        "stone")));
        sign.setText(text, true);
        sign.setWaxed(true);
        List<PlayerCommand> seen = new ArrayList<>();
        boolean[] refuse = {true};
        try (Subscription commands =
                bridge(helper)
                        .hooks()
                        .command()
                        .subscribe(e -> {
                            seen.add(e);
                            e.cancelled(refuse[0]);
                            if (!refuse[0] && e.message().endsWith("stone")) {
                                e.message(e.message().replace("stone", "gold_block"));
                            }
                        })) {
            boolean ran = sign.executeClickCommandsIfPresent(player, helper.getLevel(), pos, true);
            require(helper, !ran, "a refused click says it ran");
            require(helper, seen.size() == 1, "the second line was asked about: " + seen.size());
            require(helper, seen.get(0).sign().isPresent() && seen.get(0).signFront(), "sign");
            require(helper, seen.get(0).message().startsWith("/setblock"), "slash");
            require(helper, helper.getLevel().getBlockState(first).isAir(), "it ran");

            refuse[0] = false;
            seen.clear();
            // The player is no operator: the sign's level 2 is what lets setblock run.
            require(
                    helper,
                    sign.executeClickCommandsIfPresent(player, helper.getLevel(), pos, true),
                    "did not run");
            require(helper, seen.size() == 2, "asked " + seen.size());
            require(
                    helper,
                    helper.getLevel().getBlockState(first).is(Blocks.GOLD_BLOCK)
                            && helper.getLevel().getBlockState(second).is(Blocks.GOLD_BLOCK),
                    "the edited commands did not run");
        } finally {
            helper.getLevel().setBlockAndUpdate(first, Blocks.AIR.defaultBlockState());
            helper.getLevel().setBlockAndUpdate(second, Blocks.AIR.defaultBlockState());
            cleanup(helper, at, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void signAndLeashMixinsApplied(GameTestHelper helper) {
        for (String mixin :
                List.of(
                        "EntityLeashMixin",
                        "LeadItemLeashMixin",
                        "LeashKnotLeashMixin",
                        "LeashableUnleashMixin",
                        "MobRidingUnleashMixin",
                        "TamableAnimalUnleashMixin",
                        "SignBlockOpenMixin",
                        "SignItemOpenMixin",
                        "SignPlaceMixin",
                        "SignBlockEntityCommandMixin")) {
            require(helper, MixinAudit.isApplied(mixin), mixin + " was not applied");
        }
        helper.succeed();
    }
}
