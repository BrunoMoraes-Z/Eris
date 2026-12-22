// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

/**
 * Implemented on {@code ServerCommonPacketListenerImpl} by {@code ConfigSendOrderMixin}, so that
 * the other injections of ADR-018 E.2 reach the queue of a listener. It lives outside the Mixin
 * package.
 */
public interface ConfigSendQueueHolder {

    /** The queue of this listener, or null when nothing was ever deferred on it. */
    ConfigSendQueue eris$sendQueue();
}
