// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * What a plugin showed one player instead of the world's truth: a time of day, a weather and a tab
 * list name (ADR-022). The game's own broadcasts overwrite the client every few seconds (time every
 * 20 ticks, weather when it changes), so a player with a custom view is corrected from a per-tick
 * listener, installed on the first such call only: a server whose plugins never use these calls has
 * no listener at all.
 */
final class ClientStates {

    private record Time(long dayTime, boolean fixed, long setAtGameTime) {}

    private final Map<UUID, Time> times = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> weathers = new ConcurrentHashMap<>();
    private final Map<UUID, Component> tabNames = new ConcurrentHashMap<>();
    private boolean installed;

    private final java.util.function.Consumer<PlayerTickEvent.Post> tickListener = this::onTick;
    private final java.util.function.Consumer<PlayerEvent.TabListNameFormat> nameListener =
            this::onName;

    private synchronized void install() {
        if (!installed) {
            NeoForge.EVENT_BUS.addListener(tickListener);
            NeoForge.EVENT_BUS.addListener(nameListener);
            installed = true;
        }
    }

    synchronized void close() {
        if (installed) {
            NeoForge.EVENT_BUS.unregister(tickListener);
            NeoForge.EVENT_BUS.unregister(nameListener);
            installed = false;
        }
        times.clear();
        weathers.clear();
        tabNames.clear();
    }

    void forget(UUID player) {
        times.remove(player);
        weathers.remove(player);
        tabNames.remove(player);
    }

    void setTime(ServerPlayer player, long dayTime, boolean fixed) {
        install();
        times.put(player.getUUID(), new Time(dayTime, fixed, player.level().getGameTime()));
        sendTime(player, times.get(player.getUUID()));
    }

    void resetTime(ServerPlayer player) {
        if (times.remove(player.getUUID()) != null) {
            ServerLevel level = player.serverLevel();
            player.connection.send(
                    new ClientboundSetTimePacket(
                            level.getGameTime(),
                            level.getDayTime(),
                            level.getGameRules()
                                    .getBoolean(
                                            net.minecraft.world.level.GameRules.RULE_DAYLIGHT)));
        }
    }

    void setWeather(ServerPlayer player, boolean raining) {
        install();
        weathers.put(player.getUUID(), raining);
        sendWeather(player, raining);
    }

    void resetWeather(ServerPlayer player) {
        if (weathers.remove(player.getUUID()) != null) {
            ServerLevel level = player.serverLevel();
            sendWeather(player, level.isRaining());
            player.connection.send(
                    new ClientboundGameEventPacket(
                            ClientboundGameEventPacket.RAIN_LEVEL_CHANGE, level.getRainLevel(1)));
            player.connection.send(
                    new ClientboundGameEventPacket(
                            ClientboundGameEventPacket.THUNDER_LEVEL_CHANGE,
                            level.getThunderLevel(1)));
        }
    }

    java.util.Optional<Component> tabName(UUID player) {
        return java.util.Optional.ofNullable(tabNames.get(player));
    }

    void setTabName(ServerPlayer player, Component name) {
        if (name == null) {
            tabNames.remove(player.getUUID());
        } else {
            install();
            tabNames.put(player.getUUID(), name);
        }
        player.refreshTabListName();
    }

    private static void sendTime(ServerPlayer player, Time time) {
        long dayTime =
                time.fixed()
                        ? time.dayTime()
                        : time.dayTime() + (player.level().getGameTime() - time.setAtGameTime());
        player.connection.send(
                new ClientboundSetTimePacket(player.level().getGameTime(), dayTime, !time.fixed()));
    }

    private static void sendWeather(ServerPlayer player, boolean raining) {
        player.connection.send(
                new ClientboundGameEventPacket(
                        raining
                                ? ClientboundGameEventPacket.START_RAINING
                                : ClientboundGameEventPacket.STOP_RAINING,
                        0));
        player.connection.send(
                new ClientboundGameEventPacket(
                        ClientboundGameEventPacket.RAIN_LEVEL_CHANGE, raining ? 1f : 0f));
        player.connection.send(
                new ClientboundGameEventPacket(
                        ClientboundGameEventPacket.THUNDER_LEVEL_CHANGE, 0f));
    }

    private void onTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.connection == null) {
            return;
        }
        Time time = times.get(player.getUUID());
        if (time != null) {
            sendTime(player, time);
        }
        Boolean raining = weathers.get(player.getUUID());
        if (raining != null && player.level().getGameTime() % 20 == 0) {
            sendWeather(player, raining);
        }
    }

    private void onName(PlayerEvent.TabListNameFormat event) {
        Component name = tabNames.get(event.getEntity().getUUID());
        if (name != null) {
            event.setDisplayName(name);
        }
    }
}
