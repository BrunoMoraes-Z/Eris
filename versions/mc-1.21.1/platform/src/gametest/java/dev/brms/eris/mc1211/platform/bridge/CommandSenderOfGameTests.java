// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.SenderKind;
import dev.brms.eris.bridge.Tri;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.ServerOpListEntry;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.vehicle.MinecartCommandBlock;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** {@code CommandBridge#senderOf} on the live server (ADR-034 Amendment B). */
@SuppressWarnings("try") // the rule is scoped by try-with-resources
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CommandSenderOfGameTests {

    private CommandSenderOfGameTests() {}

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    private static ErisGameBridge bridge(GameTestHelper helper) {
        return new ErisGameBridge(server(helper), System.getLogger("eris-test"));
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static Zombie zombie(GameTestHelper helper) {
        Zombie zombie = EntityType.ZOMBIE.create(helper.getLevel());
        zombie.moveTo(helper.absoluteVec(new Vec3(1.5, 2, 1.5)));
        zombie.setNoAi(true);
        helper.getLevel().addFreshEntity(zombie);
        return zombie;
    }

    private static ServerPlayer player(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-s-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        server(helper),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server(helper).getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        return player;
    }

    private static Vec3 positionOf(CommandSenderBridge sender) {
        return ((StackSender) sender).commandSource().getPosition();
    }

    @GameTest(template = "empty")
    public static void twoCallsOnAMovedZombieGiveTwoPositions(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Zombie zombie = zombie(helper);
        try {
            EntityBridge entity = bridge.entity(zombie);
            CommandSenderBridge first = bridge.commands().senderOf(entity);
            Vec3 firstAt = positionOf(first);
            zombie.moveTo(zombie.getX() + 3, zombie.getY(), zombie.getZ());
            CommandSenderBridge second = bridge.commands().senderOf(entity);
            Vec3 secondAt = positionOf(second);
            require(helper, first != second, "the sender was cached");
            require(
                    helper,
                    first.kind() == SenderKind.ENTITY
                            && second.entity() != null
                            && second.entity().uuid().equals(zombie.getUUID()),
                    "kind/entity wrong: " + first.kind());
            require(
                    helper,
                    secondAt.x - firstAt.x == 3.0 && positionOf(first).equals(firstAt),
                    "positions " + firstAt + " then " + secondAt);
        } finally {
            zombie.discard();
            bridge.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void anOpLevelChangeShowsOnTheNextCall(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = player(helper);
        try {
            EntityBridge entity = bridge.entity(player);
            boolean before =
                    ((StackSender) bridge.commands().senderOf(entity))
                            .commandSource()
                            .hasPermission(2);
            server(helper)
                    .getPlayerList()
                    .getOps()
                    .add(new ServerOpListEntry(player.getGameProfile(), 2, false));
            boolean after =
                    ((StackSender) bridge.commands().senderOf(entity))
                            .commandSource()
                            .hasPermission(2);
            server(helper).getPlayerList().getOps().remove(player.getGameProfile());
            require(helper, !before && after, "op " + before + " then " + after);
        } finally {
            server(helper).getPlayerList().remove(player);
            bridge.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aRemovedZombieStillGetsASender(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Zombie zombie = zombie(helper);
        try {
            EntityBridge entity = bridge.entity(zombie);
            zombie.discard();
            CommandSenderBridge sender = bridge.commands().senderOf(entity);
            require(helper, sender != null && sender.kind() == SenderKind.ENTITY, "no sender");
            boolean ran = bridge.commands().dispatch(sender, "say hi");
            require(helper, ran, "say did not run");
        } finally {
            bridge.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aPlayerGivesPlayerAndTheJoinPathSender(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = player(helper);
        try (VanillaRule rule = VanillaRule.off(helper)) {
            CommandSenderBridge joined = (CommandSenderBridge) bridge.entity(player);
            CommandSenderBridge sender = bridge.commands().senderOf(bridge.entity(player));
            require(helper, sender.kind() == SenderKind.PLAYER, "kind " + sender.kind());
            require(
                    helper,
                    sender == joined || sender.name().equals(joined.name()),
                    "a different player sender");
            var permissions = PermissionService.permissions();
            require(helper, permissions != null, "no permission service");
            UUID id = player.getUUID();
            Tri list = permissions.check(id, "minecraft.command.list");
            Tri ban = permissions.check(id, "minecraft.command.ban");
            require(
                    helper,
                    list == Tri.TRUE && ban != Tri.TRUE,
                    "permissions list=" + list + " ban=" + ban);
            require(
                    helper,
                    sender.hasPermission("minecraft.command.ban")
                            == joined.hasPermission("minecraft.command.ban"),
                    "senders disagree on ban");
        } finally {
            server(helper).getPlayerList().remove(player);
            bridge.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aCommandMinecartGivesItsCommandBlockSender(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        MinecartCommandBlock cart =
                new MinecartCommandBlock(EntityType.COMMAND_BLOCK_MINECART, helper.getLevel());
        cart.moveTo(helper.absoluteVec(new Vec3(1.5, 2, 1.5)));
        helper.getLevel().addFreshEntity(cart);
        try {
            CommandSenderBridge sender = bridge.commands().senderOf(bridge.entity(cart));
            require(
                    helper,
                    sender.kind() == SenderKind.COMMAND_BLOCK_MINECART
                            && sender.entity() != null
                            && sender.entity().uuid().equals(cart.getUUID()),
                    "kind " + sender.kind() + " entity " + sender.entity());
            require(helper, bridge.commands().dispatch(sender, "say hi"), "say did not run");
        } finally {
            cart.discard();
            bridge.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void anOffThreadCallThrows(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Zombie zombie = zombie(helper);
        try {
            EntityBridge entity = bridge.entity(zombie);
            AtomicReference<Throwable> thrown = new AtomicReference<>();
            Thread thread =
                    new Thread(() -> {
                        try {
                            bridge.commands().senderOf(entity);
                        } catch (Throwable t) {
                            thrown.set(t);
                        }
                    });
            thread.start();
            thread.join(10_000);
            require(
                    helper,
                    thrown.get() instanceof IllegalStateException e
                            && e.getMessage().startsWith("Asynchronous"),
                    "thrown " + thrown.get());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            helper.fail("interrupted");
        } finally {
            zombie.discard();
            bridge.close();
        }
        helper.succeed();
    }
}
