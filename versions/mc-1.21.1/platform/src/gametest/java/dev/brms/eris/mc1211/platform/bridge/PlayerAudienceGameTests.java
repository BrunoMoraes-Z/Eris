// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.network.protocol.game.ClientboundSoundEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundStopSoundPacket;
import net.minecraft.network.protocol.game.ClientboundTabListPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.PlayLevelSoundEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.registries.RegisterEvent;

/** In-game tests of ADR-056: action bar, titles, tab list texts and sounds. */
@EventBusSubscriber(modid = ErisPlatform.MOD_ID)
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PlayerAudienceGameTests {

    /** A sound a mod registered. */
    private static final ResourceLocation MOD_SOUND =
            ResourceLocation.fromNamespaceAndPath("erismod", "chirp");

    private static final String PACK_SOUND = "somepack:not.registered";

    private static final String TEXT =
            "{\"translate\":\"item.minecraft.apple\",\"color\":\"#123456\","
                    + "\"hoverEvent\":{\"action\":\"show_text\",\"contents\":\"tip\"}}";

    private PlayerAudienceGameTests() {}

    @SubscribeEvent
    public static void onRegisterSounds(RegisterEvent event) {
        event.register(
                Registries.SOUND_EVENT,
                helper ->
                        helper.register(MOD_SOUND, SoundEvent.createVariableRangeEvent(MOD_SOUND)));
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

    private static ServerPlayer join(GameTestHelper helper, double dx) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-au-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        BlockPos origin = helper.absolutePos(new BlockPos(1, 2, 1));
        player.moveTo(origin.getX() + dx, origin.getY(), origin.getZ());
        return player;
    }

    private static void leave(GameTestHelper helper, ServerPlayer player) {
        var list = helper.getLevel().getServer().getPlayerList();
        if (list.getPlayer(player.getUUID()) != null) {
            list.remove(player);
        }
    }

    private static PlayerBridge wrapped(GameTestHelper helper, ServerPlayer player) {
        return bridge(helper).player(player.getUUID()).orElseThrow();
    }

    private static LocationRecord at(ServerPlayer player) {
        return new LocationRecord(
                "minecraft:overworld", player.getX(), player.getY(), player.getZ(), 0, 0);
    }

    /** The packets of one type a mock player's connection was sent since the last call. */
    private static List<Packet<?>> sent(ServerPlayer player) {
        List<Packet<?>> out = new ArrayList<>();
        EmbeddedChannel channel = (EmbeddedChannel) player.connection.getConnection().channel();
        channel.runPendingTasks();
        channel.flush();
        Object packet;
        while ((packet = channel.readOutbound()) != null) {
            if (packet instanceof ClientboundBundlePacket bundle) {
                bundle.subPackets().forEach(out::add);
            } else if (packet instanceof Packet<?> p
                    && !(p instanceof ClientboundCustomPayloadPacket)) {
                out.add(p);
            }
        }
        return out;
    }

    private static <T> List<T> only(List<Packet<?>> packets, Class<T> type) {
        return packets.stream().filter(type::isInstance).map(type::cast).toList();
    }

    private static <T> List<T> sent(ServerPlayer player, Class<T> type) {
        return only(sent(player), type);
    }

    @GameTest(template = "empty")
    public static void textsReachTheClientAsComponents(GameTestHelper helper) {
        ServerPlayer player = join(helper, 0);
        try {
            PlayerBridge bridge = wrapped(helper, player);
            Component expected =
                    Component.Serializer.fromJson(TEXT, helper.getLevel().registryAccess());
            sent(player);

            bridge.sendActionBar(TEXT);
            bridge.setTitleTimes(1, 2, -1);
            bridge.sendSubtitleComponent(TEXT);
            bridge.sendTitleComponent("{\"text\":\"\"}");
            bridge.setTabListComponents(TEXT, null);
            List<Packet<?>> got = sent(player);

            var bar = only(got, ClientboundSetActionBarTextPacket.class);
            require(helper, bar.size() == 1 && bar.get(0).text().equals(expected), "bar " + bar);
            var times = only(got, ClientboundSetTitlesAnimationPacket.class);
            require(
                    helper,
                    times.size() == 1
                            && times.get(0).getFadeIn() == 1
                            && times.get(0).getStay() == 2
                            && times.get(0).getFadeOut() == -1,
                    "times " + times);
            var subtitle = only(got, ClientboundSetSubtitleTextPacket.class);
            require(helper, subtitle.get(0).text().equals(expected), "subtitle " + subtitle);
            var title = only(got, ClientboundSetTitleTextPacket.class);
            require(helper, title.get(0).text().getString().isEmpty(), "empty title " + title);
            var tab = only(got, ClientboundTabListPacket.class);
            require(
                    helper,
                    tab.size() == 1
                            && tab.get(0).header().equals(expected)
                            && tab.get(0).footer().getString().isEmpty(),
                    "tab " + tab);
            require(helper, player.getTabListHeader().equals(expected), "header mods read");
            require(helper, player.getTabListFooter().getString().isEmpty(), "footer mods read");

            bridge.setTabListComponents(null, null);
            require(helper, player.getTabListHeader().getString().isEmpty(), "header cleared");

            leave(helper, player);
            sent(player);
            bridge.sendActionBar(TEXT);
            bridge.setTitleTimes(1, 2, 3);
            bridge.sendTitleComponent(TEXT);
            bridge.sendSubtitleComponent(TEXT);
            bridge.setTabListComponents(TEXT, TEXT);
            bridge.playSound(at(player), PACK_SOUND, "MASTER", 1f, 1f, 1L);
            require(helper, sent(player).isEmpty(), "nothing after the player left");
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void tabTextsWithoutAConnectionAreNeitherStoredNorThrown(GameTestHelper helper) {
        ServerPlayer player = join(helper, 0);
        try {
            PlayerBridge bridge = wrapped(helper, player);
            var connection = player.connection;
            sent(player);
            // As during PlayerLoginEvent (ADR-056).
            player.connection = null;
            try {
                bridge.setTabListComponents(TEXT, TEXT);
            } finally {
                player.connection = connection;
            }
            require(helper, player.getTabListHeader().getString().isEmpty(), "nothing stored");
            bridge.setTabListComponents(TEXT, TEXT);
            require(
                    helper,
                    only(sent(player), ClientboundTabListPacket.class).size() == 1,
                    "the same texts are sent once there is a connection");
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void playerSoundsReachOnlyThatPlayer(GameTestHelper helper) {
        ServerPlayer player = join(helper, 0);
        ServerPlayer other = join(helper, 1);
        ArmorStand stand = new ArmorStand(EntityType.ARMOR_STAND, helper.getLevel());
        stand.moveTo(player.getX(), player.getY(), player.getZ());
        helper.getLevel().addFreshEntity(stand);
        try {
            PlayerBridge bridge = wrapped(helper, player);
            sent(player);
            sent(other);

            bridge.playSound(at(player), MOD_SOUND.toString(), "PLAYERS", 2f, 0.5f, 42L);
            bridge.playSound(at(player), PACK_SOUND, "MASTER", 1f, 1f, 43L);
            bridge.playSound(at(player), "Not A Key", "MASTER", 1f, 1f, 44L);
            var placed = sent(player, ClientboundSoundPacket.class);
            require(helper, placed.size() == 2, "sounds " + placed);
            require(
                    helper,
                    placed.get(0).getSound().unwrapKey().isPresent()
                            && placed.get(0).getSound().value().getLocation().equals(MOD_SOUND)
                            && placed.get(0).getSeed() == 42L
                            && placed.get(0).getSource() == SoundSource.PLAYERS
                            && placed.get(0).getVolume() == 2f
                            && placed.get(0).getPitch() == 0.5f,
                    "registered sound");
            require(
                    helper,
                    placed.get(1).getSound().unwrapKey().isEmpty()
                            && placed.get(1)
                                    .getSound()
                                    .value()
                                    .getLocation()
                                    .toString()
                                    .equals(PACK_SOUND)
                            && placed.get(1).getSeed() == 43L,
                    "pack sound");

            bridge.playSound(
                    bridge(helper).entity(stand), MOD_SOUND.toString(), "MASTER", 1f, 1f, 7L);
            var following = sent(player, ClientboundSoundEntityPacket.class);
            require(
                    helper,
                    following.size() == 1
                            && following.get(0).getId() == stand.getId()
                            && following.get(0).getSeed() == 7L,
                    "entity sound " + following);

            bridge.stopSound("Not A Key", null);
            require(helper, sent(player).isEmpty(), "a bad key stops nothing");
            bridge.stopSound(null, "PLAYERS");
            var stopped = sent(player, ClientboundStopSoundPacket.class);
            require(
                    helper,
                    stopped.size() == 1
                            && stopped.get(0).getName() == null
                            && stopped.get(0).getSource() == SoundSource.PLAYERS,
                    "stop " + stopped);

            var gone = bridge(helper).entity(stand);
            stand.discard();
            bridge.playSound(gone, MOD_SOUND.toString(), "MASTER", 1f, 1f, 8L);
            require(
                    helper,
                    sent(player, ClientboundSoundEntityPacket.class).isEmpty(),
                    "entity gone");
            require(
                    helper,
                    sent(other, ClientboundSoundPacket.class).isEmpty(),
                    "nobody else hears it");
        } finally {
            stand.discard();
            leave(helper, player);
            leave(helper, other);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void worldSoundsReachThePlayersInRange(GameTestHelper helper) {
        ServerPlayer near = join(helper, 0);
        ServerPlayer far = join(helper, 200);
        ArmorStand stand = new ArmorStand(EntityType.ARMOR_STAND, helper.getLevel());
        stand.moveTo(near.getX(), near.getY(), near.getZ());
        helper.getLevel().addFreshEntity(stand);
        try {
            WorldBridge world = bridge(helper).worlds().byKey("minecraft:overworld").orElseThrow();
            sent(near);
            sent(far);

            world.playSound(at(near), PACK_SOUND, "BLOCKS", 1f, 1f, 11L);
            var placed = sent(near, ClientboundSoundPacket.class);
            require(
                    helper,
                    placed.size() == 1 && placed.get(0).getSeed() == 11L,
                    "in range " + placed);
            require(helper, sent(far, ClientboundSoundPacket.class).isEmpty(), "out of range");

            world.playSound(
                    bridge(helper).entity(stand), MOD_SOUND.toString(), "BLOCKS", 1f, 1f, 12L);
            var following = sent(near, ClientboundSoundEntityPacket.class);
            require(
                    helper,
                    following.size() == 1 && following.get(0).getSeed() == 12L,
                    "entity in range " + following);
            require(
                    helper,
                    sent(far, ClientboundSoundEntityPacket.class).isEmpty(),
                    "entity out of range");
        } finally {
            stand.discard();
            leave(helper, near);
            leave(helper, far);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aModCanCancelAWorldSound(GameTestHelper helper) {
        ServerPlayer player = join(helper, 0);
        ArmorStand stand = new ArmorStand(EntityType.ARMOR_STAND, helper.getLevel());
        stand.moveTo(player.getX(), player.getY(), player.getZ());
        helper.getLevel().addFreshEntity(stand);
        List<String> seen = new ArrayList<>();
        Consumer<PlayLevelSoundEvent> veto =
                event -> {
                    if (event.getSound() != null
                            && event.getSound().value().getLocation().equals(MOD_SOUND)) {
                        seen.add(event.getClass().getSimpleName());
                        event.setCanceled(true);
                    }
                };
        NeoForge.EVENT_BUS.addListener(veto);
        try {
            WorldBridge world = bridge(helper).worlds().byKey("minecraft:overworld").orElseThrow();
            sent(player);
            world.playSound(at(player), MOD_SOUND.toString(), "MASTER", 1f, 1f, 1L);
            world.playSound(
                    bridge(helper).entity(stand), MOD_SOUND.toString(), "MASTER", 1f, 1f, 2L);
            require(helper, seen.equals(List.of("AtPosition", "AtEntity")), "events " + seen);
            List<Packet<?>> got = sent(player);
            require(
                    helper,
                    only(got, ClientboundSoundPacket.class).isEmpty()
                            && only(got, ClientboundSoundEntityPacket.class).isEmpty(),
                    "cancelled " + got);
        } finally {
            NeoForge.EVENT_BUS.unregister(veto);
            stand.discard();
            leave(helper, player);
        }
        helper.succeed();
    }
}
