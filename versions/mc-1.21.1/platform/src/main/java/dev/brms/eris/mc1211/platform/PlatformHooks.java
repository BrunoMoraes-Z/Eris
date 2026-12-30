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
     * The chunk work of the stop loop. On while plugins run, from their start until {@code
     * ServerStopped}; it is not cleared at {@code ServerStopping}, because the loop runs after it.
     */
    public static final Hook STOP_LOOP = new Hook();

    /**
     * The login hooks (pre-login, login) and the kick hook: on while an {@code ErisGameBridge} is
     * open, that is, while plugins run. Every login and kick Mixin starts with this check.
     */
    public static final Hook LOGIN = new Hook();

    /** The kick hook; see {@link #LOGIN}. */
    public static final Hook KICK = new Hook();

    /**
     * The player move hook (ADR-030): on while a plugin subscribes to {@code player.move}. The move
     * Mixin starts with this check and touches nothing else while it is off.
     */
    public static final Hook MOVE = new Hook();

    /**
     * The teleport and dimension-change gates (ADR-030): on while a plugin subscribes to {@code
     * entity.teleport}. Both gates start with this check.
     */
    public static final Hook TELEPORT = new Hook();

    /**
     * The join line (ADR-034): on while a plugin subscribes to {@code player.join}. While on, the
     * game's join line is held back and delivered after the join hook ran.
     */
    public static final Hook JOIN = new Hook();

    /** The quit line; see {@link #JOIN}. On while a plugin subscribes to {@code player.quit}. */
    public static final Hook QUIT = new Hook();

    /**
     * Plugin messaging (ADR-037): on while the plugin bridge is open, that is, while plugins run.
     * The codec wrapper and the registration hooks start with this check; the inbound hook needs no
     * switch, because a raw payload only exists while a plugin listens or sends.
     */
    public static final Hook MESSAGING = new Hook();

    /**
     * A horse's own maximum domestication (ADR-057 section 8): on while plugins run. The value is
     * saved and loaded either way; only its effect on {@code getMaxTemper} is switched.
     */
    public static final Hook DOMESTICATION = new Hook();

    /**
     * The notes a plugin's respawn needs (ADR-067): on while plugins run, because a plugin may ask
     * to respawn without listening to anything.
     */
    public static final Hook RESPAWN = new Hook();

    /**
     * The remaining items of a craft that no recipe backs (ADR-070 track F0): on while plugins run,
     * because a plugin can write a crafting result without listening to anything.
     */
    public static final Hook CRAFT_REMAINDER = new Hook();

    /** The resource reload hook (ADR-070): on while a plugin subscribes. */
    public static final Hook RELOADED = new Hook();

    /** The whitelist toggle hook (ADR-070): on while a plugin subscribes. */
    public static final Hook WHITELIST_TOGGLE = new Hook();

    /** The whitelist add and remove hook (ADR-070): on while a plugin subscribes. */
    public static final Hook WHITELIST_ENTRY = new Hook();

    /** The whitelist login check hook (ADR-070): on while a plugin subscribes. */
    public static final Hook WHITELIST_CHECK = new Hook();

    /**
     * The checks around an entity copied to another level: on while plugins run, because any of
     * their handlers can remove or move the entity on the way.
     */
    public static final Hook TRAVEL = new Hook();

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
