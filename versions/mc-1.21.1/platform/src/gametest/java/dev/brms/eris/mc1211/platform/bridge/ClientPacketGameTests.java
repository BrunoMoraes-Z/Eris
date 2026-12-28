// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.suggestion.Suggestion;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.PlayerTabComplete;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ClientPacketMixinSupport;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ServerboundClientInformationPacket;
import net.minecraft.network.protocol.game.ClientboundCommandSuggestionsPacket;
import net.minecraft.network.protocol.game.ServerboundCommandSuggestionPacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.ChatVisiblity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The locale and completion packet hooks and {@code selectEntities}. */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ClientPacketGameTests {

    private ClientPacketGameTests() {}

    private record Mock(ServerPlayer player, EmbeddedChannel channel) {}

    private static Mock mock(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-c-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        return new Mock(player, channel);
    }

    private static void remove(GameTestHelper helper, Mock mock) {
        helper.getLevel().getServer().getPlayerList().remove(mock.player());
    }

    private static ErisGameBridge bridge(GameTestHelper helper) {
        return new ErisGameBridge(helper.getLevel().getServer(), System.getLogger("eris-test"));
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            throw new GameTestAssertException(message);
        }
    }

    private static ServerboundClientInformationPacket settings(String language, int distance) {
        return new ServerboundClientInformationPacket(
                new ClientInformation(
                        language,
                        distance,
                        ChatVisiblity.FULL,
                        true,
                        0,
                        HumanoidArm.RIGHT,
                        false,
                        true));
    }

    @GameTest(template = "empty")
    public static void theLocaleHookFiresBeforeTheOptionsAreApplied(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Mock mock = mock(helper);
        List<String> seen = new ArrayList<>();
        Subscription subscription =
                bridge.hooks()
                        .localeChange()
                        .subscribe(change ->
                                seen.add(change.locale() + " was " + change.player().locale()));
        try {
            var connection = mock.player().connection;
            connection.handleClientInformation(settings("pt_br", 8));
            connection.handleClientInformation(settings("pt_br", 8));
            connection.handleClientInformation(settings("pt_br", 3));
            require(helper, seen.equals(List.of("pt_br was en_us")), "seen " + seen);
            require(
                    helper,
                    mock.player().clientInformation().language().equals("pt_br"),
                    "the options were not applied");
            subscription.close();
            require(
                    helper,
                    ClientPacketMixinSupport.locales() == null,
                    "the switch stayed on without a subscriber");
            connection.handleClientInformation(settings("fr_fr", 8));
            require(helper, seen.size() == 1, "fired without a subscriber: " + seen);
        } finally {
            subscription.close();
            bridge.close();
            remove(helper, mock);
        }
        helper.succeed();
    }

    /** What the player was sent as answer to request {@code id}, or null. */
    private static ClientboundCommandSuggestionsPacket answer(Mock mock, int id) {
        mock.channel().runPendingTasks();
        for (Object packet : mock.channel().outboundMessages()) {
            if (packet instanceof ClientboundCommandSuggestionsPacket suggestions
                    && suggestions.id() == id) {
                return suggestions;
            }
        }
        return null;
    }

    /** As the network thread hands a request to the packet listener. */
    private static void request(Mock mock, int id, String line) {
        var connection = mock.player().connection;
        Thread network =
                new Thread(() ->
                        connection.handleCustomCommandSuggestions(
                                new ServerboundCommandSuggestionPacket(id, line)));
        network.start();
        try {
            network.join(5000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @GameTest(template = "empty", timeoutTicks = 200)
    public static void aCompletionRequestIsOfferedOffTheMainThread(GameTestHelper helper) {
        require(
                helper,
                MixinAudit.isApplied("ServerGamePacketListenerImplClientMixin"),
                "ServerGamePacketListenerImplClientMixin was not applied");
        ErisGameBridge bridge = bridge(helper);
        Mock mock = mock(helper);
        List<String> seen = new CopyOnWriteArrayList<>();
        Thread serverThread = Thread.currentThread();
        Subscription subscription =
                bridge.hooks()
                        .tabComplete()
                        .subscribe(request -> {
                            seen.add(
                                    request.buffer()
                                            + (Thread.currentThread() == serverThread
                                                    ? " on the server thread"
                                                    : ""));
                            if (request.buffer().equals("/erisanswer a b")) {
                                request.completions(
                                        List.of(
                                                new PlayerTabComplete.Completion("bee", null),
                                                new PlayerTabComplete.Completion("10", null),
                                                new PlayerTabComplete.Completion("2", null),
                                                new PlayerTabComplete.Completion("+5", null),
                                                new PlayerTabComplete.Completion(
                                                        "ant", "{\"text\":\"tip\"}")));
                                request.handled(true);
                            } else if (request.buffer().equals("/erisempty ")) {
                                request.handled(true);
                            } else if (request.buffer().equals("/seed ")) {
                                request.cancelled(true);
                            }
                        });
        mock.channel().outboundMessages().clear();
        request(mock, 1, "/erisanswer a b");
        request(mock, 2, "/erisempty ");
        request(mock, 3, "/seed ");
        // Nobody takes this one: the game answers it, on the server thread.
        request(mock, 4, "/gam");
        // From the server thread nothing is intercepted.
        mock.player()
                .connection
                .handleCustomCommandSuggestions(
                        new ServerboundCommandSuggestionPacket(5, "/erisdirect "));
        helper.runAfterDelay(
                40,
                () -> {
                    try {
                        require(
                                helper,
                                seen.size() == 4
                                        && seen.stream().noneMatch(s -> s.contains(" on ")),
                                "seen " + seen);
                        var handled = answer(mock, 1);
                        require(helper, handled != null, "no answer to the handled request");
                        var suggestions = handled.toSuggestions();
                        require(
                                helper,
                                suggestions.getList().stream()
                                        .map(Suggestion::getText)
                                        .toList()
                                        .equals(List.of("+5", "2", "10", "ant", "bee")),
                                "order " + suggestions.getList());
                        require(
                                helper,
                                suggestions.getRange().getStart() == "/erisanswer a ".length()
                                        && suggestions.getRange().getEnd()
                                                == "/erisanswer a b".length(),
                                "range " + suggestions.getRange());
                        require(
                                helper,
                                Component.literal("tip")
                                        .equals(suggestions.getList().get(3).getTooltip()),
                                "tooltip " + suggestions.getList().get(3).getTooltip());
                        require(helper, answer(mock, 2) == null, "an empty answer was sent");
                        require(
                                helper,
                                answer(mock, 3) == null,
                                "a cancelled request was answered");
                        require(helper, answer(mock, 4) != null, "the game did not answer");
                        subscription.close();
                        require(
                                helper,
                                ClientPacketMixinSupport.completions() == null,
                                "the switch stayed on without a subscriber");
                    } finally {
                        subscription.close();
                        bridge.close();
                        remove(helper, mock);
                    }
                    helper.succeed();
                });
    }

    /** A player who left while a request waited for a pool thread is not listed again. */
    // A batch of its own: the Mixin switch is global and this test holds it for some ticks.
    @GameTest(template = "empty", batch = "eris_tab_queue", timeoutTicks = 200)
    public static void aQueuedRequestOfAPlayerWhoLeftListsNobody(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Mock busy = mock(helper);
        Mock leaver = mock(helper);
        UUID gone = leaver.player().getUUID();
        CountDownLatch release = new CountDownLatch(1);
        List<String> seen = new CopyOnWriteArrayList<>();
        Subscription subscription =
                bridge.hooks()
                        .tabComplete()
                        .subscribe(request -> {
                            seen.add(request.buffer());
                            request.handled(true);
                            if (request.buffer().startsWith("/erisbusy")) {
                                try {
                                    release.await(10, TimeUnit.SECONDS);
                                } catch (InterruptedException e) {
                                    Thread.currentThread().interrupt();
                                }
                            }
                        });
        // One per pool thread, so that the next one waits in the queue.
        for (int i = 0; i < 4; i++) {
            request(busy, i, "/erisbusy " + i);
        }
        request(leaver, 9, "/erisleft ");
        remove(helper, leaver);
        bridge.forget(leaver.player());
        boolean waited = !seen.contains("/erisleft ");
        release.countDown();
        helper.runAfterDelay(
                20,
                () -> {
                    try {
                        require(helper, waited, "the request did not wait in the queue");
                        require(helper, seen.contains("/erisleft "), "seen " + seen);
                        require(
                                helper,
                                !bridge.hasPlayerWrapper(gone),
                                "a player who left is listed again");
                    } finally {
                        subscription.close();
                        bridge.close();
                        remove(helper, busy);
                    }
                    helper.succeed();
                });
    }

    /** Paper's {@code selectEntities} ignores the sender's permission to use selectors. */
    @GameTest(template = "empty")
    public static void selectorsWorkForASenderWithoutTheGamePermission(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Mock mock = mock(helper);
        Vec3 at = helper.absoluteVec(new Vec3(1.5, 2, 1.5));
        mock.player().teleportTo(at.x, at.y, at.z);
        var pig = helper.spawnWithNoFreeWill(EntityType.PIG, 1, 2, 1);
        pig.setCustomName(Component.literal("erisselpig"));
        try {
            var sender = bridge.wrap(mock.player());
            require(helper, !mock.player().hasPermissions(2), "the mock is an operator");
            var commands = bridge.commands();
            List<EntityBridge> pigs =
                    commands.selectEntities(
                            (dev.brms.eris.bridge.CommandSenderBridge) sender,
                            "@e[type=pig,name=erisselpig,distance=..8]");
            require(
                    helper,
                    pigs.size() == 1 && pigs.get(0).uuid().equals(pig.getUUID()),
                    "found " + pigs);
            var self =
                    commands.selectEntities(
                            (dev.brms.eris.bridge.CommandSenderBridge) sender, "@s");
            require(
                    helper,
                    self.size() == 1 && self.get(0).uuid().equals(mock.player().getUUID()),
                    "@s " + self);
            refused(
                    helper,
                    commands,
                    (dev.brms.eris.bridge.CommandSenderBridge) sender,
                    "@s extra",
                    "Spurious trailing data in selector: @s extra");
            refused(
                    helper,
                    commands,
                    (dev.brms.eris.bridge.CommandSenderBridge) sender,
                    "@q",
                    "Could not parse selector: @q");
        } finally {
            pig.discard();
            bridge.close();
            remove(helper, mock);
        }
        helper.succeed();
    }

    private static void refused(
            GameTestHelper helper,
            dev.brms.eris.bridge.CommandBridge commands,
            dev.brms.eris.bridge.CommandSenderBridge sender,
            String selector,
            String message) {
        try {
            commands.selectEntities(sender, selector);
        } catch (IllegalArgumentException e) {
            require(helper, message.equals(e.getMessage()), selector + ": " + e.getMessage());
            return;
        }
        throw new GameTestAssertException(selector + " was not refused");
    }
}
