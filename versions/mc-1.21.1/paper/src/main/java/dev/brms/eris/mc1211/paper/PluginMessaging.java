// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.util.HashSet;
import java.util.Set;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.messaging.PluginMessageListener;
import org.bukkit.plugin.messaging.PluginMessageListenerRegistration;
import org.bukkit.plugin.messaging.StandardMessenger;

/**
 * Plugin messaging in the binding (ADR-037): the channel-name mapping between Bukkit and the wire,
 * and a {@link StandardMessenger} that tells the platform which channels plugins listen on.
 *
 * <p>{@code StandardMessenger.validateAndCorrectChannel} swaps the two spellings: {@code
 * BungeeCord} becomes {@code bungeecord:main} and {@code bungeecord:main} becomes {@code
 * BungeeCord}. A plugin that registers {@code BungeeCord} is stored as {@code bungeecord:main},
 * which is the wire id, so {@code getIncomingChannels()} already holds wire ids. {@code
 * dispatchIncomingMessage} takes the wire id and hands the listener {@code BungeeCord} (probed
 * against the paper-api 1.21.1 jar, see {@code PluginMessagingTest}). {@link #toBukkit} is the name
 * a Bukkit API user sees for a wire id, which is what Paper's {@code
 * Player#getListeningPluginChannels} and the register events carry.
 */
@SuppressWarnings("deprecation") // validateAndCorrectChannel is the Bukkit mapping we reuse
final class PluginMessaging {

    private static final String LEGACY_BUNGEE = "BungeeCord";
    private static final String WIRE_BUNGEE = "bungeecord:main";

    private PluginMessaging() {}

    /** The wire id of a Bukkit channel name. */
    static String toWire(String bukkitChannel) {
        return LEGACY_BUNGEE.equals(bukkitChannel) ? WIRE_BUNGEE : bukkitChannel;
    }

    /** The Bukkit name of a wire id, or {@code null} when Bukkit rejects the name. */
    static String toBukkit(String wireChannel) {
        try {
            return StandardMessenger.validateAndCorrectChannel(wireChannel);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    /** The wire ids of a set of Bukkit channel names. */
    static Set<String> toWire(Set<String> bukkitChannels) {
        Set<String> wire = new HashSet<>();
        for (String channel : bukkitChannels) {
            wire.add(toWire(channel));
        }
        return wire;
    }

    /** The Bukkit names of a set of wire ids; names Bukkit rejects are left out. */
    static Set<String> toBukkit(Set<String> wireChannels) {
        Set<String> bukkit = new HashSet<>();
        for (String channel : wireChannels) {
            String name = toBukkit(channel);
            if (name != null) {
                bukkit.add(name);
            }
        }
        return bukkit;
    }

    /**
     * The messenger of the server. Every change of the incoming channels is passed to {@code
     * onIncomingChanged}, from whichever thread the plugin registered on.
     */
    static final class Messenger extends StandardMessenger {

        private final Runnable onIncomingChanged;
        private final java.util.function.Predicate<String> reserved;
        private final java.util.logging.Logger logger;
        private final Set<String> warned = java.util.concurrent.ConcurrentHashMap.newKeySet();

        /**
         * @param reserved whether the platform owns a wire id (a mod registered it or it is built
         *     in), which is never served to plugins (ADR-037 amendment A)
         */
        Messenger(
                Runnable onIncomingChanged,
                java.util.function.Predicate<String> reserved,
                java.util.logging.Logger logger) {
            this.onIncomingChanged = onIncomingChanged;
            this.reserved = reserved;
            this.logger = logger;
        }

        /** One WARN per plugin and channel: the mod wins and the plugin's channel is not served. */
        private void warnIfReserved(Plugin plugin, String channel, String direction) {
            String wire;
            try {
                wire = toWire(validateAndCorrectChannel(channel));
            } catch (IllegalArgumentException invalid) {
                return;
            }
            if (reserved.test(wire)
                    && warned.add(plugin.getName() + "|" + direction + "|" + wire)) {
                logger.log(
                        java.util.logging.Level.WARNING,
                        "Plugin {0} registered the {1} channel {2}, which a mod or the game owns:"
                                + " the mod wins and plugin messages on it are not delivered",
                        new Object[] {plugin.getName(), direction, wire});
            }
        }

        @Override
        public void registerOutgoingPluginChannel(Plugin plugin, String channel) {
            super.registerOutgoingPluginChannel(plugin, channel);
            warnIfReserved(plugin, channel, "outgoing");
        }

        @Override
        public PluginMessageListenerRegistration registerIncomingPluginChannel(
                Plugin plugin, String channel, PluginMessageListener listener) {
            PluginMessageListenerRegistration registration =
                    super.registerIncomingPluginChannel(plugin, channel, listener);
            warnIfReserved(plugin, channel, "incoming");
            onIncomingChanged.run();
            return registration;
        }

        @Override
        public void unregisterIncomingPluginChannel(
                Plugin plugin, String channel, PluginMessageListener listener) {
            super.unregisterIncomingPluginChannel(plugin, channel, listener);
            onIncomingChanged.run();
        }

        @Override
        public void unregisterIncomingPluginChannel(Plugin plugin, String channel) {
            super.unregisterIncomingPluginChannel(plugin, channel);
            onIncomingChanged.run();
        }

        @Override
        public void unregisterIncomingPluginChannel(Plugin plugin) {
            super.unregisterIncomingPluginChannel(plugin);
            onIncomingChanged.run();
        }

        /**
         * Dispatches a message of {@code player} on a wire id. {@code dispatchIncomingMessage}
         * takes the wire id and hands the listener the name it registered ({@code BungeeCord} for
         * {@code bungeecord:main}); a name Bukkit rejects is dropped.
         */
        void deliver(Player player, String wireChannel, byte[] data) {
            if (toBukkit(wireChannel) != null) {
                dispatchIncomingMessage(player, wireChannel, data);
            }
        }
    }
}
