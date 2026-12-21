// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

/**
 * The one flag that says a plugin with the NMS grant can reach the connection pipeline. It arms
 * {@link NegotiationGuard} (ADR-018 decision 3, D2) and the configuration send order of {@link
 * ConfigSendQueue} (ADR-018 Amendment C.2). Reading it is one volatile read, so a hot hook can test
 * it before anything else; with no grant it is {@code false} and every hook exits.
 */
public final class NegotiationGuardState {

    private static volatile boolean grantedPluginEnabled;

    private NegotiationGuardState() {}

    /** Whether a plugin that holds the NMS grant runs. */
    public static boolean grantedPluginEnabled() {
        return grantedPluginEnabled;
    }

    static void set(boolean enabled) {
        grantedPluginEnabled = enabled;
    }
}
