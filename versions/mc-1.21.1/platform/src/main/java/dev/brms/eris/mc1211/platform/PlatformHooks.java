// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

/**
 * Switch every Mixin handler reads first. It stays off until plugin-runtime registers plugins, so
 * an Eris server without plugins takes the fast exit in every hook.
 */
public final class PlatformHooks {

    /** The hook of the server brand. */
    public static final Hook BRAND = new Hook();

    /**
     * The login hooks (pre-login, login) and the kick hook: on while an {@code ErisGameBridge} is
     * open, that is, while plugins run. Every login and kick Mixin starts with this check.
     */
    public static final Hook LOGIN = new Hook();

    /** The kick hook; see {@link #LOGIN}. */
    public static final Hook KICK = new Hook();

    private PlatformHooks() {}

    /** Whether any hook is active. */
    static boolean pluginsActive() {
        return PluginService.active();
    }

    /** An on/off switch with a cheap read. */
    public static final class Hook {
        private volatile boolean active;

        /** Whether a plugin wants this hook to run. */
        public boolean active() {
            return active;
        }

        /** Turns the hook on or off. */
        public void setActive(boolean active) {
            this.active = active;
        }
    }
}
