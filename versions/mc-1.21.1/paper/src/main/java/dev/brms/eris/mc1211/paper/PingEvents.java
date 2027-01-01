// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.event.server.PaperServerListPingEvent;
import com.destroystokyo.paper.network.StatusClient;
import dev.brms.eris.bridge.ServerPing;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.util.CachedServerIcon;

/**
 * {@code PaperServerListPingEvent} and, through its handler list, {@code ServerListPingEvent}
 * (ADR-069 section 4). Called on a platform thread, never the server thread.
 */
final class PingEvents {

    private final ErisPluginManager manager;

    PingEvents(ErisPluginManager manager) {
        this.manager = manager;
    }

    void onPing(ServerPing ping) {
        if (!manager.hasListeners(PaperServerListPingEvent.class)) {
            return;
        }
        Event event = new Event(ping);
        manager.callEvent(event);
        event.apply(ping);
    }

    /** Paper's {@code prepareVirtualHost}: the host without forwarded data and the final dot. */
    static InetSocketAddress virtualHost(String hostname, int port) {
        if (hostname.isEmpty() && port == 0) {
            return null;
        }
        int end = hostname.indexOf('\0');
        if (end < 0) {
            end = hostname.length();
        }
        if (end > 0 && hostname.charAt(end - 1) == '.') {
            end--;
        }
        return InetSocketAddress.createUnresolved(hostname.substring(0, end), port);
    }

    /**
     * The game's message as the component Paper starts with: the game keeps legacy codes as text
     * inside one plain component, Paper reads them as styles.
     */
    private static Component gameMotd(String json) {
        Component component;
        try {
            component = GsonComponentSerializer.gson().deserialize(json);
        } catch (RuntimeException unreadable) {
            // A component of a mod that Adventure has no form for; written back only on change.
            return Component.empty();
        }
        if (component instanceof TextComponent text
                && text.children().isEmpty()
                && text.style().isEmpty()
                && text.content().indexOf('\u00a7') >= 0) {
            return LegacyComponentSerializer.legacySection().deserialize(text.content());
        }
        return component;
    }

    private record Client(InetSocketAddress address, int protocol, InetSocketAddress virtualHost)
            implements StatusClient {
        @Override
        public InetSocketAddress getAddress() {
            return address;
        }

        @Override
        public int getProtocolVersion() {
            return protocol;
        }

        @Override
        public InetSocketAddress getVirtualHost() {
            return virtualHost;
        }
    }

    private static Client client(ServerPing ping) {
        InetSocketAddress address = ping.address();
        return new Client(
                address != null
                        ? address
                        : new InetSocketAddress(InetAddress.getLoopbackAddress(), 0),
                ping.clientProtocol(),
                virtualHost(ping.hostname(), ping.port()));
    }

    private static final class Event extends PaperServerListPingEvent {
        private final Component startMotd;
        private final CachedServerIcon startIcon;
        private boolean countSet;

        Event(ServerPing ping) {
            super(
                    client(ping),
                    gameMotd(ping.motdJson()),
                    Math.max(0, ping.online()),
                    ping.max(),
                    ping.versionName(),
                    ping.protocol(),
                    new ErisServerIcon(ping.iconPng()));
            startMotd = motd();
            startIcon = getServerIcon();
            setHidePlayers(ping.hidePlayers());
            for (ServerPing.Listed listed : ping.sample()) {
                getListedPlayers().add(new ListedPlayerInfo(listed.name(), listed.uuid()));
            }
        }

        /**
         * The iterator may remove a player the game's older count never had: the count does not go
         * below 0, and never reads as the -1 of hidden players.
         */
        @Override
        public int getNumPlayers() {
            int count = super.getNumPlayers();
            return countSet || shouldHidePlayers() ? count : Math.max(0, count);
        }

        @Override
        public void setNumPlayers(int numPlayers) {
            // While hidden the getter answers -1, which is not the value to compare with.
            countSet |= shouldHidePlayers() || numPlayers != getNumPlayers();
            super.setNumPlayers(numPlayers);
        }

        void apply(ServerPing ping) {
            ping.cancelled(isCancelled());
            if (isCancelled()) {
                return;
            }
            ping.hidePlayers(shouldHidePlayers());
            // Hidden counts answer -1 and are never written back.
            if (!shouldHidePlayers()) {
                ping.online(getNumPlayers());
                ping.max(getMaxPlayers());
                List<ServerPing.Listed> sample = new ArrayList<>();
                for (ListedPlayerInfo listed : getListedPlayers()) {
                    if (listed.id() != null && listed.name() != null) {
                        sample.add(new ServerPing.Listed(listed.id(), listed.name()));
                    }
                }
                ping.sample(sample);
            }
            ping.versionName(getVersion());
            ping.protocol(getProtocolVersion());
            // Written only when changed: a round trip through JSON can change the text.
            Component motd = motd();
            if (motd != null && !motd.equals(startMotd)) {
                ping.motdJson(GsonComponentSerializer.gson().serialize(motd));
            }
            CachedServerIcon icon = getServerIcon();
            if (icon != startIcon) {
                if (icon == null) {
                    ping.iconPng(null);
                } else if (icon instanceof ErisServerIcon own) {
                    ping.iconPng(own.png());
                }
            }
        }
    }
}
