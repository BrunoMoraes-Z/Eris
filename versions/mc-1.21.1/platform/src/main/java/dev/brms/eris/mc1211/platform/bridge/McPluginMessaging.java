// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.PluginChannelChange;
import dev.brms.eris.bridge.PluginMessageIn;
import dev.brms.eris.bridge.PluginMessagingBridge;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.messaging.PluginChannels;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.payload.MinecraftRegisterPayload;

/**
 * The {@link PluginMessagingBridge} of Minecraft 1.21.1 (ADR-037). The mechanism lives in {@link
 * PluginChannels} and the Mixins; this class owns the hook points and the join registration.
 *
 * <p>Join: while some plugin listens on a channel, a joining player is sent one {@code
 * minecraft:register} listing the channels no mod or the game owns, built from NeoForge's own
 * {@code MinecraftRegisterPayload}, as Paper does. With no such channel nothing is sent.
 */
final class McPluginMessaging implements PluginMessagingBridge, PluginChannels.Sink {

    private final ErisGameBridge bridge;
    private final SimpleHookPoint<PluginMessageIn> inbound;
    private final SimpleHookPoint<PluginChannelChange> change;
    private final Consumer<PlayerEvent.PlayerLoggedInEvent> joinListener = this::onJoin;
    private final boolean installed;

    McPluginMessaging(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.inbound = new SimpleHookPoint<>("plugin.message", logger);
        this.change = new SimpleHookPoint<>("plugin.channel", logger);
        this.installed = PluginChannels.install(this);
        if (!installed) {
            logger.log(
                    System.Logger.Level.DEBUG,
                    "This bridge does not serve plugin messaging: another bridge already does");
        }
        NeoForge.EVENT_BUS.addListener(joinListener);
    }

    void close() {
        NeoForge.EVENT_BUS.unregister(joinListener);
        PluginChannels.release(this);
    }

    @Override
    public void updateIncomingChannels(Set<String> channels) {
        if (installed) {
            PluginChannels.updateIncoming(channels);
        }
    }

    @Override
    public boolean isReserved(String channel) {
        return PluginChannels.isReserved(channel);
    }

    @Override
    public HookPoint<PluginMessageIn> inbound() {
        return inbound;
    }

    @Override
    public HookPoint<PluginChannelChange> channelChange() {
        return change;
    }

    @Override
    public void inbound(ServerPlayer player, String channel, byte[] data) {
        if (inbound.hasSubscribers()) {
            inbound.fire(new PluginMessageIn(bridge.wrap(player), channel, data));
        }
    }

    @Override
    public void channelChange(ServerPlayer player, String channel, boolean registered) {
        if (change.hasSubscribers()) {
            change.fire(new PluginChannelChange(bridge.wrap(player), channel, registered));
        }
    }

    private void onJoin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!installed
                || !(event.getEntity() instanceof ServerPlayer player)
                || player.connection == null) {
            return;
        }
        Set<ResourceLocation> channels = PluginChannels.announced();
        if (!channels.isEmpty()) {
            player.connection.send(
                    new ClientboundCustomPayloadPacket(new MinecraftRegisterPayload(channels)));
        }
        // A client that registered channels or sent its brand before there was a player (in
        // CONFIGURATION, as a proxy does) is reported to plugins now.
        PluginChannels.join(player);
    }
}
