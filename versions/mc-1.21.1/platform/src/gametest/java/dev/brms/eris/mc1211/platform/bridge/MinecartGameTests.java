// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.MinecartBridge;
import dev.brms.eris.bridge.Vec3d;
import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MinecartSettingsCarrier;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.TestModEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RailBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * ADR-057 section 8: the minecart bridge and the movement settings. Each movement test ticks a cart
 * once by hand, so the server does not move it in between.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MinecartGameTests {

    private static final String BATCH = "minecart";
    private static final double EPSILON = 1.0E-7;
    private static final double AIR_DRAG = 0.95F;
    private static final double SPEED = 0.4F;

    private MinecartGameTests() {}

    @GameTest(template = "empty", batch = BATCH)
    public static void theMixinIsApplied(GameTestHelper helper) {
        require(helper, MixinAudit.isApplied("AbstractMinecartMixin"), "not applied");
        AbstractMinecart cart = cart(helper, EntityType.MINECART, new Vec3(2.5, 6, 2.5));
        require(
                helper,
                ((MinecartSettingsCarrier) cart).eris$minecartSettings() == null,
                "a cart nobody touched has settings");
        cart.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theSpeedOnADryRail(GameTestHelper helper) {
        rails(helper, false);
        require(helper, near(railStep(helper, null), SPEED), "untouched");
        require(helper, near(railStep(helper, 0.4), SPEED), "set to the default");
        require(helper, near(railStep(helper, 0.2), 0.2F), "0.2");
        require(helper, near(railStep(helper, 0.8), 0.8F), "0.8");
        require(helper, near(railStep(helper, 5.0), 1.2F), "5 is not held at the cap");
        require(helper, near(railStep(helper, 0.0), 0), "0");

        // A cap a mod set stays, and keeps limiting.
        AbstractMinecart capped = onRail(helper, EntityType.MINECART);
        capped.setCurrentCartSpeedCapOnRail(0.3F);
        bridge(helper, capped).setMaxSpeed(0.8);
        require(helper, near(step(capped), 0.3F), "the mod's cap");
        require(helper, capped.getCurrentCartSpeedCapOnRail() == 0.3F, "the cap was written");
        capped.discard();
        clearRails(helper);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theSpeedOnAWetRailAndOfAFurnaceCart(GameTestHelper helper) {
        rails(helper, true);
        require(helper, near(wetStep(helper, null), 0.2F), "untouched");
        require(helper, near(wetStep(helper, 0.8), 0.4F), "0.8");
        require(helper, near(wetStep(helper, 0.2), 0.1F), "0.2");
        clearRails(helper);
        rails(helper, false);

        AbstractMinecart furnace = onRail(helper, EntityType.FURNACE_MINECART);
        MinecartBridge bridge = bridge(helper, furnace);
        bridge.setMaxSpeed(0.1);
        require(helper, near(step(furnace), 0.2F), "the furnace cart obeyed the speed");
        require(helper, bridge.maxSpeed() == 0.1, "the read of the furnace cart");
        furnace.discard();
        clearRails(helper);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anEmptyCartNeedNotSlowDownFaster(GameTestHelper helper) {
        rails(helper, false);
        AbstractMinecart plain = onRail(helper, EntityType.MINECART);
        step(plain);
        require(helper, near(plain.getDeltaMovement().x, 2.0 * 0.96), "untouched: " + plain);
        plain.discard();

        AbstractMinecart fast = onRail(helper, EntityType.MINECART);
        bridge(helper, fast).setSlowWhenEmpty(false);
        step(fast);
        require(helper, near(fast.getDeltaMovement().x, 2.0 * 0.997), "set: " + fast);
        fast.discard();
        clearRails(helper);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theDerailedModifier(GameTestHelper helper) {
        floor(helper);
        AbstractMinecart plain = onGround(helper);
        require(helper, near(step(plain), SPEED * 0.5), "untouched");
        require(helper, near(plain.getDeltaMovement().x, SPEED * 0.5), "untouched velocity");
        plain.discard();

        AbstractMinecart slowed = onGround(helper);
        bridge(helper, slowed).setDerailedVelocityMod(new Vec3d(0.25, 1, 1));
        require(helper, near(step(slowed), SPEED * 0.25), "the modifier");
        slowed.discard();

        AbstractMinecart faster = onGround(helper);
        bridge(helper, faster).setMaxSpeed(0.8);
        require(helper, near(step(faster), 0.8F * 0.5), "the speed limit on the ground");
        faster.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theFlyingModifierLeavesTheDragOfAModAlone(GameTestHelper helper) {
        require(helper, flight(helper, AIR_DRAG, null, null) == SPEED * AIR_DRAG, "untouched");

        AbstractMinecart set = inTheAir(helper);
        bridge(helper, set).setFlyingVelocityMod(new Vec3d(0.5, 1, 1));
        step(set);
        require(helper, near(set.getDeltaMovement().x, SPEED * 0.5), "the modifier");
        require(helper, set.getDragAir() == AIR_DRAG, "the drag was written");
        set.discard();

        AbstractMinecart launched = inTheAir(helper);
        launched.setDragAir(0.8);
        bridge(helper, launched).setFlyingVelocityMod(new Vec3d(0.5, 1, 1));
        step(launched);
        require(helper, near(launched.getDeltaMovement().x, SPEED * 0.8), "the mod's drag");
        require(helper, launched.getDragAir() == 0.8, "the mod's drag was written");
        launched.discard();

        // Only the speed set: the drag stays the game's, bit for bit.
        double fast = flight(helper, AIR_DRAG, 0.8, null);
        require(helper, fast == (double) 0.8F * AIR_DRAG, "speed in the air: " + fast);
        // The lateral air speed a mod set wins over the speed setting.
        double modded = flight(helper, AIR_DRAG, 0.8, 0.3F);
        require(helper, modded == (double) 0.3F * AIR_DRAG, "the mod's air speed: " + modded);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aFactorAboveOneCannotGrowTheMovementWithoutBound(GameTestHelper helper) {
        double height = helper.getLevel().getHeight();
        AbstractMinecart rising = inTheAir(helper);
        // Above the barrier roof of the test structure.
        rising.moveTo(helper.absoluteVec(new Vec3(3.5, 20, 4.5)));
        rising.setDeltaMovement(0, 1, 0);
        bridge(helper, rising).setFlyingVelocityMod(new Vec3d(1, 1.1, 1));
        double start = rising.getY();
        for (int i = 0; i < 300; i++) {
            step(rising);
            double speed = rising.getDeltaMovement().y;
            // Fails at the first tick above the bound, long before the scan could hang.
            require(helper, speed <= height, "tick " + i + ": " + speed);
        }
        require(helper, rising.getDeltaMovement().y == height, "the factor did not apply");
        require(helper, rising.getY() > start + height, "the cart did not rise");
        rising.discard();

        floor(helper);
        AbstractMinecart thrown = onGround(helper);
        bridge(helper, thrown).setDerailedVelocityMod(new Vec3d(1, -1.0E6, 1));
        double before = thrown.getY();
        step(thrown);
        require(helper, thrown.getY() - before <= height, "derailed: " + thrown.getY());
        thrown.discard();

        AbstractMinecart set = inTheAir(helper);
        world(helper).entity(set.getUUID()).orElseThrow().setVelocity(new Vec3d(0, 1.0E9, 0));
        require(helper, set.getDeltaMovement().y == height, "setVelocity up");
        world(helper).entity(set.getUUID()).orElseThrow().setVelocity(new Vec3d(3, -1.0E9, 4));
        require(
                helper,
                set.getDeltaMovement().equals(new Vec3(3, -height, 4)),
                "setVelocity down: " + set.getDeltaMovement());
        set.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theSettersWriteNoNeoForgeValue(GameTestHelper helper) {
        AbstractMinecart cart = inTheAir(helper);
        float cap = cart.getCurrentCartSpeedCapOnRail();
        float vertical = cart.getMaxSpeedAirVertical();
        double drag = cart.getDragAir();
        cart.setMaxSpeedAirLateral(0.7F);
        MinecartBridge bridge = bridge(helper, cart);
        bridge.setMaxSpeed(3);
        bridge.setSlowWhenEmpty(false);
        bridge.setFlyingVelocityMod(new Vec3d(2, 3, 4));
        bridge.setDerailedVelocityMod(new Vec3d(-1, 0, 1));
        require(helper, cart.getCurrentCartSpeedCapOnRail() == cap, "rail cap");
        require(helper, cart.getMaxSpeedAirVertical() == vertical, "vertical air speed");
        require(helper, cart.getMaxSpeedAirLateral() == 0.7F, "lateral air speed");
        require(helper, cart.getDragAir() == drag, "drag");

        require(helper, bridge.maxSpeed() == 3, "maxSpeed");
        require(helper, !bridge.slowWhenEmpty(), "slowWhenEmpty");
        require(helper, bridge.flyingVelocityMod().equals(new Vec3d(2, 3, 4)), "flying");
        require(helper, bridge.derailedVelocityMod().equals(new Vec3d(-1, 0, 1)), "derailed");
        for (double bad : new double[] {-1, Double.NaN, Double.POSITIVE_INFINITY}) {
            bridge.setMaxSpeed(bad);
        }
        require(helper, bridge.maxSpeed() == 3, "a bad speed reached the cart");
        cart.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aModCartWithItsOwnMovementIgnoresTheSettings(GameTestHelper helper) {
        rails(helper, false);
        AbstractMinecart cart = new OwnMovementCart(helper.getLevel());
        cart.moveTo(onRailSpot(helper));
        helper.getLevel().addFreshEntity(cart);
        MinecartBridge bridge = bridge(helper, cart);
        bridge.setMaxSpeed(0.1);
        bridge.setSlowWhenEmpty(false);
        bridge.setFlyingVelocityMod(new Vec3d(0, 0, 0));
        bridge.setDerailedVelocityMod(new Vec3d(0, 0, 0));
        cart.setDeltaMovement(2, 0, 0);
        require(helper, step(cart) == 0, "on the rail");
        require(helper, cart.getDeltaMovement().x == 2.0, "slowdown");
        cart.moveTo(helper.absoluteVec(new Vec3(2.5, 6, 2.5)));
        cart.setDeltaMovement(2, 0, 0);
        require(helper, step(cart) == 0 && cart.getDeltaMovement().x == 2.0, "off the rail");
        require(helper, bridge.maxSpeed() == 0.1, "read");
        cart.discard();
        clearRails(helper);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theReadsAndWritesOfEveryCart(GameTestHelper helper) {
        item(helper, EntityType.MINECART, "minecraft:minecart");
        item(helper, EntityType.CHEST_MINECART, "minecraft:chest_minecart");
        item(helper, EntityType.FURNACE_MINECART, "minecraft:furnace_minecart");
        item(helper, EntityType.TNT_MINECART, "minecraft:tnt_minecart");
        item(helper, EntityType.HOPPER_MINECART, "minecraft:hopper_minecart");
        item(helper, EntityType.COMMAND_BLOCK_MINECART, "minecraft:command_block_minecart");
        item(helper, EntityType.SPAWNER_MINECART, "minecraft:minecart");
        item(helper, TestModEntities.WAGON, "minecraft:minecart");
        item(helper, TestModEntities.FREIGHT_WAGON, "minecraft:chest_minecart");

        AbstractMinecart cart = cart(helper, EntityType.MINECART, new Vec3(2.5, 6, 2.5));
        MinecartBridge bridge = bridge(helper, cart);
        require(helper, bridge.damage() == 0 && bridge.maxSpeed() == 0.4, "defaults");
        require(helper, bridge.slowWhenEmpty(), "default slowWhenEmpty");
        require(helper, bridge.flyingVelocityMod().equals(new Vec3d(.95, .95, .95)), "flying");
        require(helper, bridge.derailedVelocityMod().equals(new Vec3d(.5, .5, .5)), "derailed");
        require(helper, bridge.displayBlock().equals("minecraft:air"), "default block");
        require(helper, bridge.displayOffset() == 6, "default offset");

        bridge.setDamage(55);
        require(helper, bridge.damage() == 55 && !cart.isRemoved(), "damage breaks nothing");
        bridge.setDisplayBlock("minecraft:oak_log[axis=x]");
        require(helper, bridge.displayBlock().equals("minecraft:oak_log[axis=x]"), "block");
        require(helper, cart.hasCustomDisplay(), "custom display");
        boolean refused = false;
        try {
            bridge.setDisplayBlock("minecraft:no_such_block");
        } catch (IllegalArgumentException expected) {
            refused = true;
        }
        require(helper, refused, "an invalid state was accepted");
        require(helper, bridge.displayBlock().equals("minecraft:oak_log[axis=x]"), "changed");
        bridge.setDisplayBlock(null);
        require(helper, !cart.hasCustomDisplay(), "custom display after null");
        bridge.setDisplayOffset(9);
        require(helper, bridge.displayOffset() == 9 && cart.hasCustomDisplay(), "offset");
        require(helper, bridge.displayBlock().equals("minecraft:air"), "air after null");

        bridge.setMaxSpeed(2);
        Throwable[] thrown = new Throwable[1];
        Thread thread =
                new Thread(() -> {
                    try {
                        bridge.setMaxSpeed(1);
                    } catch (Throwable t) {
                        thrown[0] = t;
                    }
                });
        thread.start();
        try {
            thread.join(5000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        require(
                helper,
                thrown[0] instanceof IllegalStateException refusal
                        && refusal.getMessage().equals("Asynchronous minecart max speed!"),
                "off thread: " + thrown[0]);
        require(helper, bridge.maxSpeed() == 2, "changed off thread");

        cart.discard();
        bridge.setDamage(1);
        bridge.setMaxSpeed(1);
        bridge.setDisplayOffset(1);
        bridge.setDisplayBlock("minecraft:stone");
        require(helper, bridge.damage() == 0 && bridge.maxSpeed() == 0.4, "gone");
        require(helper, bridge.displayOffset() == 6, "gone offset");
        require(helper, bridge.displayBlock().equals("minecraft:air"), "gone block");
        require(helper, bridge.itemKey().equals("minecraft:minecart"), "gone item");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void onlyACartHasTheMinecartMembers(GameTestHelper helper) {
        Entity zombie = EntityType.ZOMBIE.create(helper.getLevel());
        zombie.moveTo(helper.absoluteVec(new Vec3(2.5, 6, 2.5)));
        helper.getLevel().addFreshEntity(zombie);
        require(
                helper,
                world(helper).entity(zombie.getUUID()).orElseThrow().minecart().isEmpty(),
                "a zombie has minecart members");
        zombie.discard();
        helper.succeed();
    }

    /** A cart that replaces every method the settings hook into, as a mod's cart may. */
    private static final class OwnMovementCart extends AbstractMinecart {
        OwnMovementCart(Level level) {
            super(TestModEntities.WAGON, level);
        }

        @Override
        public void moveMinecartOnRail(BlockPos pos) {}

        @Override
        protected void applyNaturalSlowdown() {}

        @Override
        protected void comeOffTrack() {}

        @Override
        public AbstractMinecart.Type getMinecartType() {
            return AbstractMinecart.Type.RIDEABLE;
        }

        @Override
        protected Item getDropItem() {
            return Items.MINECART;
        }
    }

    private static void item(GameTestHelper helper, EntityType<?> type, String expected) {
        AbstractMinecart cart = cart(helper, type, new Vec3(2.5, 6, 2.5));
        String actual = bridge(helper, cart).itemKey();
        cart.discard();
        require(helper, expected.equals(actual), type + " gives " + actual);
    }

    /** East-west rails along the row z = 2, at y = 2. */
    private static void rails(GameTestHelper helper, boolean wet) {
        floor(helper);
        BlockState rail =
                Blocks.RAIL
                        .defaultBlockState()
                        .setValue(RailBlock.SHAPE, RailShape.EAST_WEST)
                        .setValue(BaseRailBlock.WATERLOGGED, wet);
        for (int x = 1; x < 12; x++) {
            helper.setBlock(new BlockPos(x, 2, 2), rail);
        }
    }

    private static void clearRails(GameTestHelper helper) {
        for (int x = 1; x < 12; x++) {
            helper.setBlock(new BlockPos(x, 2, 2), Blocks.AIR);
        }
    }

    private static void floor(GameTestHelper helper) {
        for (int x = 0; x < 13; x++) {
            for (int z = 1; z < 7; z++) {
                helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
            }
        }
    }

    private static Vec3 onRailSpot(GameTestHelper helper) {
        return helper.absoluteVec(new Vec3(3.5, 2.0625, 2.5));
    }

    private static AbstractMinecart cart(GameTestHelper helper, EntityType<?> type, Vec3 relative) {
        AbstractMinecart cart = (AbstractMinecart) type.create(helper.getLevel());
        cart.moveTo(helper.absoluteVec(relative));
        helper.getLevel().addFreshEntity(cart);
        return cart;
    }

    /** A cart on the rail, faster than any limit (the game itself caps the velocity at 2). */
    private static AbstractMinecart onRail(GameTestHelper helper, EntityType<?> type) {
        AbstractMinecart cart = cart(helper, type, new Vec3(3.5, 2.0625, 2.5));
        cart.setDeltaMovement(2, 0, 0);
        return cart;
    }

    private static AbstractMinecart onGround(GameTestHelper helper) {
        AbstractMinecart cart = cart(helper, EntityType.MINECART, new Vec3(3.5, 2, 4.5));
        cart.setOnGround(true);
        cart.setDeltaMovement(2, 0, 0);
        return cart;
    }

    private static AbstractMinecart inTheAir(GameTestHelper helper) {
        AbstractMinecart cart = cart(helper, EntityType.MINECART, new Vec3(3.5, 8, 4.5));
        cart.setOnGround(false);
        cart.setDeltaMovement(2, 0, 0);
        return cart;
    }

    /** The velocity along x after one tick in the air. */
    private static double flight(
            GameTestHelper helper, double drag, Double maxSpeed, Float modLateral) {
        AbstractMinecart cart = inTheAir(helper);
        cart.setDragAir(drag);
        if (modLateral != null) {
            cart.setMaxSpeedAirLateral(modLateral);
        }
        if (maxSpeed != null) {
            bridge(helper, cart).setMaxSpeed(maxSpeed);
        }
        step(cart);
        double velocity = cart.getDeltaMovement().x;
        cart.discard();
        return velocity;
    }

    /** One tick; how far the cart went along x. */
    private static double step(AbstractMinecart cart) {
        double before = cart.getX();
        cart.tick();
        return cart.getX() - before;
    }

    private static double railStep(GameTestHelper helper, Double maxSpeed) {
        AbstractMinecart cart = onRail(helper, EntityType.MINECART);
        if (maxSpeed != null) {
            bridge(helper, cart).setMaxSpeed(maxSpeed);
        }
        double moved = step(cart);
        cart.discard();
        return moved;
    }

    private static double wetStep(GameTestHelper helper, Double maxSpeed) {
        AbstractMinecart cart = onRail(helper, EntityType.MINECART);
        if (maxSpeed != null) {
            bridge(helper, cart).setMaxSpeed(maxSpeed);
        }
        // The game notices the water at the end of a tick.
        cart.setDeltaMovement(Vec3.ZERO);
        cart.tick();
        cart.moveTo(onRailSpot(helper));
        cart.setDeltaMovement(2, 0, 0);
        double moved = step(cart);
        require(helper, cart.isInWater(), "the cart is not in water");
        cart.discard();
        return moved;
    }

    private static WorldBridge world(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge.worlds().byKey(Level.OVERWORLD.location().toString()).orElseThrow();
    }

    private static MinecartBridge bridge(GameTestHelper helper, Entity cart) {
        return world(helper).entity(cart.getUUID()).orElseThrow().minecart().orElseThrow();
    }

    private static boolean near(double actual, double expected) {
        return Math.abs(actual - expected) < EPSILON;
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }
}
