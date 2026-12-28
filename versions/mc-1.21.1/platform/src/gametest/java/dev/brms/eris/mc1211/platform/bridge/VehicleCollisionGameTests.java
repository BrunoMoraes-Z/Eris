// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.VehicleHitBlock;
import dev.brms.eris.bridge.VehicleHitEntity;
import dev.brms.eris.bridge.VehicleHooks;
import dev.brms.eris.bridge.VehicleMove;
import dev.brms.eris.bridge.VehicleTick;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.TestModEntities;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** ADR-070 track V: the vehicle tick and the two collisions, for the game's and a mod's. */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class VehicleCollisionGameTests {

    private static final String BATCH = "eris_vehicle_collision";

    private VehicleCollisionGameTests() {}

    @GameTest(template = "empty", batch = BATCH)
    public static void collisionMixinsAreApplied(GameTestHelper helper) {
        for (String mixin :
                List.of(
                        "AbstractMinecartCollisionMixin",
                        "BoatCollisionMixin",
                        "EntityVehicleHitBlockMixin")) {
            require(helper, MixinAudit.isApplied(mixin), mixin);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPushIsAskedOnceAndARefusalMovesNothing(GameTestHelper helper) {
        for (EntityType<?> type :
                List.of(
                        EntityType.MINECART,
                        EntityType.BOAT,
                        TestModEntities.WAGON,
                        TestModEntities.SKIFF)) {
            Entity vehicle = add(helper, type, 2, 2);
            Entity pig = add(helper, EntityType.PIG, 2, 2);
            pig.setPos(vehicle.getX() + 0.4, vehicle.getY(), vehicle.getZ());
            List<VehicleHitEntity> seen = new ArrayList<>();
            boolean[] refuse = {true};
            try (Subscription one =
                    hooks(helper)
                            .hitEntity()
                            .subscribe(e -> {
                                seen.add(e);
                                e.cancelled(refuse[0]);
                            })) {
                vehicle.setDeltaMovement(Vec3.ZERO);
                pig.setDeltaMovement(Vec3.ZERO);
                vehicle.push(pig);
                require(helper, seen.size() == 1, type + " asked " + seen.size());
                require(helper, seen.get(0).vehicle().uuid().equals(vehicle.getUUID()), "vehicle");
                require(helper, seen.get(0).other().uuid().equals(pig.getUUID()), "other");
                require(helper, still(vehicle) && still(pig), type + " moved though refused");
                refuse[0] = false;
                vehicle.push(pig);
                require(helper, seen.size() == 2, "asked again");
                require(helper, !still(pig), type + " did not push");
                // A passenger is no collision.
                pig.startRiding(vehicle, true);
                vehicle.push(pig);
                require(helper, seen.size() == 2, "a passenger was asked about");
                pig.stopRiding();
            }
            vehicle.push(pig);
            require(helper, seen.size() == 2, "fired without a listener");
            vehicle.discard();
            pig.discard();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aCartTakesNobodyOnWhenRefused(GameTestHelper helper) {
        for (EntityType<?> type : List.of(EntityType.MINECART, TestModEntities.WAGON)) {
            Entity cart = add(helper, type, 2, 2);
            Entity pig = add(helper, EntityType.PIG, 2, 2);
            int[] asked = {0};
            boolean[] refuse = {true};
            try (Subscription one =
                    hooks(helper)
                            .hitEntity()
                            .subscribe(e -> {
                                asked[0]++;
                                e.cancelled(refuse[0]);
                            })) {
                roll(cart, pig);
                require(helper, asked[0] == 1, type + " asked " + asked[0]);
                require(helper, pig.getVehicle() == null, "boarded though refused");
                refuse[0] = false;
                roll(cart, pig);
                require(helper, pig.getVehicle() == cart, type + " did not take the pig");
            }
            pig.stopRiding();
            cart.discard();
            pig.discard();
        }
        helper.succeed();
    }

    /** The cart's own tick: the other cart pushes, and its push is not a second question. */
    @GameTest(template = "empty", batch = BATCH)
    public static void cartAgainstCartIsOneQuestion(GameTestHelper helper) {
        Entity cart = add(helper, EntityType.MINECART, 2, 2);
        Entity other = add(helper, TestModEntities.WAGON, 2, 2);
        List<VehicleHitEntity> seen = new ArrayList<>();
        try (Subscription one = hooks(helper).hitEntity().subscribe(seen::add)) {
            roll(cart, other);
        }
        require(helper, seen.size() == 1, "asked " + seen.size());
        require(helper, seen.get(0).vehicle().uuid().equals(cart.getUUID()), "by the ticked cart");
        cart.discard();
        other.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aWallIsReportedToVehiclesOnly(GameTestHelper helper) {
        for (int y = 3; y <= 5; y++) {
            for (int z = 0; z <= 6; z++) {
                helper.setBlock(new BlockPos(5, y, z), Blocks.STONE);
            }
        }
        List<VehicleHitBlock> seen = new ArrayList<>();
        try (Subscription one = hooks(helper).hitBlock().subscribe(seen::add)) {
            for (EntityType<?> type :
                    List.of(
                            EntityType.BOAT,
                            EntityType.MINECART,
                            TestModEntities.CARPET,
                            EntityType.PIG)) {
                Entity entity = add(helper, type, 2, 3);
                seen.clear();
                entity.move(MoverType.SELF, new Vec3(0, 0, 0.1));
                require(helper, seen.isEmpty(), "no wall there: " + type);
                Vec3 movement = new Vec3(4, 0, 0);
                entity.move(MoverType.SELF, movement);
                boolean vehicle = type != EntityType.PIG;
                require(helper, seen.size() == (vehicle ? 1 : 0), type + " saw " + seen.size());
                if (vehicle) {
                    BlockPos wall = helper.absolutePos(new BlockPos(5, 3, 3));
                    VehicleHitBlock hit = seen.get(0);
                    require(helper, hit.block().pos().x() == wall.getX(), "x " + hit.block());
                    require(helper, hit.velocity().x() == movement.x, "velocity " + hit);
                }
                entity.discard();
            }
        }
        for (int y = 3; y <= 5; y++) {
            for (int z = 0; z <= 6; z++) {
                helper.setBlock(new BlockPos(5, y, z), Blocks.AIR);
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void everyVehicleTickIsReportedAndOnlyThose(GameTestHelper helper) {
        Entity boat = add(helper, EntityType.BOAT, 1, 4);
        Entity cart = add(helper, TestModEntities.WAGON, 2, 4);
        Entity carpet = add(helper, TestModEntities.CARPET, 3, 4);
        Entity pig = add(helper, EntityType.PIG, 4, 4);
        List<VehicleTick> seen = new ArrayList<>();
        List<VehicleMove> moves = new ArrayList<>();
        try (Subscription one = hooks(helper).tick().subscribe(seen::add)) {
            for (Entity entity : List.of(boat, cart, carpet, pig)) {
                tick(entity);
            }
            require(helper, seen.size() == 3, "ticks " + seen.size());
            // A move subscription made while the tick one stays starts from a fresh place.
            try (Subscription two = hooks(helper).move().subscribe(moves::add)) {
                tick(boat);
            }
            boat.setPos(boat.getX() + 1, boat.getY(), boat.getZ());
            tick(boat);
            try (Subscription two = hooks(helper).move().subscribe(moves::add)) {
                tick(boat);
                require(helper, moves.isEmpty(), "stale place reported");
            }
        }
        int count = seen.size();
        tick(boat);
        require(helper, seen.size() == count, "fired without a listener");
        // A handler that removes the vehicle: no move of it follows.
        try (Subscription one = hooks(helper).tick().subscribe(e -> boat.discard());
                Subscription two = hooks(helper).move().subscribe(moves::add)) {
            tick(boat);
        }
        require(helper, moves.isEmpty(), "a removed boat moved");
        cart.discard();
        carpet.discard();
        pig.discard();
        helper.succeed();
    }

    /** One tick of a cart rolling off rails with {@code other} at its place. */
    private static void roll(Entity cart, Entity other) {
        other.setPos(cart.getX(), cart.getY(), cart.getZ());
        cart.setDeltaMovement(0.2, 0, 0);
        cart.tick();
    }

    private static boolean still(Entity entity) {
        Vec3 movement = entity.getDeltaMovement();
        return movement.x == 0 && movement.z == 0;
    }

    private static void tick(Entity entity) {
        EventHooks.fireEntityTickPost(entity);
    }

    private static VehicleHooks hooks(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge.entityHooks().vehicles();
    }

    private static Entity add(GameTestHelper helper, EntityType<?> type, int x, int y) {
        Entity entity = type.create(helper.getLevel());
        entity.moveTo(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(x, y, 3))));
        entity.setNoGravity(true);
        helper.getLevel().addFreshEntity(entity);
        return entity;
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }
}
