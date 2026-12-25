// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.BossBarBridge;
import dev.brms.eris.bridge.BossBars;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundBossEventPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.bossevents.CustomBossEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerRespawnPositionEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** In-game tests of ADR-053: boss bars over the game's own boss events. */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BossBarGameTests {

    private static final String TITLE = "{\"text\":\"title\",\"color\":\"#123456\"}";

    private BossBarGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static PlayerList players(GameTestHelper helper) {
        return helper.getLevel().getServer().getPlayerList();
    }

    private static GameProfile profile() {
        UUID id = UUID.randomUUID();
        return new GameProfile(id, "eris-bb-" + id.toString().substring(0, 8));
    }

    private static ServerPlayer join(GameTestHelper helper, GameProfile profile) {
        CommonListenerCookie cookie = CommonListenerCookie.createInitial(profile, false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        players(helper).placeNewPlayer(connection, player, cookie);
        player.moveTo(0, 100, 0);
        return player;
    }

    private static void leave(GameTestHelper helper, UUID id) {
        ServerPlayer player = players(helper).getPlayer(id);
        if (player != null) {
            players(helper).remove(player);
        }
    }

    private static ServerPlayer respawn(GameTestHelper helper, ServerPlayer player) {
        return players(helper).respawn(player, false, Entity.RemovalReason.KILLED);
    }

    /** One boss event packet: the operation and what it carries. */
    private record Seen(String operation, UUID bar, String content) {}

    /** The boss event packets sent to a mock player's connection since the last call. */
    private static List<Seen> sent(ServerPlayer player) {
        List<Seen> out = new ArrayList<>();
        EmbeddedChannel channel = (EmbeddedChannel) player.connection.getConnection().channel();
        channel.runPendingTasks();
        channel.flush();
        Object packet;
        while ((packet = channel.readOutbound()) != null) {
            if (packet instanceof ClientboundBundlePacket bundle) {
                for (Packet<?> sub : bundle.subPackets()) {
                    read(sub, out);
                }
            } else {
                read(packet, out);
            }
        }
        return out;
    }

    private static void read(Object packet, List<Seen> out) {
        if (!(packet instanceof ClientboundBossEventPacket boss)) {
            return;
        }
        boss.dispatch(
                new ClientboundBossEventPacket.Handler() {
                    @Override
                    public void add(
                            UUID id,
                            Component name,
                            float progress,
                            BossEvent.BossBarColor color,
                            BossEvent.BossBarOverlay overlay,
                            boolean darken,
                            boolean music,
                            boolean fog) {
                        out.add(
                                new Seen(
                                        "add",
                                        id,
                                        name.getString()
                                                + " "
                                                + progress
                                                + " "
                                                + color
                                                + " "
                                                + overlay
                                                + " "
                                                + darken
                                                + music
                                                + fog));
                    }

                    @Override
                    public void remove(UUID id) {
                        out.add(new Seen("remove", id, ""));
                    }

                    @Override
                    public void updateProgress(UUID id, float progress) {
                        out.add(new Seen("progress", id, "" + progress));
                    }

                    @Override
                    public void updateName(UUID id, Component name) {
                        out.add(new Seen("name", id, name.getString()));
                    }

                    @Override
                    public void updateStyle(
                            UUID id,
                            BossEvent.BossBarColor color,
                            BossEvent.BossBarOverlay overlay) {
                        out.add(new Seen("style", id, color + " " + overlay));
                    }

                    @Override
                    public void updateProperties(
                            UUID id, boolean darken, boolean music, boolean fog) {
                        out.add(new Seen("properties", id, "" + darken + music + fog));
                    }
                });
    }

    /** The operations sent for one bar. */
    private static List<String> operations(ServerPlayer player, BossBarBridge bar) {
        return sent(player).stream()
                .filter(seen -> seen.bar().equals(bar.id()))
                .map(Seen::operation)
                .toList();
    }

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge;
    }

    private static BossBars bars(GameTestHelper helper) {
        return bridge(helper).bossBars();
    }

    private static PlayerBridge wrapped(GameTestHelper helper, ServerPlayer player) {
        return bridge(helper).player(player.getUUID()).orElseThrow();
    }

    private static BossBarBridge plain(GameTestHelper helper) {
        return bars(helper)
                .create(TITLE, BossBarBridge.Color.RED, BossBarBridge.Overlay.PROGRESS, Set.of());
    }

    private static BossBarBridge keyed(GameTestHelper helper, String key) {
        return bars(helper)
                .createKeyed(
                        key,
                        TITLE,
                        BossBarBridge.Color.BLUE,
                        BossBarBridge.Overlay.NOTCHED_6,
                        Set.of(BossBarBridge.Flag.CREATE_WORLD_FOG));
    }

    private static List<UUID> viewers(BossBarBridge bar) {
        return bar.viewers().stream().map(PlayerBridge::uuid).toList();
    }

    /** A temporary keyed bar, forgotten after the body so the test world keeps none. */
    private static void withKeyed(GameTestHelper helper, String key, Consumer<BossBarBridge> body) {
        BossBarBridge bar = keyed(helper, key);
        try {
            body.accept(bar);
        } finally {
            bar.viewers().forEach(bar::removeViewer);
            bars(helper).removeKeyed(key);
        }
    }

    @GameTest(template = "empty")
    public static void aBarIsRemovedFromAPlayerWhoRespawned(GameTestHelper helper) {
        GameProfile profile = profile();
        try {
            ServerPlayer player = join(helper, profile);
            BossBarBridge bar = plain(helper);
            sent(player);
            bar.addViewer(wrapped(helper, player));
            require(helper, operations(player, bar).equals(List.of("add")), "one add");

            ServerPlayer back = respawn(helper, player);
            require(helper, back != player, "the game made a new player object");
            require(helper, viewers(bar).equals(List.of(profile.getId())), "still a viewer");
            sent(back);
            bar.removeViewer(wrapped(helper, back));

            require(helper, operations(back, bar).equals(List.of("remove")), "one remove");
            require(helper, bar.viewers().isEmpty(), "no viewer left");
        } finally {
            leave(helper, profile.getId());
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void addingAViewerAgainAfterRespawnSendsNoSecondAdd(GameTestHelper helper) {
        GameProfile profile = profile();
        try {
            ServerPlayer player = join(helper, profile);
            BossBarBridge bar = plain(helper);
            bar.addViewer(wrapped(helper, player));
            ServerPlayer back = respawn(helper, player);
            sent(back);

            bar.addViewer(wrapped(helper, back));

            require(helper, operations(back, bar).isEmpty(), "no packet");
            require(helper, viewers(bar).equals(List.of(profile.getId())), "one viewer");
        } finally {
            leave(helper, profile.getId());
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aWriteFromInsideTheRespawnKeepsTheViewer(GameTestHelper helper) {
        GameProfile profile = profile();
        try {
            ServerPlayer player = join(helper, profile);
            BossBarBridge bar = plain(helper);
            bar.addViewer(wrapped(helper, player));
            AtomicReference<Integer> seenInside = new AtomicReference<>();
            Consumer<PlayerRespawnPositionEvent> listener =
                    event -> {
                        if (event.getEntity().getUUID().equals(profile.getId())) {
                            bar.setProgress(0.25f);
                            seenInside.set(bar.viewers().size());
                        }
                    };
            NeoForge.EVENT_BUS.addListener(listener);
            ServerPlayer back;
            try {
                back = respawn(helper, player);
            } finally {
                NeoForge.EVENT_BUS.unregister(listener);
            }
            require(helper, Integer.valueOf(1).equals(seenInside.get()), "inside: " + seenInside);
            sent(back);
            bar.setProgress(0.5f);
            require(helper, operations(back, bar).equals(List.of("progress")), "still receives");
        } finally {
            leave(helper, profile.getId());
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aViewerWhoLeftIsDroppedAndCanBeAddedAgain(GameTestHelper helper) {
        GameProfile profile = profile();
        try {
            ServerPlayer player = join(helper, profile);
            BossBarBridge bar = plain(helper);
            bar.addViewer(wrapped(helper, player));
            leave(helper, profile.getId());
            require(helper, bar.viewers().isEmpty(), "gone with the player");

            ServerPlayer again = join(helper, profile);
            require(helper, bar.viewers().isEmpty(), "a new session is not a viewer");
            sent(again);
            bar.addViewer(wrapped(helper, again));

            require(helper, operations(again, bar).equals(List.of("add")), "add on the new one");
            require(helper, viewers(bar).equals(List.of(profile.getId())), "one viewer");
        } finally {
            leave(helper, profile.getId());
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aKeyedBarComesBackWithItsViewer(GameTestHelper helper) {
        GameProfile profile = profile();
        String key = "eris:comes_back";
        try {
            ServerPlayer player = join(helper, profile);
            withKeyed(
                    helper,
                    key,
                    bar -> {
                        bar.addViewer(wrapped(helper, player));
                        ServerPlayer back = respawn(helper, player);
                        sent(back);
                        bar.addViewer(wrapped(helper, back));
                        require(helper, operations(back, bar).isEmpty(), "no second add");
                        leave(helper, profile.getId());
                        // A write while the player is away must not forget the UUID.
                        bar.setProgress(0.75f);

                        ServerPlayer again = join(helper, profile);

                        require(
                                helper,
                                operations(again, bar).equals(List.of("add")),
                                "the game shows it again by itself");
                        require(helper, viewers(bar).equals(List.of(profile.getId())), "viewer");
                        bar.removeViewer(wrapped(helper, again));
                        require(helper, operations(again, bar).equals(List.of("remove")), "remove");
                        leave(helper, profile.getId());
                        ServerPlayer third = join(helper, profile);
                        require(helper, operations(third, bar).isEmpty(), "forgotten");
                    });
        } finally {
            leave(helper, profile.getId());
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void removingAKeyedViewerAfterRespawnForgetsTheUuid(GameTestHelper helper) {
        GameProfile profile = profile();
        try {
            ServerPlayer player = join(helper, profile);
            withKeyed(
                    helper,
                    "eris:forgets",
                    bar -> {
                        bar.addViewer(wrapped(helper, player));
                        ServerPlayer back = respawn(helper, player);
                        sent(back);
                        bar.removeViewer(wrapped(helper, back));
                        require(helper, operations(back, bar).equals(List.of("remove")), "remove");
                        leave(helper, profile.getId());
                        ServerPlayer again = join(helper, profile);
                        require(helper, operations(again, bar).isEmpty(), "not shown again");
                    });
        } finally {
            leave(helper, profile.getId());
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void keyedBarsAreTheOnesOfTheBossbarCommand(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        String mine = "eris:from_plugin";
        String theirs = "eris:from_command";
        try {
            BossBarBridge bar = keyed(helper, mine);
            require(helper, bar.progress() == 0f, "a keyed bar starts empty");
            require(helper, bar.key().equals(java.util.Optional.of(mine)), "key");
            CustomBossEvent event = server.getCustomBossEvents().get(ResourceLocation.parse(mine));
            require(helper, event != null && event.getId().equals(bar.id()), "in the game list");
            server.getCommands()
                    .performPrefixedCommand(
                            server.createCommandSourceStack().withSuppressedOutput(),
                            "bossbar set " + mine + " value 50");
            require(helper, bar.progress() == 0.5f, "/bossbar writes it: " + bar.progress());

            server.getCommands()
                    .performPrefixedCommand(
                            server.createCommandSourceStack().withSuppressedOutput(),
                            "bossbar add " + theirs + " {\"text\":\"by command\"}");
            BossBarBridge found = bars(helper).keyed(theirs).orElseThrow();
            require(helper, found.titleJson().contains("by command"), found.titleJson());
            require(helper, found.equals(bars(helper).keyed(theirs).orElseThrow()), "equal");
            require(helper, bars(helper).keyed().contains(found), "listed");
            require(helper, bars(helper).keyed().contains(bar), "mine listed");

            require(helper, bars(helper).removeKeyed(theirs), "removed");
            require(helper, !bars(helper).removeKeyed(theirs), "only once");
            require(helper, bars(helper).keyed(theirs).isEmpty(), "gone");
            boolean refused = false;
            try {
                bars(helper).keyed("Not A Key");
            } catch (IllegalArgumentException expected) {
                refused = true;
            }
            require(helper, refused, "an invalid key is refused");
        } finally {
            bars(helper).removeKeyed(mine);
            bars(helper).removeKeyed(theirs);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void eachChangeSendsOnePacketAndNothingWhileHidden(GameTestHelper helper) {
        GameProfile profile = profile();
        try {
            ServerPlayer player = join(helper, profile);
            BossBarBridge bar = plain(helper);
            require(helper, bar.progress() == 1f, "an unkeyed bar starts full");
            require(helper, bar.key().isEmpty(), "no key");
            require(helper, bar.titleJson().contains("#123456"), bar.titleJson());
            bar.addViewer(wrapped(helper, player));
            sent(player);
            List<Runnable> changes =
                    List.of(
                            () -> bar.setTitleJson("{\"text\":\"other\"}"),
                            () -> bar.setColor(BossBarBridge.Color.WHITE),
                            () -> bar.setOverlay(BossBarBridge.Overlay.NOTCHED_20),
                            () -> bar.setProgress(0.5f),
                            () -> bar.setFlag(BossBarBridge.Flag.DARKEN_SCREEN, true),
                            () -> bar.setFlag(BossBarBridge.Flag.PLAY_BOSS_MUSIC, true));
            List<String> expected =
                    List.of("name", "style", "style", "progress", "properties", "properties");
            for (int i = 0; i < changes.size(); i++) {
                changes.get(i).run();
                List<String> got = operations(player, bar);
                require(helper, got.equals(List.of(expected.get(i))), expected.get(i) + " " + got);
                changes.get(i).run();
                require(helper, operations(player, bar).isEmpty(), "no change, no packet");
            }
            require(helper, bar.color() == BossBarBridge.Color.WHITE, "color read");
            require(helper, bar.overlay() == BossBarBridge.Overlay.NOTCHED_20, "overlay read");
            require(helper, bar.hasFlag(BossBarBridge.Flag.PLAY_BOSS_MUSIC), "flag read");
            require(helper, !bar.hasFlag(BossBarBridge.Flag.CREATE_WORLD_FOG), "flag unset");

            bar.setVisible(false);
            require(helper, operations(player, bar).equals(List.of("remove")), "hidden");
            require(helper, !bar.visible(), "read hidden");
            bar.setProgress(0.1f);
            bar.setTitleJson("{\"text\":\"hidden\"}");
            require(helper, operations(player, bar).isEmpty(), "nothing while hidden");
            require(helper, viewers(bar).equals(List.of(profile.getId())), "stays a viewer");
            bar.setVisible(true);
            require(helper, operations(player, bar).equals(List.of("add")), "shown again");
        } finally {
            leave(helper, profile.getId());
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void offTheServerThreadCreateWorksAndWritesThrow(GameTestHelper helper) {
        GameProfile profile = profile();
        try {
            ServerPlayer player = join(helper, profile);
            PlayerBridge view = wrapped(helper, player);
            BossBars bars = bars(helper);
            AtomicReference<BossBarBridge> made = new AtomicReference<>();
            List<Throwable> refused = new ArrayList<>();
            AtomicReference<Throwable> broken = new AtomicReference<>();
            Thread thread =
                    new Thread(
                            () -> {
                                try {
                                    BossBarBridge bar =
                                            bars.create(
                                                    TITLE,
                                                    BossBarBridge.Color.GREEN,
                                                    BossBarBridge.Overlay.NOTCHED_10,
                                                    Set.of(BossBarBridge.Flag.DARKEN_SCREEN));
                                    made.set(bar);
                                    bar.viewers();
                                    bars.keyed();
                                    for (Runnable write :
                                            List.<Runnable>of(
                                                    () -> bar.setProgress(0.5f),
                                                    () -> bar.setTitleJson(TITLE),
                                                    () -> bar.setColor(BossBarBridge.Color.RED),
                                                    () -> bar.setVisible(false),
                                                    () -> bar.addViewer(view),
                                                    () -> bar.removeViewer(view),
                                                    () ->
                                                            bars.createKeyed(
                                                                    "eris:off",
                                                                    TITLE,
                                                                    BossBarBridge.Color.RED,
                                                                    BossBarBridge.Overlay.PROGRESS,
                                                                    Set.of()),
                                                    () -> bars.removeKeyed("eris:off"))) {
                                        try {
                                            write.run();
                                        } catch (IllegalStateException expected) {
                                            refused.add(expected);
                                        }
                                    }
                                } catch (Throwable t) {
                                    broken.set(t);
                                }
                            },
                            "eris-bb-offthread");
            thread.start();
            thread.join(10_000);
            require(helper, broken.get() == null, "broke: " + broken.get());
            require(helper, made.get() != null, "made off the server thread");
            require(helper, refused.size() == 8, "refused: " + refused);
            require(helper, made.get().hasFlag(BossBarBridge.Flag.DARKEN_SCREEN), "flag");
            require(helper, bars.keyed("eris:off").isEmpty(), "no keyed bar was made");
        } catch (InterruptedException e) {
            helper.fail("interrupted");
        } finally {
            leave(helper, profile.getId());
        }
        helper.succeed();
    }
}
