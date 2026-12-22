// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

/**
 * Implemented on {@code ServerConfigurationPacketListenerImpl} by {@code
 * ConfigDisconnectPendingMixin} (ADR-018 E.12). It lives outside the Mixin package.
 */
public interface ConfigTaskResume {

    /** Event loop: starts the next configuration task, if none is current. */
    void eris$resumeTaskStart();
}
