// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.EntityTeleport;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PortalEnter;
import dev.brms.eris.bridge.PortalExit;
import dev.brms.eris.bridge.PortalReady;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.TeleportReason;
import dev.brms.eris.bridge.TeleportRequest;
import dev.brms.eris.bridge.Vec3d;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.PortalMixinSupport;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.Portal;
import net.minecraft.world.level.block.entity.TheEndGatewayBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The portal hooks of ADR-071: enter, ready, exit and the End gateway. Every test runs within one
 * tick and asks for its hook alone.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings({"try", "removal"}) // a subscription is held open; the mock server player
public final class PortalTransitGameTests {

    private static final String BATCH = "eris_transit";

    private static final BlockPos FLOOR = new BlockPos(2, 1, 2);

    private PortalTransitGameTests() {}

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

    private static Subscription enters(GameTestHelper helper, Consumer<PortalEnter> handler) {
        return bridge(helper).worldHooks().portals().enter().subscribe(handler, () -> false);
    }

    private static Subscription readies(GameTestHelper helper, Consumer<PortalReady> handler) {
        return bridge(helper).worldHooks().portals().ready().subscribe(handler, () -> false);
    }

    private static Subscription exits(GameTestHelper helper, Consumer<PortalExit> handler) {
        return bridge(helper).worldHooks().portals().exit().subscribe(handler, () -> false);
    }

    private static Subscription teleports(GameTestHelper helper, Consumer<EntityTeleport> handler) {
        return bridge(helper).entityHooks().teleport().subscribe(handler, () -> false);
    }

    private static ServerLevel level(
            GameTestHelper helper, net.minecraft.resources.ResourceKey<Level> key) {
        return helper.getLevel().getServer().getLevel(key);
    }

    private static Pig pig(GameTestHelper helper, int x) {
        return helper.spawnWithNoFreeWill(EntityType.PIG, FLOOR.offset(x, 1, 0));
    }

    /** Puts the block where the entity stands and lets it see the entity once. */
    private static void inside(GameTestHelper helper, BlockState state, Entity entity) {
        state.entityInside(helper.getLevel(), entity.blockPosition(), entity);
    }

    private static DimensionTransition to(ServerLevel level, Vec3 at) {
        return new DimensionTransition(
                level, at, Vec3.ZERO, 0.0F, 0.0F, DimensionTransition.DO_NOTHING);
    }

