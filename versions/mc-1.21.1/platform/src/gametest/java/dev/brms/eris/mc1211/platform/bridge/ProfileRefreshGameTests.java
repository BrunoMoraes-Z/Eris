// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.EffectInfo;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.ProfileProperty;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundInitializeBorderPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerAbilitiesPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ClientboundSetExperiencePacket;
import net.minecraft.network.protocol.game.ClientboundUpdateMobEffectPacket;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The live profile write of {@code Player#setPlayerProfile} (ADR-035): the profile object is
 * replaced, viewers see the tab remove then add and the tracker unpair then pair, the player gets
 * Paper's {@code refreshPlayer} sequence with keep byte 3, no respawn, clone or dimension event
 * fires, a hidden viewer receives nothing, a call before the join listed the player only replaces
 * the field, and an off-thread call throws.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ProfileRefreshGameTests {

    private static final List<ProfileProperty> TEXTURES =
            List.of(new ProfileProperty("textures", "new-skin-value", Optional.of("new-sig")));

    private ProfileRefreshGameTests() {}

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

    private static ServerPlayer newPlayer(GameTestHelper helper, UUID id, boolean join) {
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-p-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        if (join) {
            Connection connection = new Connection(PacketFlow.SERVERBOUND);
            new EmbeddedChannel(connection);
            helper.getLevel()
                    .getServer()
                    .getPlayerList()
                    .placeNewPlayer(connection, player, cookie);
            player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        }
        return player;
    }

    private static void removePlayer(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    /** What a mock player's connection was sent since the last call, bundles unwrapped. */
    private static List<Packet<?>> sent(ServerPlayer player) {
        List<Packet<?>> out = new ArrayList<>();
        EmbeddedChannel channel = (EmbeddedChannel) player.connection.getConnection().channel();
        channel.runPendingTasks();
        channel.flush();
        Object packet;
        while ((packet = channel.readOutbound()) != null) {
            if (packet instanceof ClientboundBundlePacket b) {
                b.subPackets().forEach(out::add);
            } else if (packet instanceof Packet<?> p) {
                out.add(p);
            }
        }
        return out;
    }

    private static int indexOf(List<Packet<?>> packets, Class<?> type, int from) {
        for (int i = from; i < packets.size(); i++) {
            if (type.isInstance(packets.get(i))) {
                return i;
            }
        }
        return -1;
    }

    private static String names(List<Packet<?>> packets) {
        return packets.stream().map(p -> p.getClass().getSimpleName()).toList().toString();
    }

    private static void pair(ServerPlayer viewer, ServerPlayer target, GameTestHelper helper) {
        viewer.setChunkTrackingView(ChunkTrackingView.of(viewer.chunkPosition(), 4));
        target.setChunkTrackingView(ChunkTrackingView.of(target.chunkPosition(), 4));
        helper.getLevel()
                .getChunkSource()
                .chunkMap
                .entityMap
                .get(target.getId())
                .updatePlayer(viewer);
    }

    @GameTest(template = "empty", timeoutTicks = 400)
    public static void aProfileWriteRefreshesViewersAndThePlayerInPaperOrder(
            GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer viewer = newPlayer(helper, UUID.randomUUID(), true);
        ServerPlayer hiddenViewer = newPlayer(helper, UUID.randomUUID(), true);
        ServerPlayer target = newPlayer(helper, UUID.randomUUID(), true);
        // Let the game send the chunks first: only then does it pair entities.
        helper.runAfterDelay(60, () -> refreshBody(helper, bridge, viewer, hiddenViewer, target));
    }

    private static void refreshBody(
            GameTestHelper helper,
            ErisGameBridge bridge,
            ServerPlayer viewer,
            ServerPlayer hiddenViewer,
            ServerPlayer target) {
        List<String> trackingEvents = new ArrayList<>();
        AtomicReference<Integer> modEvents = new AtomicReference<>(0);
        Consumer<PlayerEvent.StopTracking> stop =
                e -> {
                    if (e.getTarget() == target) {
                        trackingEvents.add("stop");
                    }
                };
        Consumer<PlayerEvent.StartTracking> start =
                e -> {
                    if (e.getTarget() == target) {
                        trackingEvents.add("start");
                    }
                };
        Consumer<PlayerEvent.Clone> clone = e -> modEvents.updateAndGet(n -> n + 1);
        Consumer<PlayerEvent.PlayerRespawnEvent> respawn = e -> modEvents.updateAndGet(n -> n + 1);
        Consumer<PlayerEvent.PlayerChangedDimensionEvent> dimension =
                e -> modEvents.updateAndGet(n -> n + 1);
        // A plugin that vetoes every teleport must not see the refresh's position packet.
        List<dev.brms.eris.bridge.EntityTeleport> teleports =
                new java.util.concurrent.CopyOnWriteArrayList<>();
        dev.brms.eris.bridge.Subscription teleportHook =
                bridge.entityHooks()
                        .teleport()
                        .subscribe(e -> {
                            teleports.add(e);
                            e.cancelled(true);
                        });
        NeoForge.EVENT_BUS.addListener(stop);
        NeoForge.EVENT_BUS.addListener(start);
        NeoForge.EVENT_BUS.addListener(clone);
        NeoForge.EVENT_BUS.addListener(respawn);
        NeoForge.EVENT_BUS.addListener(dimension);
        try {
            PlayerBridge targetBridge = bridge.wrap(target);
            PlayerBridge hiddenBridge = bridge.wrap(hiddenViewer);
            pair(viewer, target, helper);
            hiddenBridge.setCanSee(targetBridge, false);
            targetBridge.addEffect(new EffectInfo("minecraft:speed", 200, 1, false, true, true));
            sent(viewer);
            sent(hiddenViewer);
            sent(target);
            trackingEvents.clear();

            GameProfile before = target.getGameProfile();
            targetBridge.setProfileProperties(TEXTURES);
            GameProfile after = target.getGameProfile();

            // The profile object is replaced, identity kept, the old map untouched.
            require(helper, after != before, "the GameProfile object is replaced");
            require(
                    helper,
                    after.getId().equals(before.getId())
                            && after.getName().equals(before.getName()),
                    "name and UUID are kept");
            require(
                    helper,
                    after.getProperties().get("textures").stream()
                            .anyMatch(p ->
                                    p.value().equals("new-skin-value")
                                            && "new-sig".equals(p.signature())),
                    "the new profile carries the textures");
            require(
                    helper,
                    before.getProperties().isEmpty(),
                    "the old property map is not mutated: " + before.getProperties());

            // A viewer: tab remove, then add with the new textures, then the entity pair.
            List<Packet<?>> seen = sent(viewer);
            int remove = indexOf(seen, ClientboundPlayerInfoRemovePacket.class, 0);
            int add = indexOf(seen, ClientboundPlayerInfoUpdatePacket.class, 0);
            int entity = indexOf(seen, ClientboundAddEntityPacket.class, 0);
            require(
                    helper,
                    remove >= 0 && add > remove && entity > add,
                    "viewer order remove < add < entity: " + names(seen));
            require(
                    helper,
                    ((ClientboundPlayerInfoRemovePacket) seen.get(remove))
                            .profileIds()
                            .contains(target.getUUID()),
                    "the tab remove names the target");
            var entries = ((ClientboundPlayerInfoUpdatePacket) seen.get(add)).newEntries();
            require(
                    helper,
                    entries.size() == 1
                            && entries.get(0).profile().getProperties().containsKey("textures"),
                    "the tab add carries the new textures: " + entries);
            require(
                    helper,
                    trackingEvents.equals(List.of("stop", "start")),
                    "StopTracking then StartTracking: " + trackingEvents);

            // A viewer that hides the target receives nothing.
            List<Packet<?>> hidden = sent(hiddenViewer);
            require(
                    helper,
                    indexOf(hidden, ClientboundPlayerInfoRemovePacket.class, 0) < 0
                            && indexOf(hidden, ClientboundPlayerInfoUpdatePacket.class, 0) < 0
                            && indexOf(hidden, ClientboundAddEntityPacket.class, 0) < 0,
                    "a hidden viewer gets nothing: " + names(hidden));

            // The player itself: Paper's refreshPlayer order, keep byte 3.
            List<Packet<?>> self = sent(target);
            int respawnAt = indexOf(self, ClientboundRespawnPacket.class, 0);
            require(helper, respawnAt >= 0, "self respawn packet: " + names(self));
            require(
                    helper,
                    ((ClientboundRespawnPacket) self.get(respawnAt)).dataToKeep() == 3,
                    "keep byte is 3");
            int[] at = new int[8];
            Class<?>[] order = {
                ClientboundPlayerAbilitiesPacket.class,
                ClientboundPlayerPositionPacket.class,
                ClientboundEntityEventPacket.class,
                ClientboundInitializeBorderPacket.class,
                ClientboundContainerSetContentPacket.class,
                ClientboundSetCarriedItemPacket.class,
                ClientboundSetExperiencePacket.class,
                ClientboundUpdateMobEffectPacket.class
            };
            int from = respawnAt;
            for (int i = 0; i < order.length; i++) {
                at[i] = indexOf(self, order[i], from + 1);
                require(
                        helper,
                        at[i] > from,
                        order[i].getSimpleName() + " follows in order: " + names(self));
                from = at[i];
            }
            long effects =
                    self.stream()
                            .filter(p -> p instanceof ClientboundUpdateMobEffectPacket)
                            .count();
            require(helper, effects == 1, "one effect packet per effect: " + effects);
            require(
                    helper,
                    self.get(self.size() - 1) instanceof ClientboundUpdateMobEffectPacket,
                    "the effect packet is last: " + names(self));

            require(
                    helper,
                    modEvents.get() == 0,
                    "no Clone, respawn or dimension event fires: " + modEvents.get());
            require(
                    helper,
                    teleports.isEmpty(),
                    "the refresh teleport fires no plugin teleport: " + teleports);
            require(helper, MixinAudit.isApplied("PlayerAccess"), "PlayerAccess was applied");
        } finally {
            teleportHook.close();
            NeoForge.EVENT_BUS.unregister(stop);
            NeoForge.EVENT_BUS.unregister(start);
            NeoForge.EVENT_BUS.unregister(clone);
            NeoForge.EVENT_BUS.unregister(respawn);
            NeoForge.EVENT_BUS.unregister(dimension);
            removePlayer(helper, target);
            removePlayer(helper, hiddenViewer);
            removePlayer(helper, viewer);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aCallBeforeTheJoinListedThePlayerOnlyReplacesTheField(
            GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer viewer = newPlayer(helper, UUID.randomUUID(), true);
        ServerPlayer early = newPlayer(helper, UUID.randomUUID(), false);
        try {
            sent(viewer);
            GameProfile before = early.getGameProfile();
            bridge.wrap(early).setProfileProperties(TEXTURES);
            require(helper, early.getGameProfile() != before, "the field is replaced");
            require(
                    helper,
                    early.getGameProfile().getProperties().containsKey("textures"),
                    "the new properties are in place");
            List<Packet<?>> seen = sent(viewer);
            require(helper, seen.isEmpty(), "nothing is sent before listing: " + names(seen));
        } finally {
            removePlayer(helper, viewer);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 200)
    public static void aProfileWriteOffTheServerThreadThrows(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = newPlayer(helper, UUID.randomUUID(), true);
        PlayerBridge wrapped = bridge.wrap(player);
        AtomicReference<Throwable> thrown = new AtomicReference<>();
        Thread thread =
                new Thread(
                        () -> {
                            try {
                                wrapped.setProfileProperties(TEXTURES);
                            } catch (Throwable t) {
                                thrown.set(t);
                            }
                        },
                        "eris-profile-off-thread");
        try {
            thread.start();
            thread.join(10_000);
            require(
                    helper,
                    thrown.get() instanceof IllegalStateException,
                    "off-thread call throws IllegalStateException: " + thrown.get());
            require(
                    helper,
                    player.getGameProfile().getProperties().isEmpty(),
                    "the profile was not touched");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            helper.fail("interrupted");
        } finally {
            removePlayer(helper, player);
        }
        helper.succeed();
    }
}
