// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.EntityTeleport;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerMove;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.TeleportReason;
import dev.brms.eris.bridge.TeleportRequest;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.MoveSupport;
import dev.brms.eris.mc1211.platform.OrderProbe;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundMoveVehiclePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.projectile.ThrownEnderpearl;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Appender;
import org.apache.logging.log4j.core.Filter;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;

/**
 * In-game tests of ADR-030: the player movement hook, plugin authority over every other move of a
 * player (gates G1 and G2), the exemptions, and the Mixin wrap order. The movement packets are
 * driven for real through {@code handleMovePlayer} on a connection over an embedded channel, and
 * the packets the server answers with are read back from the channel.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MoveGameTests {

    private MoveGameTests() {}

    // --- harness ---------------------------------------------------------------------------------

    private record Rig(ServerPlayer player, EmbeddedChannel channel) {}

    /** The real pearl code, with its protected {@code onHit} made callable. */
    private static final class LandingPearl extends ThrownEnderpearl {
        LandingPearl(Level level, LivingEntity owner) {
            super(level, owner);
        }

        void land() {
            onHit(new BlockHitResult(position(), Direction.UP, blockPosition(), false));
        }
    }

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge;
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    private static Rig rig(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-m-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        server(helper),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        server(helper).getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        return new Rig(player, channel);
    }

    private static void drop(GameTestHelper helper, Rig rig) {
        server(helper).getPlayerList().remove(rig.player());
    }

    /** The position packets queued for the client, oldest first; the queue is emptied. */
    private static List<ClientboundPlayerPositionPacket> positionPackets(Rig rig) {
        List<ClientboundPlayerPositionPacket> packets = new ArrayList<>();
        Object next;
        while ((next = rig.channel().readOutbound()) != null) {
            if (next instanceof ClientboundPlayerPositionPacket position) {
                packets.add(position);
            }
        }
        return packets;
    }

    private static void confirm(Rig rig, List<ClientboundPlayerPositionPacket> packets) {
        if (!packets.isEmpty()) {
            rig.player()
                    .connection
                    .handleAcceptTeleportPacket(
                            new ServerboundAcceptTeleportationPacket(
                                    packets.get(packets.size() - 1).getId()));
        }
    }

    /** The client confirms the last teleport, as it does in the real game. */
    private static void settle(Rig rig) {
        confirm(rig, positionPackets(rig));
    }

    private static Vec3 base(GameTestHelper helper) {
        return helper.absoluteVec(new Vec3(2.5, 6.0, 2.5));
    }

    /** Puts the player somewhere without any hook seeing it, and lets the client confirm. */
    private static void place(Rig rig, Vec3 at) {
        settle(rig);
        rig.player().absMoveTo(at.x, at.y, at.z, 0.0F, 0.0F);
        rig.player().connection.resetPosition();
    }

    private static void send(Rig rig, double x, double y, double z) {
        rig.player()
                .connection
                .handleMovePlayer(new ServerboundMovePlayerPacket.Pos(x, y, z, true));
    }

    private static void sendRot(Rig rig, double x, double y, double z, float yaw, float pitch) {
        rig.player()
                .connection
                .handleMovePlayer(
                        new ServerboundMovePlayerPacket.PosRot(x, y, z, yaw, pitch, true));
    }

    private static boolean at(ServerPlayer player, Vec3 position) {
        return player.position().distanceToSqr(position) < 1.0E-9;
    }

    private static String worldKey(GameTestHelper helper) {
        return helper.getLevel().dimension().location().toString();
    }

    private static String describe(ServerPlayer player) {
        return player.level().dimension().location() + " " + player.position();
    }

    private static DimensionTransition transition(ServerLevel level, Vec3 to) {
        return new DimensionTransition(level, to, Vec3.ZERO, 0, 0, DimensionTransition.DO_NOTHING);
    }

    private static void runCommand(GameTestHelper helper, String command) {
        MinecraftServer server = server(helper);
        try {
            server.getCommands()
                    .getDispatcher()
                    .execute(
                            command,
                            server.createCommandSourceStack().withLevel(helper.getLevel()));
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            helper.fail("the command failed: " + command + ": " + e.getMessage());
        }
    }

    private static String tpCommand(Rig rig, Vec3 to) {
        // Plain decimals: the command parser does not read scientific notation.
        return String.format(
                java.util.Locale.ROOT,
                "tp %s %.2f %.2f %.2f",
                rig.player().getGameProfile().getName(),
                to.x,
                to.y,
                to.z);
    }

    private static Subscription vetoAll(ErisGameBridge bridge, List<EntityTeleport> seen) {
        return bridge.entityHooks()
                .teleport()
                .subscribe(e -> {
                    seen.add(e);
                    e.cancelled(true);
                });
    }

    // --- Mixins and wrap order -------------------------------------------------------------------

    @GameTest(template = "empty")
    public static void movementMixinsApplied(GameTestHelper helper) {
        for (String name :
                new String[] {
                    "ServerGamePacketListenerImplMoveMixin",
                    "ServerPlayerMoveMixin",
                    "PlayerListMoveMixin",
                    "LivingEntityAccess"
                }) {
            require(helper, MixinAudit.isApplied(name), name + " was not applied");
        }
        helper.succeed();
    }

    /**
     * The first question of ADR-030: is the gate outermost? The probes stand in for mods wrapping
     * the same methods at a lower and a higher Mixin priority than a mod's default.
     */
    @GameTest(template = "empty")
    public static void gateWrapsOutsideModWrappers(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Rig rig = rig(helper);
        OrderProbe.TRACE.clear();
        Subscription subscription =
                bridge.entityHooks().teleport().subscribe(e -> OrderProbe.TRACE.add("ERIS:hook"));
        try {
            Vec3 target = base(helper);
            rig.player().connection.teleport(target.x, target.y, target.z, 0, 0);
            List<String> teleport = List.copyOf(OrderProbe.TRACE);
            require(
                    helper,
                    teleport.equals(
                            List.of(
                                    "ERIS:hook",
                                    "High:enter",
                                    "Low:enter",
                                    "Low:exit",
                                    "High:exit")),
                    "the gate decides before any mod wrapper of the method runs: " + teleport);
            OrderProbe.TRACE.clear();
            Entity moved =
                    rig.player()
                            .changeDimension(transition(helper.getLevel(), target.add(1, 0, 0)));
            List<String> dimension = List.copyOf(OrderProbe.TRACE);
            require(helper, moved == rig.player(), "the dimension change was allowed");
            // The decision comes after NeoForge's own travel event, inside the mod wrappers of the
            // method, and the same-level teleport inside it does not fire the hook again.
            require(
                    helper,
                    dimension.stream().filter("ERIS:hook"::equals).count() == 1
                            && dimension.indexOf("ERIS:hook") > dimension.indexOf("DimLow:enter")
                            && dimension.indexOf("ERIS:hook") < dimension.indexOf("DimLow:exit"),
                    "one decision, inside the wrappers: " + dimension);
        } finally {
            subscription.close();
            drop(helper, rig);
            OrderProbe.TRACE.clear();
        }
        helper.succeed();
    }

    // --- the move hook ---------------------------------------------------------------------------

    @GameTest(template = "empty")
    public static void inactiveGatesMoveThePlayerAsVanilla(GameTestHelper helper) {
        Rig rig = rig(helper);
        try {
            require(
                    helper,
                    !PlatformHooks.MOVE.active() && !PlatformHooks.TELEPORT.active(),
                    "no plugin: both gates are off");
            Vec3 start = base(helper);
            place(rig, start);
            send(rig, start.x + 1, start.y, start.z);
            require(
                    helper,
                    at(rig.player(), start.add(1, 0, 0)),
                    "the packet applied: " + describe(rig.player()));
            positionPackets(rig);
            rig.player().teleportTo(start.x + 4, start.y, start.z);
            require(
                    helper,
                    positionPackets(rig).size() == 1,
                    "the vanilla teleport sent one packet");
            require(helper, at(rig.player(), start.add(4, 0, 0)), "teleportTo moved the player");
            Entity same = rig.player().changeDimension(transition(helper.getLevel(), start));
            require(helper, same == rig.player() && at(rig.player(), start), "changeDimension ran");
        } finally {
            drop(helper, rig);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void belowThresholdFiresNothingAboveFiresOnce(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Rig rig = rig(helper);
        List<PlayerMove> seen = new CopyOnWriteArrayList<>();
        Subscription subscription = bridge.hooks().move().subscribe(seen::add);
        try {
            require(helper, PlatformHooks.MOVE.active(), "a subscriber turns the gate on");
            Vec3 start = base(helper);
            place(rig, start);
            send(rig, start.x, start.y, start.z); // seeds the last position
            send(rig, start.x + 0.03, start.y, start.z);
            send(rig, start.x + 0.06, start.y, start.z);
            require(
                    helper,
                    seen.isEmpty(),
                    "0.06 blocks is under Paper's threshold: " + seen.size());
            send(rig, start.x + 0.09, start.y, start.z);
            require(
                    helper,
                    seen.size() == 1,
                    "drift accumulates past the threshold: " + seen.size());
            PlayerMove first = seen.get(0);
            require(
                    helper,
                    first.from().x() == start.x
                            && first.to().x() == start.x + 0.09
                            && first.from().worldKey().equals(worldKey(helper))
                            && first.to().worldKey().equals(worldKey(helper)),
                    "from is the last reported position, to is the packet: "
                            + first.from()
                            + " "
                            + first.to());
            require(helper, at(rig.player(), start.add(0.09, 0, 0)), "an uncancelled move applies");
            // Rotation: 5 degrees is under, 11 is over (no wrapping, as Paper).
            sendRot(rig, start.x + 0.09, start.y, start.z, 5.0F, 0.0F);
            require(helper, seen.size() == 1, "5 degrees fires nothing");
            sendRot(rig, start.x + 0.09, start.y, start.z, 11.0F, 0.0F);
            require(helper, seen.size() == 2, "11 degrees fires: " + seen.size());
            require(
                    helper,
                    seen.get(1).from().yaw() == 0.0F,
                    "the rotation came from the last report");
            // A player that stands still fires nothing.
            sendRot(rig, start.x + 0.09, start.y, start.z, 11.0F, 0.0F);
            require(helper, seen.size() == 2, "a still player fires nothing");
        } finally {
            subscription.close();
            drop(helper, rig);
        }
        require(helper, !PlatformHooks.MOVE.active(), "the last subscriber leaving turns it off");
        helper.succeed();
    }

    /**
     * ADR-030 slice 2: an animal the client drives. Paper's threshold and last position apply to
     * the vehicle packet, and a cancel tells the client its old position.
     */
    @GameTest(template = "empty")
    public static void aDrivenPigFiresTheMoveHook(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Rig rig = rig(helper);
        ServerPlayer player = rig.player();
        Vec3 start = base(helper);
        Pig pig = EntityType.PIG.create(helper.getLevel());
        pig.moveTo(start);
        pig.setNoGravity(true);
        helper.getLevel().addFreshEntity(pig);
        List<PlayerMove> seen = new CopyOnWriteArrayList<>();
        boolean[] cancel = {false};
        Subscription subscription =
                bridge.hooks()
                        .move()
                        .subscribe(e -> {
                            seen.add(e);
                            e.cancelled(cancel[0]);
                        });
        try {
            place(rig, start);
            player.setItemInHand(
                    net.minecraft.world.InteractionHand.MAIN_HAND,
                    new ItemStack(Items.CARROT_ON_A_STICK));
            pig.equipSaddle(new ItemStack(Items.SADDLE), null);
            require(helper, player.startRiding(pig, true), "setup");
            require(helper, pig.getControllingPassenger() == player, "not controlling");
            settle(rig);
            // The connection learns the vehicle in its tick.
            player.connection.tick();
            settle(rig);
            Vec3 from = pig.position();
            // Mounting teleported the player, so the last position is the seat: the first packet,
            // at the pig's own height, is a move, as on Paper.
            drive(rig, pig, from);
            seen.clear();
            drive(rig, pig, from.add(0.03, 0, 0));
            require(helper, seen.isEmpty(), "under the threshold: " + seen.size());
            drive(rig, pig, from.add(0.3, 0, 0));
            require(helper, seen.size() == 1, "one move: " + seen.size());
            require(helper, seen.get(0).from().x() == from.x, "from " + seen.get(0).from());
            require(helper, seen.get(0).to().x() == from.x + 0.3, "to " + seen.get(0).to());
            cancel[0] = true;
            positionPackets(rig);
            drive(rig, pig, from.add(0.6, 0, 0));
            require(helper, seen.size() == 2, "cancelled move: " + seen.size());
            List<ClientboundPlayerPositionPacket> packets = positionPackets(rig);
            require(
                    helper,
                    packets.stream().anyMatch(p -> p.getX() == from.x + 0.3),
                    "the client was not told where it was: " + packets.size());
            require(helper, player.getVehicle() == pig, "got off");
        } finally {
            subscription.close();
            player.stopRiding();
            pig.discard();
            drop(helper, rig);
        }
        helper.succeed();
    }

    /** A vehicle position packet, as the client that drives the vehicle sends it. */
    private static void drive(Rig rig, Entity vehicle, Vec3 to) {
        Entity claimed = EntityType.ARMOR_STAND.create(vehicle.level());
        claimed.moveTo(to.x, to.y, to.z, vehicle.getYRot(), vehicle.getXRot());
        rig.player().connection.handleMoveVehicle(new ServerboundMoveVehiclePacket(claimed));
    }

    @GameTest(template = "empty")
    public static void cancellingAMovePutsThePlayerBackWithoutATeleportEvent(
            GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Rig rig = rig(helper);
        List<PlayerMove> seen = new CopyOnWriteArrayList<>();
        AtomicInteger teleports = new AtomicInteger();
        Subscription move =
                bridge.hooks()
                        .move()
                        .subscribe(e -> {
                            seen.add(e);
                            e.cancelled(true);
                        });
        Subscription tp =
                bridge.entityHooks().teleport().subscribe(e -> teleports.incrementAndGet());
        try {
            Vec3 start = base(helper);
            place(rig, start);
            send(rig, start.x, start.y, start.z);
            send(rig, start.x + 1, start.y, start.z);
            require(helper, seen.size() == 1, "the hook ran once: " + seen.size());
            require(
                    helper,
                    at(rig.player(), start),
                    "the player is back at from: " + describe(rig.player()));
            List<ClientboundPlayerPositionPacket> packets = positionPackets(rig);
            require(
                    helper,
                    !packets.isEmpty() && packets.get(packets.size() - 1).getX() == start.x,
                    "the client was told where the player is: " + packets.size());
            require(helper, teleports.get() == 0, "no teleport event for the put-back");
            // The client confirms; the same move is reported again from the same position.
            confirm(rig, packets);
            send(rig, start.x + 1, start.y, start.z);
            require(
                    helper,
                    seen.size() == 2 && seen.get(1).from().x() == start.x,
                    "the last position was reset to from: " + seen.size());
        } finally {
            move.close();
            tp.close();
            drop(helper, rig);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aChangedDestinationBecomesAPluginTeleportFiredOnce(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Rig rig = rig(helper);
        List<EntityTeleport> teleports = new CopyOnWriteArrayList<>();
        Vec3 start = base(helper);
        Vec3 elsewhere = start.add(5, 2, 3);
        Subscription move =
                bridge.hooks()
                        .move()
                        .subscribe(e ->
                                e.to(
                                        new LocationRecord(
                                                worldKey(helper),
                                                elsewhere.x,
                                                elsewhere.y,
                                                elsewhere.z,
                                                0.0F,
                                                0.0F)));
        Subscription tp = bridge.entityHooks().teleport().subscribe(teleports::add);
        try {
            place(rig, start);
            send(rig, start.x, start.y, start.z);
            send(rig, start.x + 1, start.y, start.z);
            require(helper, at(rig.player(), elsewhere), "teleported: " + describe(rig.player()));
            require(
                    helper,
                    teleports.size() == 1 && teleports.get(0).reason() == TeleportReason.PLUGIN,
                    "one teleport event with cause PLUGIN: " + teleports.size());
        } finally {
            move.close();
            tp.close();
            drop(helper, rig);
        }
        helper.succeed();
    }

    // --- authority over mods ---------------------------------------------------------------------

    @GameTest(template = "empty")
    public static void aVetoedTpCommandLeavesThePlayerWhereTheyAre(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Rig rig = rig(helper);
        List<EntityTeleport> seen = new CopyOnWriteArrayList<>();
        Subscription tp = vetoAll(bridge, seen);
        try {
            Vec3 start = base(helper);
            place(rig, start);
            positionPackets(rig);
            runCommand(helper, tpCommand(rig, start.add(7, 0, 0)));
            require(
                    helper,
                    seen.size() == 1 && seen.get(0).reason() == TeleportReason.COMMAND,
                    "one event, cause COMMAND: " + seen.size());
            require(
                    helper,
                    at(rig.player(), start),
                    "the player did not move: " + describe(rig.player()));
            require(
                    helper,
                    !positionPackets(rig).isEmpty(),
                    "the client got a corrective position");
        } finally {
            tp.close();
            drop(helper, rig);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aVetoedEnderPearlLeavesThePlayerWhereTheyAre(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Rig rig = rig(helper);
        List<EntityTeleport> seen = new CopyOnWriteArrayList<>();
        Subscription tp = vetoAll(bridge, seen);
        try {
            Vec3 start = base(helper);
            place(rig, start);
            LandingPearl pearl = new LandingPearl(helper.getLevel(), rig.player());
            pearl.setPos(start.add(6, 0, 0));
            pearl.land();
            require(
                    helper,
                    seen.size() == 1 && seen.get(0).reason() == TeleportReason.ENDER_PEARL,
                    "one event, cause ENDER_PEARL: " + seen.size());
            require(
                    helper,
                    at(rig.player(), start),
                    "the player stayed: " + describe(rig.player()));
        } finally {
            tp.close();
            drop(helper, rig);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aVetoedChorusFruitLeavesThePlayerWhereTheyAre(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Rig rig = rig(helper);
        List<EntityTeleport> seen = new CopyOnWriteArrayList<>();
        Subscription tp = vetoAll(bridge, seen);
        try {
            Vec3 start = base(helper);
            place(rig, start);
            Vec3 dest = start.add(0, 0, 5);
            // A floor below the target: randomTeleport lowers Y to the ground before it teleports.
            helper.getLevel()
                    .setBlock(
                            BlockPos.containing(dest.x, dest.y - 3, dest.z),
                            Blocks.STONE.defaultBlockState(),
                            3);
            // What ChorusFruitItem does: NeoForge's event, then the entity's randomTeleport.
            EntityTeleportEvent.ChorusFruit event =
                    EventHooks.onChorusFruitTeleport(rig.player(), dest.x, dest.y, dest.z);
            require(helper, !event.isCanceled(), "no mod cancelled it");
            rig.player()
                    .randomTeleport(
                            event.getTargetX(), event.getTargetY(), event.getTargetZ(), true);
            require(
                    helper,
                    seen.size() == 1 && seen.get(0).reason() == TeleportReason.CHORUS_FRUIT,
                    "one event, cause CHORUS_FRUIT: " + seen.size());
            require(
                    helper,
                    at(rig.player(), start),
                    "the player stayed: " + describe(rig.player()));
        } finally {
            tp.close();
            drop(helper, rig);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aChorusFruitRevertIsNeverVetoed(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Rig rig = rig(helper);
        List<EntityTeleport> seen = new CopyOnWriteArrayList<>();
        // A region plugin that lets the player in and refuses every later teleport (the way out).
        Subscription tp =
                bridge.entityHooks()
                        .teleport()
                        .subscribe(e -> {
                            seen.add(e);
                            e.cancelled(seen.size() > 1);
                        });
        try {
            Vec3 start = base(helper);
            place(rig, start);
            Vec3 dest = start.add(0, 0, 5);
            // Ground below the target, and solid blocks in the body space: the trial teleport
            // collides and the game restores the origin.
            BlockPos target = BlockPos.containing(dest.x, dest.y, dest.z);
            for (int dy = -1; dy <= 1; dy++) {
                helper.getLevel().setBlock(target.above(dy), Blocks.STONE.defaultBlockState(), 3);
            }
            EntityTeleportEvent.ChorusFruit event =
                    EventHooks.onChorusFruitTeleport(rig.player(), dest.x, dest.y, dest.z);
            boolean landed =
                    rig.player()
                            .randomTeleport(
                                    event.getTargetX(),
                                    event.getTargetY(),
                                    event.getTargetZ(),
                                    true);
            require(helper, !landed, "the trial collided");
            require(helper, seen.size() == 1, "only the trial reached the plugin: " + seen.size());
            require(
                    helper,
                    at(rig.player(), start),
                    "the revert was not vetoed: " + describe(rig.player()));
        } finally {
            tp.close();
            drop(helper, rig);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aModTeleportingAnotherPlayerInsideAnExemptWindowIsStillGated(
            GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Rig first = rig(helper);
        Rig second = rig(helper);
        List<EntityTeleport> seen = new CopyOnWriteArrayList<>();
        Subscription tp = vetoAll(bridge, seen);
        try {
            Vec3 start = base(helper);
            place(first, start);
            place(second, start.add(0, 0, 3));
            boolean begun = MoveSupport.beginExempt(first.player());
            try {
                first.player().connection.teleport(start.x + 1, start.y, start.z, 0.0F, 0.0F);
                second.player().connection.teleport(start.x + 1, start.y, start.z + 3, 0.0F, 0.0F);
            } finally {
                MoveSupport.endExempt(begun);
            }
            require(
                    helper,
                    at(first.player(), start.add(1, 0, 0)),
                    "the exempt player moved: " + describe(first.player()));
            require(
                    helper,
                    seen.size() == 1 && at(second.player(), start.add(0, 0, 3)),
                    "the other player was still gated: " + seen.size());
        } finally {
            tp.close();
            drop(helper, first);
            drop(helper, second);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aModCallingTheMoveMethodsDirectlyIsVetoedSafely(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Rig rig = rig(helper);
        ServerLevel nether = server(helper).getLevel(Level.NETHER);
        List<EntityTeleport> seen = new CopyOnWriteArrayList<>();
        Subscription tp = vetoAll(bridge, seen);
        try {
            require(helper, nether != null, "the nether is loaded");
            Vec3 start = base(helper);
            place(rig, start);
            positionPackets(rig);
            // 1: ServerPlayer#teleportTo(level, ...), same level.
            rig.player()
                    .teleportTo(
                            helper.getLevel(), start.x + 3, start.y, start.z, Set.of(), 0.0F, 0.0F);
            require(
                    helper,
                    at(rig.player(), start),
                    "teleportTo(level) stayed: " + describe(rig.player()));
            // 2: connection.teleport, the lowest level a mod can call.
            rig.player().connection.teleport(start.x + 4, start.y, start.z, 0.0F, 0.0F);
            require(helper, at(rig.player(), start), "connection.teleport stayed");
            // 3: changeDimension to another level returns null, as NeoForge's own cancel does.
            Entity result = rig.player().changeDimension(transition(nether, new Vec3(8, 70, 8)));
            require(helper, result == null, "changeDimension returned null");
            require(
                    helper,
                    rig.player().level() == helper.getLevel() && at(rig.player(), start),
                    "the player is still in the same level: " + describe(rig.player()));
            // 4: teleportTo(level) into another level.
            rig.player().teleportTo(nether, 8, 70, 8, 0.0F, 0.0F);
            require(
                    helper,
                    rig.player().level() == helper.getLevel(),
                    "cross-level teleportTo stayed");
            require(helper, seen.size() == 4, "each attempt fired once: " + seen.size());
            require(helper, !positionPackets(rig).isEmpty(), "the client was resynced");
            require(
                    helper,
                    seen.stream().allMatch(e -> e.reason() == TeleportReason.UNKNOWN),
                    "no-cause callers are UNKNOWN");
        } finally {
            tp.close();
            drop(helper, rig);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aLowestModCannotUndoAPluginCancel(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Rig rig = rig(helper);
        List<EntityTeleport> seen = new CopyOnWriteArrayList<>();
        Subscription tp = vetoAll(bridge, seen);
        Consumer<EntityTeleportEvent> lowest = e -> e.setCanceled(false);
        Consumer<EntityTravelToDimensionEvent> lowestTravel = e -> e.setCanceled(false);
        NeoForge.EVENT_BUS.addListener(
                EventPriority.LOWEST, true, EntityTeleportEvent.class, lowest);
        NeoForge.EVENT_BUS.addListener(
                EventPriority.LOWEST, true, EntityTravelToDimensionEvent.class, lowestTravel);
        try {
            Vec3 start = base(helper);
            place(rig, start);
            runCommand(helper, tpCommand(rig, start.add(5, 0, 0)));
            require(
                    helper,
                    at(rig.player(), start),
                    "the LOWEST listener undid nothing: " + describe(rig.player()));
            Entity result =
                    rig.player().changeDimension(transition(helper.getLevel(), start.add(5, 0, 0)));
            require(
                    helper,
                    result == null && at(rig.player(), start),
                    "nor for a dimension change");
            require(helper, seen.size() == 2, "two decisions: " + seen.size());
        } finally {
            NeoForge.EVENT_BUS.unregister(lowest);
            NeoForge.EVENT_BUS.unregister(lowestTravel);
            tp.close();
            drop(helper, rig);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aModVetoStaysStickyWhateverThePluginDoes(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Rig rig = rig(helper);
        List<EntityTeleport> seen = new CopyOnWriteArrayList<>();
        // A plugin that asks for cancelled events and tries to un-cancel what a mod cancelled.
        Subscription tp =
                bridge.entityHooks()
                        .teleport()
                        .subscribe(
                                e -> {
                                    seen.add(e);
                                    e.cancelled(false);
                                },
                                () -> true);
        Consumer<EntityTeleportEvent.TeleportCommand> modCommand = e -> e.setCanceled(true);
        Consumer<EntityTravelToDimensionEvent> modTravel = e -> e.setCanceled(true);
        NeoForge.EVENT_BUS.addListener(
                EventPriority.NORMAL, true, EntityTeleportEvent.TeleportCommand.class, modCommand);
        try {
            Vec3 start = base(helper);
            place(rig, start);
            runCommand(helper, tpCommand(rig, start.add(5, 0, 0)));
            require(
                    helper,
                    at(rig.player(), start),
                    "the mod's cancel stands: " + describe(rig.player()));
            require(
                    helper,
                    seen.size() == 1 && seen.get(0).vetoed(),
                    "the plugin saw it as vetoed (and the position above shows it could not undo it): "
                            + seen.size());
            NeoForge.EVENT_BUS.unregister(modCommand);
            seen.clear();
            // A mod-cancelled dimension travel never reaches the plugin: it is asked afterwards.
            NeoForge.EVENT_BUS.addListener(
                    EventPriority.NORMAL, true, EntityTravelToDimensionEvent.class, modTravel);
            Entity result =
                    rig.player().changeDimension(transition(helper.getLevel(), start.add(5, 0, 0)));
            require(
                    helper,
                    result == null && at(rig.player(), start),
                    "the mod's travel cancel stands");
            require(
                    helper,
                    seen.isEmpty(),
                    "the plugin was never asked for a travel a mod cancelled");
        } finally {
            NeoForge.EVENT_BUS.unregister(modCommand);
            NeoForge.EVENT_BUS.unregister(modTravel);
            tp.close();
            drop(helper, rig);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aCrossLevelMoveFiresTheHookOnce(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Rig rig = rig(helper);
        ServerLevel nether = server(helper).getLevel(Level.NETHER);
        List<EntityTeleport> seen = new CopyOnWriteArrayList<>();
        Subscription tp = bridge.entityHooks().teleport().subscribe(seen::add);
        try {
            require(helper, nether != null, "the nether is loaded");
            Vec3 start = base(helper);
            place(rig, start);
            rig.player().teleportTo(nether, 8, 70, 8, 0.0F, 0.0F);
            require(helper, rig.player().level() == nether, "allowed: moved to the nether");
            require(helper, seen.size() == 1, "one event for a cross-level move: " + seen.size());
            require(
                    helper,
                    seen.get(0).to().worldKey().equals(Level.NETHER.location().toString())
                            && seen.get(0).from().worldKey().equals(worldKey(helper)),
                    "from and to carry their own worlds");
            seen.clear();
            rig.player().changeDimension(transition(nether, new Vec3(12, 70, 12)));
            require(helper, seen.size() == 1, "one event for a same-level change: " + seen.size());
        } finally {
            tp.close();
            // Back to the test level so the shared world stays as the other tests expect it.
            rig.player().teleportTo(helper.getLevel(), 0, 80, 0, 0.0F, 0.0F);
            drop(helper, rig);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aModTeleportInsideTheDimensionChangeIsStillGated(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Rig rig = rig(helper);
        ServerLevel nether = server(helper).getLevel(Level.NETHER);
        List<EntityTeleport> seen = new CopyOnWriteArrayList<>();
        // The plugin lets the dimension change through and refuses every same-level teleport.
        Subscription tp =
                bridge.entityHooks()
                        .teleport()
                        .subscribe(e -> {
                            seen.add(e);
                            e.cancelled(e.from().worldKey().equals(e.to().worldKey()));
                        });
        // A mod that teleports the player on arrival, from NeoForge's own event.
        Consumer<PlayerEvent.PlayerChangedDimensionEvent> arrival =
                e -> {
                    if (e.getEntity() instanceof ServerPlayer p) {
                        p.teleportTo(p.getX() + 5, p.getY(), p.getZ());
                    }
                };
        NeoForge.EVENT_BUS.addListener(
                EventPriority.NORMAL,
                false,
                PlayerEvent.PlayerChangedDimensionEvent.class,
                arrival);
        try {
            require(helper, nether != null, "the nether is loaded");
            place(rig, base(helper));
            rig.player().teleportTo(nether, 8, 70, 8, 0.0F, 0.0F);
            require(helper, rig.player().level() == nether, "the dimension change went through");
            require(
                    helper,
                    seen.size() == 2,
                    "the mod's arrival teleport reached the plugin: " + seen.size());
            require(
                    helper,
                    at(rig.player(), new Vec3(8, 70, 8)),
                    "and was refused: " + describe(rig.player()));
        } finally {
            NeoForge.EVENT_BUS.unregister(arrival);
            tp.close();
            rig.player().teleportTo(helper.getLevel(), 0, 80, 0, 0.0F, 0.0F);
            drop(helper, rig);
        }
        helper.succeed();
    }

    // --- exemptions ------------------------------------------------------------------------------

    @GameTest(template = "empty")
    public static void vanillaCorrectionsAreNeverVetoed(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Rig rig = rig(helper);
        List<EntityTeleport> seen = new CopyOnWriteArrayList<>();
        List<PlayerMove> moves = new CopyOnWriteArrayList<>();
        Subscription tp = vetoAll(bridge, seen);
        Subscription move = bridge.hooks().move().subscribe(moves::add);
        try {
            Vec3 start = base(helper);
            place(rig, start);
            positionPackets(rig);
            // 40 blocks in one packet: "moved too quickly", answered with a corrective teleport.
            send(rig, start.x + 40, start.y, start.z);
            require(
                    helper,
                    seen.isEmpty(),
                    "the correction did not reach the plugin: " + seen.size());
            require(helper, moves.isEmpty(), "and is not a player move either");
            require(
                    helper,
                    at(rig.player(), start),
                    "the player was corrected: " + describe(rig.player()));
            require(helper, !positionPackets(rig).isEmpty(), "the corrective packet was sent");
        } finally {
            tp.close();
            move.close();
            drop(helper, rig);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void joinAndRespawnAreNotGated(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        List<EntityTeleport> seen = new CopyOnWriteArrayList<>();
        Subscription tp = vetoAll(bridge, seen);
        Rig rig = null;
        ServerPlayer respawned = null;
        try {
            rig = rig(helper);
            require(
                    helper,
                    seen.isEmpty(),
                    "joining fired nothing and was not vetoed: " + seen.size());
            require(
                    helper,
                    server(helper).getPlayerList().getPlayer(rig.player().getUUID())
                            == rig.player(),
                    "the player joined");
            respawned =
                    server(helper)
                            .getPlayerList()
                            .respawn(rig.player(), false, Entity.RemovalReason.KILLED);
            require(helper, seen.isEmpty(), "respawning fired nothing: " + seen.size());
            require(helper, respawned != null, "respawned");
        } finally {
            tp.close();
            if (respawned != null) {
                server(helper).getPlayerList().remove(respawned);
            } else if (rig != null) {
                drop(helper, rig);
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void fakePlayersAndBridgeTeleportsAreNotGated(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Rig rig = rig(helper);
        List<EntityTeleport> seen = new CopyOnWriteArrayList<>();
        Subscription tp = vetoAll(bridge, seen);
        try {
            var fake = FakePlayerFactory.getMinecraft(helper.getLevel());
            Vec3 start = base(helper);
            fake.teleportTo(helper.getLevel(), start.x, start.y, start.z, Set.of(), 0.0F, 0.0F);
            fake.changeDimension(transition(helper.getLevel(), start.add(1, 0, 0)));
            require(helper, seen.isEmpty(), "a fake player is never gated: " + seen.size());
            // The bridge's own teleport already went through the Bukkit event.
            place(rig, start);
            LocationRecord to =
                    new LocationRecord(worldKey(helper), start.x + 3, start.y, start.z, 0.0F, 0.0F);
            boolean moved =
                    bridge.wrap(rig.player())
                            .teleport(TeleportRequest.of(to, TeleportReason.PLUGIN));
            require(
                    helper,
                    moved && at(rig.player(), start.add(3, 0, 0)),
                    "the bridge teleport ran");
            require(helper, seen.isEmpty(), "and fired no second event: " + seen.size());
        } finally {
            tp.close();
            drop(helper, rig);
        }
        helper.succeed();
    }

    // --- backstop and threads --------------------------------------------------------------------

    @GameTest(template = "empty")
    public static void aRawSetPosIsCaughtOnTheNextPacket(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Rig rig = rig(helper);
        List<PlayerMove> seen = new CopyOnWriteArrayList<>();
        Subscription move =
                bridge.hooks()
                        .move()
                        .subscribe(e -> {
                            seen.add(e);
                            e.cancelled(true);
                        });
        try {
            Vec3 start = base(helper);
            place(rig, start);
            send(rig, start.x, start.y, start.z); // seeds
            // A mod moves the player with a raw write: no hook sees it.
            Vec3 jumped = start.add(4, 0, 0);
            rig.player().setPos(jumped);
            rig.player().connection.resetPosition();
            require(helper, seen.isEmpty(), "the raw write fired nothing");
            send(rig, jumped.x, jumped.y, jumped.z);
            require(
                    helper,
                    seen.size() == 1
                            && seen.get(0).from().x() == start.x
                            && seen.get(0).to().x() == jumped.x,
                    "the next packet reported the jump: " + seen.size());
            require(helper, at(rig.player(), start), "and the plugin pushed the player back");
        } finally {
            move.close();
            drop(helper, rig);
        }
        helper.succeed();
    }

    // Its own batch: it keeps a vetoing plugin subscribed across ticks, which no other test may
    // see.
    @GameTest(template = "empty", batch = "eris_move_offthread")
    public static void anOffThreadCallerPassesThroughWithOneWarning(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Rig rig = rig(helper);
        List<EntityTeleport> seen = new CopyOnWriteArrayList<>();
        List<String> warnings = new CopyOnWriteArrayList<>();
        LoggerContext context = (LoggerContext) LogManager.getContext(false);
        Appender appender =
                new AbstractAppender(
                        "eris-move-capture", (Filter) null, null, true, Property.EMPTY_ARRAY) {
                    @Override
                    public void append(LogEvent event) {
                        String message = event.getMessage().getFormattedMessage();
                        if (message.contains("teleport ran off the server thread")) {
                            warnings.add(message);
                        }
                    }
                };
        appender.start();
        context.getConfiguration().getRootLogger().addAppender(appender, null, null);
        context.updateLoggers();
        Subscription tp = vetoAll(bridge, seen);
        Vec3 start = base(helper);
        place(rig, start);
        Vec3 dest = start.add(2, 0, 0);
        // The server thread must keep ticking: the chunk the move touches is served by it.
        CompletableFuture<Void> done =
                CompletableFuture.runAsync(() -> {
                    rig.player().connection.teleport(dest.x, dest.y, dest.z, 0.0F, 0.0F);
                    rig.player().connection.teleport(dest.x, dest.y, dest.z, 0.0F, 0.0F);
                });
        AtomicInteger cleaned = new AtomicInteger();
        helper.succeedWhen(() -> {
            helper.assertTrue(done.isDone(), "waiting for the off-thread caller");
            if (cleaned.getAndIncrement() > 0) {
                return;
            }
            try {
                require(helper, !done.isCompletedExceptionally(), "the caller did not throw");
                require(
                        helper,
                        seen.isEmpty(),
                        "the plugin was not asked off thread: " + seen.size());
                require(
                        helper,
                        at(rig.player(), dest),
                        "the game's move ran: " + describe(rig.player()));
                require(helper, warnings.size() <= 1, "at most one WARN per run: " + warnings);
                MoveGate gate = (MoveGate) MoveSupport.handler();
                require(
                        helper,
                        gate.hasReported("off-thread-teleport"),
                        "the WARN was issued once");
            } finally {
                tp.close();
                context.getConfiguration().getRootLogger().removeAppender("eris-move-capture");
                context.updateLoggers();
                appender.stop();
                drop(helper, rig);
            }
        });
    }
}