    private static int items(ServerLevel level, Vec3 at) {
        return level.getEntitiesOfClass(
                        ItemEntity.class,
                        new net.minecraft.world.phys.AABB(at, at).inflate(6),
                        e -> !e.isRemoved())
                .size();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theTransitMixinsAreApplied(GameTestHelper helper) {
        for (String mixin :
                new String[] {
                    "EndGatewayBlockMixin", "EntityTransitMixin", "NetherPortalBlockMixin"
                }) {
            Blocks.END_GATEWAY.defaultBlockState();
            require(helper, MixinAudit.isApplied(mixin), mixin);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedEntryLeavesTheEntityOutOfEveryPortal(GameTestHelper helper) {
        BlockPos gateway = FLOOR.offset(3, 1, 0);
        helper.setBlock(gateway, Blocks.END_GATEWAY);
        Pig nether = pig(helper, 0);
        Pig end = pig(helper, 1);
        Pig beam = pig(helper, 3);
        end.moveTo(end.getX(), Math.floor(end.getY()), end.getZ(), 0.0F, 0.0F);
        List<PortalEnter> seen = new ArrayList<>();
        try (Subscription plugin =
                enters(
                        helper,
                        event -> {
                            seen.add(event);
                            event.cancelled(true);
                        })) {
            inside(helper, Blocks.NETHER_PORTAL.defaultBlockState(), nether);
            inside(helper, Blocks.END_PORTAL.defaultBlockState(), end);
            inside(helper, Blocks.END_GATEWAY.defaultBlockState(), beam);
        }
        require(helper, seen.size() == 3, "events " + seen.size());
        require(
                helper,
                seen.stream()
                        .map(PortalEnter::type)
                        .toList()
                        .equals(
                                List.of(
                                        PortalEnter.Type.NETHER,
                                        PortalEnter.Type.ENDER,
                                        PortalEnter.Type.END_GATEWAY)),
                "types");
        require(
                helper,
                nether.portalProcess == null
                        && end.portalProcess == null
                        && beam.portalProcess == null,
                "taken in");
        // Allowed, and the refusal above started no cooldown of the gateway.
        try (Subscription plugin = enters(helper, event -> {})) {
            inside(helper, Blocks.NETHER_PORTAL.defaultBlockState(), nether);
            inside(helper, Blocks.END_GATEWAY.defaultBlockState(), beam);
        }
        require(helper, nether.portalProcess != null, "nether not taken in");
        require(helper, beam.portalProcess != null, "gateway not taken in");
        helper.setBlock(gateway, Blocks.AIR);
        nether.discard();
        end.discard();
        beam.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedReadyStopsAndAnotherWorldIsUsed(GameTestHelper helper) {
        Pig pig = EntityType.PIG.create(helper.getLevel());
        BlockPos at = helper.absolutePos(FLOOR).offset(30 * 4096, 4, 0);
        pig.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0.0F, 0.0F);
        NetherPortalBlock block = (NetherPortalBlock) Blocks.NETHER_PORTAL;
        pig.setAsInsidePortal(block, pig.blockPosition());
        List<PortalReady> seen = new ArrayList<>();
        try (Subscription plugin =
                readies(
                        helper,
                        event -> {
                            seen.add(event);
                            event.cancelled(true);
                        })) {
            require(
                    helper,
                    block.getPortalDestination(helper.getLevel(), pig, pig.blockPosition()) == null,
                    "travelled");
        }
        require(helper, pig.portalProcess == null, "still waiting in the portal");
        require(
                helper,
                seen.size() == 1
                        && seen.get(0).target().orElseThrow().key().equals("minecraft:the_nether"),
                "event");
        var overworld = bridge(helper).worlds().byKey("minecraft:overworld");
        DimensionTransition moved;
        try (Subscription plugin = readies(helper, event -> event.target(overworld))) {
            moved = block.getPortalDestination(helper.getLevel(), pig, pig.blockPosition());
        }
        require(helper, moved != null && moved.newLevel() == helper.getLevel(), "other world");
        try (Subscription plugin = readies(helper, event -> event.target(Optional.empty()))) {
            require(
                    helper,
                    block.getPortalDestination(helper.getLevel(), pig, pig.blockPosition()) == null,
                    "no world, but travelled");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theExitIsThePluginsAndACancelOnlyDropsTheEdits(GameTestHelper helper) {
        ServerLevel nether = level(helper, Level.NETHER);
        Vec3 meant = new Vec3(100.5, 80, 100.5);
        Vec3 wanted = new Vec3(120.5, 90, 130.5);

        Pig edited = pig(helper, 0);
        edited.setAsInsidePortal((Portal) Blocks.NETHER_PORTAL, edited.blockPosition());
        Entity arrived;
        try (Subscription plugin =
                exits(
                        helper,
                        event -> {
                            event.to(
                                    new LocationRecord(
                                            "minecraft:the_nether",
                                            wanted.x,
                                            wanted.y,
                                            wanted.z,
                                            90,
                                            0));
                            event.velocityAfter(new Vec3d(0, 1, 0));
                        })) {
            arrived = edited.changeDimension(to(nether, meant));
        }
        require(helper, arrived != null && arrived.level() == nether, "did not travel");
        require(helper, arrived.position().distanceTo(wanted) < 0.01, "at " + arrived.position());
        require(helper, arrived.getDeltaMovement().y == 1.0, "velocity");
        require(helper, edited.isRemoved(), "copied");
        arrived.discard();

        Pig refused = pig(helper, 1);
        refused.setAsInsidePortal((Portal) Blocks.NETHER_PORTAL, refused.blockPosition());
        try (Subscription plugin =
                exits(
                        helper,
                        event -> {
                            event.to(new LocationRecord("minecraft:the_nether", 0, 70, 0, 0, 0));
                            event.cancelled(true);
                        })) {
            arrived = refused.changeDimension(to(nether, meant));
        }
        require(
                helper,
                arrived != null && arrived.position().distanceTo(meant) < 0.01,
                "a cancel must keep the game's travel");
        arrived.discard();

        Pig gone = pig(helper, 3);
        gone.setAsInsidePortal((Portal) Blocks.NETHER_PORTAL, gone.blockPosition());
        UUID id = gone.getUUID();
        try (Subscription plugin = exits(helper, event -> gone.discard())) {
            arrived = gone.changeDimension(to(nether, meant));
        }
        require(helper, arrived == null && nether.getEntity(id) == null, "a removed entity copied");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedGatewayKeepsRiderAndItemWhereTheyAre(GameTestHelper helper) {
        BlockPos block = FLOOR.offset(1, 1, 1);
        helper.setBlock(block, Blocks.END_GATEWAY);
        BlockPos gateway = helper.absolutePos(block);
        Pig mount = pig(helper, 0);
        Pig rider = pig(helper, 0);
        require(helper, rider.startRiding(mount, true), "no ride");
        ItemEntity item = helper.spawnItem(Items.DIAMOND, 1.5F, 3.0F, 1.5F);
        item.setItem(new ItemStack(Items.DIAMOND, 7));
        Vec3 target = Vec3.atBottomCenterOf(helper.absolutePos(FLOOR.offset(0, 4, 0)));
        Vec3 start = mount.position();
        Vec3 itemStart = item.position();
        mount.setAsInsidePortal((Portal) Blocks.END_GATEWAY, gateway);
        item.setAsInsidePortal((Portal) Blocks.END_GATEWAY, gateway);
        List<String> order = new ArrayList<>();
        try (Subscription plugin =
                        teleports(
                                helper,
                                event -> {
                                    order.add(event.reason() + " " + event.gateway().isPresent());
                                    event.cancelled(true);
                                });
                Subscription after = exits(helper, event -> order.add("exit"))) {
            require(
                    helper,
                    mount.changeDimension(to(helper.getLevel(), target)) == null,
                    "travelled");
            require(
                    helper,
                    item.changeDimension(to(helper.getLevel(), target)) == null,
                    "item travelled");
        }
        require(
                helper,
                order.equals(List.of("END_GATEWAY true", "END_GATEWAY true")),
                "events " + order);
        require(helper, mount.position().equals(start), "mount moved");
        require(helper, rider.getVehicle() == mount, "rider taken off");
        require(helper, !item.isRemoved() && item.position().equals(itemStart), "item moved");
        require(helper, items(helper.getLevel(), itemStart) == 1, "items");

        order.clear();
        try (Subscription plugin = teleports(helper, event -> order.add("teleport"));
                Subscription after = exits(helper, event -> order.add("exit"))) {
            require(helper, item.changeDimension(to(helper.getLevel(), target)) == item, "item");
        }
        require(helper, order.equals(List.of("teleport", "exit")), "order " + order);
        require(helper, item.position().distanceTo(target) < 0.01, "item not moved");
        require(helper, item.getItem().getCount() == 7, "count");
        item.discard();
        rider.discard();
        mount.discard();
        helper.setBlock(block, Blocks.AIR);
        helper.succeed();
    }

    /** Takes the entity into the portal and lets the portal say where it leads, as a tick does. */
    private static DimensionTransition leading(
            GameTestHelper helper, BlockState state, Entity entity, BlockPos at) {
        state.entityInside(helper.getLevel(), at, entity);
        require(helper, entity.portalProcess != null, "not taken in: " + state);
        return ((Portal) state.getBlock()).getPortalDestination(helper.getLevel(), entity, at);
    }

    /** A mount with its rider and a stack of seven, through one portal, every hook accepting. */
    private static void crosses(
            GameTestHelper helper, BlockState state, BlockPos at, ServerLevel destination) {
        Pig mount = pig(helper, 0);
        Pig rider = pig(helper, 0);
        require(helper, rider.startRiding(mount, true), "no ride");
        ItemEntity item = helper.spawnItem(Items.DIAMOND, 1.5F, 3.0F, 1.5F);
        item.setItem(new ItemStack(Items.DIAMOND, 7));
        // The End portal takes only what touches its shape, the lower part of the block.
        mount.moveTo(at.getX() + 0.5, at.getY() + 0.1, at.getZ() + 0.5, 0.0F, 0.0F);
        item.moveTo(at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5, 0.0F, 0.0F);
        List<String> events = new ArrayList<>();
        Entity arrived;
        Entity dropped;
        try (Subscription entered = enters(helper, event -> events.add("enter"));
                Subscription waited = readies(helper, event -> events.add("ready"));
                Subscription left = exits(helper, event -> events.add("exit"));
                Subscription moved = teleports(helper, event -> events.add("teleport"))) {
            arrived = mount.changeDimension(leading(helper, state, mount, at));
            dropped = item.changeDimension(leading(helper, state, item, at));
        }
        require(helper, arrived != null && arrived.level() == destination, "mount " + state);
        require(
                helper,
                arrived.getPassengers().size() == 1
                        && arrived.getPassengers().get(0).getUUID().equals(rider.getUUID())
                        && arrived.getPassengers().get(0).level() == destination,
                "rider " + arrived.getPassengers() + " " + state);
        require(
                helper,
                dropped instanceof ItemEntity stack
                        && stack.level() == destination
                        && stack.getItem().getCount() == 7,
                "item " + state);
        if (destination != helper.getLevel()) {
            // One copy of each: the originals are gone.
            require(
                    helper,
                    mount.isRemoved() && rider.isRemoved() && item.isRemoved(),
                    "an original stayed " + state);
        }
        require(helper, events.contains("enter") && events.contains("exit"), "events " + events);
        arrived.getPassengers().forEach(Entity::discard);
        arrived.discard();
        dropped.discard();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRiddenMountAndAStackCrossEveryPortalOnce(GameTestHelper helper) {
        BlockPos at = helper.absolutePos(FLOOR.offset(1, 1, 1));
        crosses(helper, Blocks.NETHER_PORTAL.defaultBlockState(), at, level(helper, Level.NETHER));
        crosses(helper, Blocks.END_PORTAL.defaultBlockState(), at, level(helper, Level.END));
        BlockPos block = FLOOR.offset(3, 1, 3);
        helper.setBlock(block, Blocks.END_GATEWAY);
        BlockPos gateway = helper.absolutePos(block);
        var entity = helper.getLevel().getBlockEntity(gateway);
        require(helper, entity instanceof TheEndGatewayBlockEntity, "no block entity");
        ((TheEndGatewayBlockEntity) entity)
                .setExitPosition(helper.absolutePos(FLOOR.offset(0, 4, 0)), true);
        // The second traveller finds a gateway cooling down, so the item gets its own.
        BlockPos other = FLOOR.offset(5, 1, 3);
        gatewayCrossing(helper, block, other);
        helper.succeed();
    }

    private static void gatewayCrossing(GameTestHelper helper, BlockPos first, BlockPos second) {
        helper.setBlock(second, Blocks.END_GATEWAY);
        BlockPos exit = helper.absolutePos(FLOOR.offset(0, 4, 0));
        ((TheEndGatewayBlockEntity) helper.getLevel().getBlockEntity(helper.absolutePos(second)))
                .setExitPosition(exit, true);
        Pig mount = pig(helper, 0);
        Pig rider = pig(helper, 0);
        require(helper, rider.startRiding(mount, true), "no ride");
        ItemEntity item = helper.spawnItem(Items.DIAMOND, 1.5F, 3.0F, 1.5F);
        item.setItem(new ItemStack(Items.DIAMOND, 7));
        BlockState state = Blocks.END_GATEWAY.defaultBlockState();
        List<String> events = new ArrayList<>();
        try (Subscription entered = enters(helper, event -> events.add("enter"));
                Subscription left = exits(helper, event -> events.add("exit"));
                Subscription moved = teleports(helper, event -> events.add("teleport"))) {
            require(
                    helper,
                    mount.changeDimension(leading(helper, state, mount, helper.absolutePos(first)))
                            == mount,
                    "mount did not cross");
            require(
                    helper,
                    item.changeDimension(leading(helper, state, item, helper.absolutePos(second)))
                            == item,
                    "item did not cross");
        }
        require(helper, rider.getVehicle() == mount, "rider lost");
        require(helper, Math.abs(mount.getX() - exit.getX() - 0.5) < 0.01, "mount not moved");
        require(helper, Math.abs(item.getX() - exit.getX() - 0.5) < 0.01, "item not moved");
        require(helper, item.getItem().getCount() == 7, "count");
        require(helper, events.contains("teleport") && events.contains("exit"), "" + events);
        rider.discard();
        mount.discard();
        item.discard();
        helper.setBlock(first, Blocks.AIR);
        helper.setBlock(second, Blocks.AIR);
    }

    /** The passengers get the transition a plugin changed, to another dimension included. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aRiddenMountRedirectedToAnotherWorldKeepsItsRider(GameTestHelper helper) {
        ServerLevel end = level(helper, Level.END);
        Pig mount = pig(helper, 0);
        Pig rider = pig(helper, 0);
        require(helper, rider.startRiding(mount, true), "no ride");
        mount.setAsInsidePortal((Portal) Blocks.NETHER_PORTAL, mount.blockPosition());
        Entity arrived;
        try (Subscription plugin =
                exits(
                        helper,
                        event ->
                                event.to(
                                        new LocationRecord(
                                                "minecraft:the_end", 40.5, 90, 40.5, 0, 0)))) {
            arrived =
                    mount.changeDimension(
                            to(level(helper, Level.NETHER), new Vec3(100.5, 80, 100.5)));
        }
        require(helper, arrived != null && arrived.level() == end, "not in the End");
        require(
                helper,
                arrived.getPassengers().size() == 1
                        && arrived.getPassengers().get(0).level() == end
                        && arrived.getPassengers().get(0).getUUID().equals(rider.getUUID()),
                "rider " + arrived.getPassengers());
        require(helper, mount.isRemoved() && rider.isRemoved(), "an original stayed");
        arrived.getPassengers().forEach(Entity::discard);
        arrived.discard();
        helper.succeed();
    }

    /** A plugin teleport is no portal exit: no second event, no loop, one copy. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aTeleportFromInsideTheExitMovesTheEntityOnce(GameTestHelper helper) {
        ServerLevel nether = level(helper, Level.NETHER);
        Pig pig = pig(helper, 0);
        pig.setAsInsidePortal((Portal) Blocks.NETHER_PORTAL, pig.blockPosition());
        EntityBridge wrapper = bridge(helper).entity(pig);
        List<PortalExit> seen = new ArrayList<>();
        boolean[] moved = {false};
        Entity arrived;
        try (Subscription plugin =
                exits(
                        helper,
                        event -> {
                            seen.add(event);
                            moved[0] =
                                    wrapper.teleport(
                                            TeleportRequest.of(
                                                    new LocationRecord(
                                                            "minecraft:the_nether",
                                                            300.5,
                                                            80,
                                                            300.5,
                                                            0,
                                                            0),
                                                    TeleportReason.PLUGIN));
                        })) {
            arrived = pig.changeDimension(to(nether, new Vec3(100.5, 80, 100.5)));
        }
        require(helper, moved[0], "the teleport failed");
        require(helper, seen.size() == 1, "events " + seen.size());
        require(helper, arrived == null && pig.isRemoved(), "travelled twice");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aDimensionAModRefusesStaysRefusedAfterARedirect(GameTestHelper helper) {
        ServerLevel nether = level(helper, Level.NETHER);
        Pig pig = pig(helper, 0);
        pig.setAsInsidePortal((Portal) Blocks.NETHER_PORTAL, pig.blockPosition());
        Vec3 start = pig.position();
        Consumer<EntityTravelToDimensionEvent> mod =
                event -> {
                    if (event.getEntity() == pig && event.getDimension() == Level.END) {
                        event.setCanceled(true);
                    }
                };
        NeoForge.EVENT_BUS.addListener(
                EventPriority.NORMAL, false, EntityTravelToDimensionEvent.class, mod);
        Entity arrived;
        try (Subscription plugin =
                exits(
                        helper,
                        event ->
                                event.to(
                                        new LocationRecord("minecraft:the_end", 0, 70, 0, 0, 0)))) {
            arrived = pig.changeDimension(to(nether, new Vec3(200.5, 80, 200.5)));
        } finally {
            NeoForge.EVENT_BUS.unregister(mod);
        }
        require(helper, arrived == null, "travelled");
        require(helper, !pig.isRemoved() && pig.position().equals(start), "moved");
        pig.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPlayersGatewayTeleportNamesTheGateway(GameTestHelper helper) {
        BlockPos block = FLOOR.offset(2, 1, 1);
        helper.setBlock(block, Blocks.END_GATEWAY);
        BlockPos gateway = helper.absolutePos(block);
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-g-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        try {
            player.setAsInsidePortal((Portal) Blocks.END_GATEWAY, gateway);
            Vec3 start = player.position();
            Vec3 target = start.add(3, 0, 0);
            List<EntityTeleport> seen = new ArrayList<>();
            try (Subscription plugin =
                    teleports(
                            helper,
                            event -> {
                                seen.add(event);
                                event.cancelled(true);
                            })) {
                DimensionTransition transition = to(helper.getLevel(), target);
                PortalMixinSupport.causes()
                        .leaving(player, (Portal) Blocks.END_GATEWAY, transition);
                require(helper, player.changeDimension(transition) == null, "travelled");
            }
            require(helper, player.position().equals(start), "moved");
            require(
                    helper,
                    seen.size() == 1
                            && seen.get(0).reason() == TeleportReason.END_GATEWAY
                            && seen.get(0).gateway().isPresent()
                            && seen.get(0).gateway().get().pos().x() == gateway.getX(),
                    "events " + seen.size());
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
            helper.setBlock(block, Blocks.AIR);
        }
        helper.succeed();
    }
}
