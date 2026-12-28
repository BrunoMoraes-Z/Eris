// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import dev.brms.eris.bridge.ProfileData;
import dev.brms.eris.bridge.ProfileProperty;
import dev.brms.eris.bridge.Reloaded;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.WhitelistCheck;
import dev.brms.eris.bridge.WhitelistEntry;
import dev.brms.eris.bridge.WhitelistToggle;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import javax.annotation.Nullable;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.players.PlayerList;

/**
 * What the whitelist and reload Mixins call (they hold no logic of their own). Each handler reads
 * its switch in {@link PlatformHooks} first; the hooks are asked on the server thread only, so a
 * call a mod makes from elsewhere goes through unasked (ADR-070 rule 2).
 */
public final class ServerFlow {

    private static final System.Logger LOGGER = System.getLogger("eris");

    // Several bridges only in tests; the newest one with a subscriber answers.
    private static final List<ErisServerHooks> OPEN = new CopyOnWriteArrayList<>();

    // Server thread only, all of the following.
    private static boolean checkingLogin;
    @Nullable private static Component whitelistRefusal;
    private static boolean reloadByCommand;

    private ServerFlow() {}

    static synchronized void install(ErisServerHooks hooks) {
        OPEN.add(0, hooks);
        sync();
    }

    static synchronized void uninstall(ErisServerHooks hooks) {
        OPEN.remove(hooks);
        sync();
    }

    static synchronized void sync() {
        PlatformHooks.RELOADED.setActive(pick(ErisServerHooks::reloadedHook) != null);
        PlatformHooks.WHITELIST_TOGGLE.setActive(pick(ErisServerHooks::toggleHook) != null);
        PlatformHooks.WHITELIST_ENTRY.setActive(pick(ErisServerHooks::entryHook) != null);
        PlatformHooks.WHITELIST_CHECK.setActive(pick(ErisServerHooks::checkHook) != null);
    }

    @Nullable
    private static ErisServerHooks pick(Function<ErisServerHooks, SimpleHookPoint<?>> hook) {
        for (ErisServerHooks hooks : OPEN) {
            if (hook.apply(hooks).hasSubscribers()) {
                return hooks;
            }
        }
        return null;
    }

    @Nullable
    private static ErisServerHooks onServerThread(
            Function<ErisServerHooks, SimpleHookPoint<?>> hook) {
        ErisServerHooks hooks = pick(hook);
        return hooks != null && hooks.server().isSameThread() ? hooks : null;
    }

    // --- toggle and entries ----------------------------------------------------------------

    public static void toggle(boolean enabled) {
        ErisServerHooks hooks = onServerThread(ErisServerHooks::toggleHook);
        if (hooks != null) {
            hooks.toggleHook().fire(new WhitelistToggle(enabled));
        }
    }

    /** Whether a plugin lets {@code profile} be added to or removed from the whitelist. */
    public static boolean entry(GameProfile profile, boolean added) {
        ErisServerHooks hooks = onServerThread(ErisServerHooks::entryHook);
        if (hooks == null || profile == null || profile.getId() == null) {
            return true;
        }
        WhitelistEntry entry = new WhitelistEntry(data(profile), added);
        hooks.entryHook().fire(entry);
        return !entry.cancelled();
    }

    // --- the login check -------------------------------------------------------------------

    /** The login check of the configuration phase starts; only this one asks the plugins. */
    static void beginLoginCheck() {
        checkingLogin = true;
        whitelistRefusal = null;
    }

    /**
     * The check ended.
     *
     * @return the message a plugin refused with, to replace the game's whitelist refusal; null when
     *     the whitelist did not refuse
     */
    @Nullable
    static Component endLoginCheck() {
        checkingLogin = false;
        Component refusal = whitelistRefusal;
        whitelistRefusal = null;
        return refusal;
    }

    /**
     * Whether the whitelist lets {@code profile} in, asked of the plugins during the login check of
     * the configuration phase. {@code allowed} is the game's answer.
     */
    public static boolean whitelisted(PlayerList list, GameProfile profile, boolean allowed) {
        ErisServerHooks hooks = checkingLogin ? onServerThread(ErisServerHooks::checkHook) : null;
        if (hooks == null) {
            return allowed;
        }
        Component game = Component.translatable("multiplayer.disconnect.not_whitelisted");
        String gameJson = Texts.toJson(game, hooks.server().registryAccess());
        WhitelistCheck check =
                new WhitelistCheck(
                        data(profile),
                        list.isUsingWhitelist(),
                        list.getOps().get(profile) != null,
                        allowed,
                        gameJson);
        hooks.checkHook().fire(check);
        if (!check.allowed()) {
            whitelistRefusal = game;
            String json = check.messageJson();
            if (json != null && !json.equals(gameJson)) {
                try {
                    Component changed = Texts.json(json, hooks.server().registryAccess());
                    if (!changed.getString().isEmpty() || !changed.getSiblings().isEmpty()) {
                        whitelistRefusal = changed;
                    }
                } catch (RuntimeException broken) {
                    LOGGER.log(
                            System.Logger.Level.ERROR,
                            "A plugin gave an unreadable whitelist message; the game's is used",
                            broken);
                }
            }
        }
        return check.allowed();
    }

    // --- resource reload -------------------------------------------------------------------

    /** Marks the reload that {@code run} starts as one a command asked for. */
    public static <T> T asCommandReload(java.util.function.Supplier<T> run) {
        reloadByCommand = true;
        try {
            return run.get();
        } finally {
            reloadByCommand = false;
        }
    }

    /** The cause of the reload that is starting; reading it clears it. */
    public static boolean takeReloadCause() {
        boolean byCommand = reloadByCommand;
        reloadByCommand = false;
        return byCommand;
    }

    /** Fires the reload hook in a task once {@code reload} finished well. */
    public static void afterReload(
            MinecraftServer server, CompletableFuture<Void> reload, boolean byCommand) {
        reload.thenRun(() ->
                server.tell(
                        new TickTask(
                                server.getTickCount(),
                                () -> {
                                    ErisServerHooks hooks =
                                            onServerThread(ErisServerHooks::reloadedHook);
                                    if (hooks != null) {
                                        hooks.reloadedHook().fire(new Reloaded(byCommand));
                                    }
                                })));
    }

    private static ProfileData data(GameProfile profile) {
        List<ProfileProperty> properties = new ArrayList<>();
        for (Property property : profile.getProperties().values()) {
            properties.add(
                    new ProfileProperty(
                            property.name(),
                            property.value(),
                            Optional.ofNullable(property.signature())));
        }
        return new ProfileData(
                profile.getId(), profile.getName() == null ? "" : profile.getName(), properties);
    }
}
