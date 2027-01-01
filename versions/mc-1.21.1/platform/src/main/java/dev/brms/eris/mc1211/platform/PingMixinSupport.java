// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.function.Consumer;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.status.ClientboundStatusResponsePacket;

/**
 * Entry of the server list Mixins into the bridge (ADR-069 track 4). One volatile handler, null
 * unless a plugin listens.
 */
public final class PingMixinSupport {

    /** What the status listener keeps of the handshake that created it. */
    public interface Listener {
        void eris$handshake(String hostname, int port, int protocol);
    }

    /** What the Mixin calls; implemented by the bridge. It does not throw. */
    public interface Handler {
        /**
         * Takes over the answer to a status request. {@code done} runs exactly once on the event
         * loop of {@code connection}, unless that loop has stopped: with the packet to send, or
         * with null to close the connection unanswered. Called on that event loop.
         */
        void answer(
                Connection connection,
                ClientboundStatusResponsePacket response,
                String hostname,
                int port,
                int protocol,
                Consumer<ClientboundStatusResponsePacket> done);
    }

    private static volatile Handler handler;

    private PingMixinSupport() {}

    public static Handler handler() {
        return handler;
    }

    public static void set(Handler next) {
        handler = next;
    }

    /** Switches off what {@code held} still holds; a newer handler stays. */
    public static void clear(Handler held) {
        if (handler == held) {
            handler = null;
        }
    }
}
