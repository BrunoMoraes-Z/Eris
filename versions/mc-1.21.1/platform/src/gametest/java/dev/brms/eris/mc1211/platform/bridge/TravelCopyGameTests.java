// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.EntityDismount;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PortalExit;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.TeleportReason;
import dev.brms.eris.bridge.TeleportRequest;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import dev.brms.eris.mc1211.platform.PluginService;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.horse.Donkey;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Portal;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * A plugin handler that runs while a ridden entity is on its way to another world, and removes or
 * moves it: the entity and what it carries still exist once. Every test counts the entities that
 * joined any level and every diamond they hold.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings({"try", "removal"}) // a subscription is held open
public final class TravelCopyGameTests {

    private static final String BATCH = "eris_travel_copy";

    private static final int DIAMONDS = 5;

    private TravelCopyGameTests() {}

    @GameTest(template = "empty", batch = BATCH)
    public static void aDonkeyRemovedByItsRidersExitIsNotCopied(GameTestHelper helper) {
        try (Joined joined = new Joined(helper)) {
            Entity donkey = joined.donkey();
            Entity pig = joined.ride(donkey);
            require(
                    helper,
                    MixinAudit.isApplied("EntityTravelCopyMixin"),
                    "EntityTravelCopyMixin not applied");
            Entity arrived;
            try (Subscription plugin = dismounts(helper, event -> event.mount().remove())) {
                arrived = donkey.changeDimension(to(level(helper, Level.NETHER)));
            }
            require(helper, arrived == null, "arrived " + arrived);
            joined.expect(EntityType.DONKEY, 0, null);
            joined.expect(EntityType.PIG, 1, level(helper, Level.NETHER));
            joined.expectDiamonds(0);
            require(helper, !pig.isPassenger(), "pig");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aChestBoatRemovedByItsRidersExitKeepsOneContents(GameTestHelper helper) {
        try (Joined joined = new Joined(helper)) {
            Entity boat = joined.chestBoat();
            joined.ride(boat);
            try (Subscription plugin = dismounts(helper, event -> event.mount().remove())) {
                boat.changeDimension(to(level(helper, Level.NETHER)));
            }
            joined.expect(EntityType.CHEST_BOAT, 0, null);
            joined.expectDiamonds(DIAMONDS);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aDonkeyTeleportedAwayByItsRidersExitIsNotCopied(GameTestHelper helper) {
        ServerLevel end = level(helper, Level.END);
        try (Joined joined = new Joined(helper)) {
            Entity donkey = joined.donkey();
            joined.ride(donkey);
            boolean[] asked = {false};
            try (Subscription plugin =
                    dismounts(
                            helper,
                            event -> {
                                if (!asked[0]) {
                                    asked[0] = true;
                                    event.mount().teleport(away());
                                }
                            })) {
                donkey.changeDimension(to(level(helper, Level.NETHER)));
            }
            require(helper, asked[0], "not asked");
            joined.expect(EntityType.DONKEY, 1, end);
            joined.expect(EntityType.PIG, 1, null);
            joined.expectDiamonds(DIAMONDS);
        }
        helper.succeed();
    }

    /** The passenger's own portal event, which runs after the mount let go of it. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aMountRemovedByItsPassengersPortalIsNotCopied(GameTestHelper helper) {
        ServerLevel nether = level(helper, Level.NETHER);
        try (Joined joined = new Joined(helper)) {
            Entity boat = joined.chestBoat();
            Entity pig = joined.ride(boat);
            pig.setAsInsidePortal((Portal) Blocks.NETHER_PORTAL, pig.blockPosition());
            try (Subscription plugin =
                    exits(helper, event -> bridge(helper).entity(boat).remove())) {
                boat.changeDimension(to(nether));
            }
            joined.expect(EntityType.CHEST_BOAT, 0, null);
            joined.expect(EntityType.PIG, 1, nether);
            joined.expectDiamonds(DIAMONDS);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPassengerSentToAnotherWorldIsNotRemounted(GameTestHelper helper) {
        ServerLevel nether = level(helper, Level.NETHER);
        ServerLevel end = level(helper, Level.END);
        try (Joined joined = new Joined(helper)) {
            Entity donkey = joined.donkey();
            Entity pig = joined.ride(donkey);
            pig.setAsInsidePortal((Portal) Blocks.NETHER_PORTAL, pig.blockPosition());
            Entity arrived;
            try (Subscription plugin =
                    exits(
                            helper,
                            event ->
                                    event.to(
                                            new LocationRecord(
                                                    "minecraft:the_end", 40.5, 90, 40.5, 0, 0)))) {
                arrived = donkey.changeDimension(to(nether));
            }
            require(helper, arrived != null && arrived.level() == nether, "donkey " + arrived);
            require(helper, arrived.getPassengers().isEmpty(), "" + arrived.getPassengers());
            joined.expect(EntityType.DONKEY, 1, nether);
            joined.expect(EntityType.PIG, 1, end);
            require(helper, joined.live(EntityType.PIG).get(0).getVehicle() == null, "rides");
            joined.expectDiamonds(DIAMONDS);
        }
        helper.succeed();
    }

    /** A change of position inside one world takes the same method and makes no copy. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aMountRemovedInsideOneWorldGetsNoRiderBack(GameTestHelper helper) {
        try (Joined joined = new Joined(helper)) {
            Entity donkey = joined.donkey();
            Entity pig = joined.ride(donkey);
            Entity arrived;
            try (Subscription plugin = dismounts(helper, event -> event.mount().remove())) {
                arrived = donkey.changeDimension(to(helper.getLevel()));
            }
            require(helper, arrived == null, "arrived " + arrived);
            require(helper, !pig.isPassenger(), "rides a removed mount");
            joined.expect(EntityType.DONKEY, 0, null);
        }
        helper.succeed();
    }

    /** {@code /tp} and mods cross worlds through {@code teleportTo}, which copies the same way. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aTeleportOfAMountItsRidersExitRemovedMakesNoCopy(GameTestHelper helper) {
        try (Joined joined = new Joined(helper)) {
            Entity boat = joined.chestBoat();
            joined.ride(boat);
            boolean moved;
            try (Subscription plugin = dismounts(helper, event -> event.mount().remove())) {
                moved = boat.teleportTo(level(helper, Level.NETHER), 8.5, 80, 8.5, Set.of(), 0, 0);
            }
            require(helper, !moved, "moved");
            joined.expect(EntityType.CHEST_BOAT, 0, null);
            joined.expectDiamonds(DIAMONDS);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aTpHandlerThatMovesTheBoatItselfMakesNoCopy(GameTestHelper helper) {
        try (Joined joined = new Joined(helper)) {
            Entity boat = joined.chestBoat();
            boolean[] asked = {false};
            try (Subscription plugin =
                    bridge(helper)
                            .entityHooks()
                            .teleport()
                            .subscribe((dev.brms.eris.bridge.EntityTeleport event) -> {
                                if (!asked[0]) {
                                    asked[0] = true;
                                    event.entity().teleport(away());
                                }
                            })) {
                var server = helper.getLevel().getServer();
                server.getCommands()
                        .performPrefixedCommand(
                                server.createCommandSourceStack(),
                                "execute in minecraft:the_nether run tp "
                                        + boat.getUUID()
                                        + " 8.5 80 8.5");
            }
            require(helper, asked[0], "not asked");
            joined.expectDiamonds(DIAMONDS);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aTpCommandOfRiderAndMountKeepsOneOfEach(GameTestHelper helper) {
        try (Joined joined = new Joined(helper)) {
            Entity boat = joined.chestBoat();
            Entity pig = joined.ride(boat);
            boat.addTag("eris_tp_pair");
            pig.addTag("eris_tp_pair");
            boolean[] asked = {false};
            try (Subscription plugin =
                    dismounts(
                            helper,
                            event -> {
                                if (!asked[0]) {
                                    asked[0] = true;
                                    event.mount().teleport(away());
                                }
                            })) {
                var server = helper.getLevel().getServer();
                server.getCommands()
                        .performPrefixedCommand(
                                server.createCommandSourceStack(),
                                "execute in minecraft:the_nether run tp @e[tag=eris_tp_pair] 8.5 80 8.5");
            }
            require(helper, asked[0], "not asked");
            joined.expectDiamonds(DIAMONDS);
        }
        helper.succeed();
    }

    /** With no plugin running the game's own path is taken: copy, rider and contents. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aRiddenMountCrossesAsUsualWithoutPlugins(GameTestHelper helper) {
        ServerLevel nether = level(helper, Level.NETHER);
        boolean on = PlatformHooks.TRAVEL.active();
        PlatformHooks.TRAVEL.setActive(false);
        try (Joined joined = new Joined(helper)) {
            Entity donkey = joined.donkey();
            joined.ride(donkey);
            Entity arrived = donkey.changeDimension(to(nether));
            require(helper, arrived != null && arrived.level() == nether, "donkey " + arrived);
            require(helper, arrived.getPassengers().size() == 1, "" + arrived.getPassengers());
            joined.expect(EntityType.DONKEY, 1, nether);
            joined.expect(EntityType.PIG, 1, nether);
            joined.expectDiamonds(DIAMONDS);
        } finally {
            PlatformHooks.TRAVEL.setActive(on);
        }
        helper.succeed();
    }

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

    private static Subscription dismounts(GameTestHelper helper, Consumer<EntityDismount> handler) {
        return bridge(helper).entityHooks().vehicles().dismount().subscribe(handler);
    }

    private static Subscription exits(GameTestHelper helper, Consumer<PortalExit> handler) {
        return bridge(helper).worldHooks().portals().exit().subscribe(handler, () -> false);
    }

    private static TeleportRequest away() {
        return new TeleportRequest(
                new LocationRecord("minecraft:the_end", 40.5, 90, 40.5, 0, 0),
                TeleportReason.PLUGIN,
                false,
                false);
    }

    private static ServerLevel level(
            GameTestHelper helper, net.minecraft.resources.ResourceKey<Level> key) {
        return helper.getLevel().getServer().getLevel(key);
    }

    private static DimensionTransition to(ServerLevel level) {
        return new DimensionTransition(
                level, new Vec3(8.5, 80, 8.5), Vec3.ZERO, 0, 0, DimensionTransition.DO_NOTHING);
    }

    /**
     * Every entity of these tests that joined a level, a copy included. A lookup by UUID would miss
     * one in an unloaded chunk.
     */
    private static final class Joined implements AutoCloseable {
        private final GameTestHelper helper;
        private final List<Entity> seen = new ArrayList<>();
        private final Consumer<EntityJoinLevelEvent> listener;

        Joined(GameTestHelper helper) {
            this.helper = helper;
            listener =
                    event -> {
                        Entity entity = event.getEntity();
                        if (!event.getLevel().isClientSide() && ours(entity)) {
                            seen.add(entity);
                        }
                    };
            NeoForge.EVENT_BUS.addListener(
                    EventPriority.LOWEST, EntityJoinLevelEvent.class, listener);
        }

        private static boolean ours(Entity entity) {
            return entity.getType() == EntityType.DONKEY
                    || entity.getType() == EntityType.CHEST_BOAT
                    || entity.getType() == EntityType.PIG
                    || entity instanceof ItemEntity item && item.getItem().is(Items.DIAMOND);
        }

        Entity donkey() {
            Donkey donkey = (Donkey) add(EntityType.DONKEY);
            donkey.getSlot(499).set(new ItemStack(Items.CHEST));
            donkey.getSlot(500).set(new ItemStack(Items.DIAMOND, DIAMONDS));
            return donkey;
        }

        Entity chestBoat() {
            Entity boat = add(EntityType.CHEST_BOAT);
            ((Container) boat).setItem(0, new ItemStack(Items.DIAMOND, DIAMONDS));
            return boat;
        }

        Entity ride(Entity mount) {
            Entity pig = add(EntityType.PIG);
            require(helper, pig.startRiding(mount, true), "no ride");
            return pig;
        }

        private Entity add(EntityType<?> type) {
            Entity entity = type.create(helper.getLevel());
            entity.moveTo(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 4, 1))));
            entity.setNoGravity(true);
            helper.getLevel().addFreshEntity(entity);
            return entity;
        }

        List<Entity> live(EntityType<?> type) {
            return seen.stream().filter(e -> e.getType() == type && !e.isRemoved()).toList();
        }

        void expect(EntityType<?> type, int count, ServerLevel where) {
            List<Entity> found = live(type);
            require(
                    helper,
                    found.size() == count
                            && (where == null || found.stream().allMatch(e -> e.level() == where)),
                    "expected " + count + " " + type + ", found " + found);
        }

        void expectDiamonds(int expected) {
            int held = 0;
            for (Entity entity : seen) {
                if (entity.isRemoved()) {
                    continue;
                }
                if (entity instanceof ItemEntity item) {
                    held += item.getItem().getCount();
                } else if (entity instanceof Donkey donkey) {
                    held += donkey.getSlot(500).get().getCount();
                } else if (entity instanceof Container container) {
                    held += container.countItem(Items.DIAMOND);
                }
            }
            require(helper, held == expected, "diamonds " + held + ", expected " + expected);
        }

        @Override
        public void close() {
            NeoForge.EVENT_BUS.unregister(listener);
            seen.forEach(e -> {
                if (e instanceof Container container) {
                    container.clearContent();
                }
                e.discard();
            });
        }
    }
}
