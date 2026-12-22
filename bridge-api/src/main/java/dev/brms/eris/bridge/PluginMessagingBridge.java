// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Set;

/**
 * The plugin-messaging channel between the platform and the Paper binding (ADR-037). The binding
 * tells the platform which channels plugins listen on; the platform delivers inbound messages and
 * registration changes. Channel names are the wire ids ({@code namespace:path}); the binding maps
 * Bukkit's legacy names (for example {@code BungeeCord}) to wire ids before calling and back after.
 *
 * <p>With no plugin listening ({@link #updateIncomingChannels} never called or called with an empty
 * set) the platform must behave exactly like official NeoForge: no codec is served, no hook is
 * armed (ADR-037 decision 6).
 */
public interface PluginMessagingBridge {

    /**
     * Replaces the set of channels some plugin listens on (the Messenger's incoming channels). The
     * platform keeps it as an immutable snapshot behind a volatile field. The platform never serves
     * a channel that NeoForge already has registered or that is built in (ADR-037 decision 4),
     * whatever this set says. May be called from any thread.
     */
    @AnyThread
    void updateIncomingChannels(Set<String> channels);

    /**
     * Whether a mod or the game owns {@code channel} right now, so that a plugin listening on it
     * would be ignored (ADR-037 amendments A and B). The binding asks this when a plugin registers
     * an incoming or outgoing channel, so it can log one WARN naming the plugin, and leaves the
     * channel out of {@link #updateIncomingChannels}.
     *
     * <p>The answer is a diagnostic, not the guarantee: a mod may claim a channel later, and the
     * platform lets the mod win on every message whatever was answered here. {@code
     * minecraft:brand} is not reserved: plugins may listen for it, as on Paper, but {@link
     * PlayerBridge#sendPluginMessage} refuses it. Default {@code false} (nothing is owned when
     * nothing is served).
     */
    @AnyThread
    default boolean isReserved(String channel) {
        return false;
    }

    /**
     * A plugin message from a client, fired for a channel in the incoming set only. Fires on the
     * main thread (ADR-037 decision 3); the payload's byte array must not be modified.
     */
    @AnyThread
    HookPoint<PluginMessageIn> inbound();

    /**
     * A client registered or unregistered a channel through {@code minecraft:register} or {@code
     * minecraft:unregister}. Fires on the main thread, after the platform's channel set changed and
     * never before the player joined. Each net change fires once: a channel registered and
     * unregistered before the main thread looked fires nothing (ADR-037 amendment B).
     */
    @AnyThread
    HookPoint<PluginChannelChange> channelChange();

    /**
     * A bridge that never delivers anything; the default of {@link GameBridge#pluginMessaging()}.
     */
    @AnyThread
    static PluginMessagingBridge none() {
        return None.INSTANCE;
    }

    /** Stateless no-op implementation. */
    final class None implements PluginMessagingBridge {
        static final None INSTANCE = new None();

        private None() {}

        @Override
        public void updateIncomingChannels(Set<String> channels) {}

        @Override
        public HookPoint<PluginMessageIn> inbound() {
            return HookPoint.none();
        }

        @Override
        public HookPoint<PluginChannelChange> channelChange() {
            return HookPoint.none();
        }
    }
}
