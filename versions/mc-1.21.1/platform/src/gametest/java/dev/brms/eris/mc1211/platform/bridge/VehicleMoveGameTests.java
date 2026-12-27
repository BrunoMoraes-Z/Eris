// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.VehicleHooks;
import dev.brms.eris.bridge.VehicleMove;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** ADR-062 track V4a: the vehicle move hook. The entity tick event is posted by hand. */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class VehicleMoveGameTests {

    private static final String BATCH = "eris_vehicle_move";

    private VehicleMoveGameTests() {}

    @GameTest(template = "empty", batch = BATCH)
    public static void aBoatReportsFromItsLastReportedPlace(GameTestHelper helper) {
        Entity boat = add(helper, EntityType.BOAT);
        Entity pig = add(helper, EntityType.PIG);
        require(helper, MixinAudit.isApplied("VehiclePlaceMixin"), "mixin");
        List<VehicleMove> seen = new ArrayList<>();
        try (Subscription one = hooks(helper).move().subscribe(seen::add)) {
            tick(boat);
            require(helper, seen.isEmpty(), "the first tick only records");
            tick(boat);
            require(helper, seen.isEmpty(), "at rest");
            double start = boat.getX();
            boat.setPos(start + 1, boat.getY(), boat.getZ());
            tick(boat);
            require(helper, seen.size() == 1, "" + seen.size());
            require(helper, seen.get(0).from().x() == start, "from " + seen.get(0).from());
            require(helper, seen.get(0).to().x() == start + 1, "to " + seen.get(0).to());
            boat.setYRot(boat.getYRot() + 5);
            tick(boat);
            require(helper, seen.size() == 2, "a turn");
            pig.setPos(pig.getX() + 1, pig.getY(), pig.getZ());
            tick(pig);
            require(helper, seen.size() == 2, "not a vehicle");
        }
        // A place kept from an earlier subscription is not reported.
        boat.setPos(boat.getX() + 3, boat.getY(), boat.getZ());
        try (Subscription one = hooks(helper).move().subscribe(seen::add)) {
            tick(boat);
            require(helper, seen.size() == 2, "stale place reported");
        }
        tick(boat);
        require(helper, seen.size() == 2, "fired without a listener");
        boat.discard();
        pig.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aHandlersOwnMoveIsNotReportedAgain(GameTestHelper helper) {
        Entity boat = add(helper, EntityType.BOAT);
        Entity cart = add(helper, EntityType.MINECART);
        List<VehicleMove> seen = new ArrayList<>();
        try (Subscription one =
                hooks(helper)
                        .move()
                        .subscribe(e -> {
                            seen.add(e);
                            boat.setPos(boat.getX(), boat.getY() + 2, boat.getZ());
                        })) {
            tick(boat);
            boat.setPos(boat.getX() + 1, boat.getY(), boat.getZ());
            tick(boat);
            tick(boat);
            require(helper, seen.size() == 1, "boat " + seen.size());
            // A cart is compared with its place at the start of the tick.
            cart.setOldPosAndRot();
            cart.setPos(cart.getX() + 0.5, cart.getY(), cart.getZ());
            tick(cart);
            require(helper, seen.size() == 2, "cart");
            require(helper, seen.get(1).from().x() == cart.xo, "from");
            cart.setOldPosAndRot();
            tick(cart);
            require(helper, seen.size() == 2, "a cart at rest");
        }
        boat.discard();
        cart.discard();
        helper.succeed();
    }

    /**
     * The budget of ADR-062 section 4: an empty handler, 100 moving carts among 5000 other
     * entities. The number is logged; the assertion is loose, a shared machine cannot hold 0.05 ms.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void theListenerStaysCheap(GameTestHelper helper) {
        List<Entity> carts = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            carts.add(add(helper, EntityType.MINECART));
        }
        Entity other = add(helper, EntityType.PIG);
        Entity resting = add(helper, EntityType.MINECART);
        resting.setOldPosAndRot();
        for (Entity cart : carts) {
            cart.setOldPosAndRot();
            cart.xo = cart.getX() - 0.1;
        }
        double without = medianMillis(carts, other);
        double with;
        long idle;
        long idleBefore = idleBytes(other, resting);
        try (Subscription one = hooks(helper).move().subscribe(e -> {})) {
            medianMillis(carts, other);
            with = medianMillis(carts, other);
            idle = idleBytes(other, resting);
        }
        System.getLogger("eris-test")
                .log(
                        System.Logger.Level.INFO,
                        "ERIS-VEHICLE-MOVE without={0} ms with={1} ms delta={2} ms;"
                                + " idle bytes/100000 posts: without={3} with={4}",
                        String.format("%.4f", without),
                        String.format("%.4f", with),
                        String.format("%.4f", with - without),
                        idleBefore,
                        idle);
        require(helper, with - without < 1.0, "far over budget: " + (with - without) + " ms");
        carts.forEach(Entity::discard);
        other.discard();
        resting.discard();
        helper.succeed();
    }

    /** One server tick's worth of posts: 100 carts and 5000 other entities, the median of many. */
    private static double medianMillis(List<Entity> carts, Entity other) {
        long[] runs = new long[400];
        for (int run = 0; run < runs.length; run++) {
            long start = System.nanoTime();
            for (Entity cart : carts) {
                tick(cart);
            }
            for (int i = 0; i < 5000; i++) {
                tick(other);
            }
            runs[run] = System.nanoTime() - start;
        }
        Arrays.sort(runs);
        return runs[runs.length / 2] / 1_000_000.0;
    }

    private static long idleBytes(Entity other, Entity resting) {
        com.sun.management.ThreadMXBean bean =
                (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long best = Long.MAX_VALUE;
        for (int attempt = 0; attempt < 5; attempt++) {
            long before = bean.getCurrentThreadAllocatedBytes();
            for (int i = 0; i < 50_000; i++) {
                tick(other);
                tick(resting);
            }
            best = Math.min(best, bean.getCurrentThreadAllocatedBytes() - before);
        }
        return best;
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

    private static Entity add(GameTestHelper helper, EntityType<?> type) {
        Entity entity = type.create(helper.getLevel());
        entity.moveTo(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 4, 1))));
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
