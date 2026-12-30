// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import dev.brms.eris.bridge.KickCause;
import dev.brms.eris.bridge.LoginResult;
import dev.brms.eris.bridge.PlayerKick;
import dev.brms.eris.bridge.PlayerLogin;
import dev.brms.eris.bridge.PlayerPreLogin;
import dev.brms.eris.bridge.ProfileData;
import dev.brms.eris.bridge.ProfileProperty;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;

/**
 * What the login and kick Mixins call (they hold no logic of their own). Every entry point starts
 * with a volatile read of the installed hooks and does nothing more when no plugin runs.
 *
 * <ul>
 *   <li>{@link #preLogin}: after authentication, off every game thread (see {@link
 *       PlayerPreLogin});
 *   <li>{@link #login}: in the configuration phase, between creating the {@code ServerPlayer} and
 *       placing it, on the server thread;
 *   <li>{@link #kick}: before a player in the world is disconnected, on the server thread.
 * </ul>
 */
public final class LoginFlow {

    // The most recent open bridge wins; closing one restores the previous (a server runs one
    // bridge, but tests open and close extra ones next to it).
    private static final java.util.List<ErisHooks> OPEN =
            new java.util.concurrent.CopyOnWriteArrayList<>();
    private static volatile ErisHooks installed;

    // Written and read on the server thread only: Player#kick (McPlayer) sets it around the
    // disconnect call so that the kick hook reports PLUGIN instead of guessing from the message.
    private static boolean pluginKick;

    private LoginFlow() {}

    /**
     * The open bridge whose hook has a subscriber. A server has one bridge; tests open extra ones
     * next to it, so the choice is made per hook and not by who opened last.
     */
    @Nullable
    private static ErisHooks pick(
            java.util.function.Function<ErisHooks, dev.brms.eris.bridge.SimpleHookPoint<?>> hook) {
        for (ErisHooks hooks : OPEN) {
            if (hook.apply(hooks).hasSubscribers()) {
                return hooks;
            }
        }
        return null;
    }

    static synchronized void install(ErisHooks hooks) {
        OPEN.add(hooks);
        installed = hooks;
        dev.brms.eris.mc1211.platform.PlatformHooks.LOGIN.setActive(true);
        dev.brms.eris.mc1211.platform.PlatformHooks.KICK.setActive(true);
        dev.brms.eris.mc1211.platform.PlatformHooks.RESPAWN.setActive(true);
        dev.brms.eris.mc1211.platform.PlatformHooks.TRAVEL.setActive(true);
    }

    static synchronized void uninstall(ErisHooks hooks) {
        OPEN.remove(hooks);
        installed = OPEN.isEmpty() ? null : OPEN.get(OPEN.size() - 1);
        boolean open = installed != null;
        dev.brms.eris.mc1211.platform.PlatformHooks.LOGIN.setActive(open);
        dev.brms.eris.mc1211.platform.PlatformHooks.KICK.setActive(open);
        dev.brms.eris.mc1211.platform.PlatformHooks.RESPAWN.setActive(open);
        dev.brms.eris.mc1211.platform.PlatformHooks.TRAVEL.setActive(open);
        syncLines();
    }

    /**
     * The join and quit line switches: on while any open bridge has a subscriber, so that a second
     * bridge never turns off what the first still wants.
     */
    static synchronized void syncLines() {
        dev.brms.eris.mc1211.platform.PlatformHooks.JOIN.setActive(
                pick(ErisHooks::joinHook) != null);
        dev.brms.eris.mc1211.platform.PlatformHooks.QUIT.setActive(
                pick(ErisHooks::quitHook) != null);
    }

    /** Marks the kick that {@code run} performs as a plugin kick; server thread only. */
    static void asPluginKick(Runnable run) {
        boolean before = pluginKick;
        pluginKick = true;
        try {
            run.run();
        } finally {
            pluginKick = before;
        }
    }

    // --- pre-login -------------------------------------------------------------------------

    /**
     * Whether the game must postpone its ban, whitelist and limit check from the login phase to the
     * configuration phase, where the login hook can still override it.
     */
    public static boolean defersVerdict() {
        // A whitelist listener may let in a player the game would refuse, and it is only asked in
        // the configuration phase (ADR-070).
        return pick(ErisHooks::loginHook) != null
                || dev.brms.eris.mc1211.platform.PlatformHooks.WHITELIST_CHECK.active();
    }

    /**
     * Fires the pre-login hook on a platform thread and returns {@code true}, or returns {@code
     * false} (the caller continues synchronously) when nobody subscribed.
     *
     * @param proceed continues the login with the profile to use; called off the game threads
     * @param refuse disconnects the connection with the message; called off the game threads
     */
    public static boolean preLogin(
            Connection connection,
            GameProfile profile,
            boolean transferred,
            Consumer<GameProfile> proceed,
            Consumer<Component> refuse) {
        ErisHooks hooks = pick(ErisHooks::preLoginHook);
        if (hooks == null) {
            return false;
        }
        try {
            hooks.loginExecutor()
                    .execute(
                            new PendingLogin(
                                    hooks, connection, profile, transferred, proceed, refuse));
            return true;
        } catch (RejectedExecutionException closing) {
            return false;
        }
    }

    /** A login waiting for a pre-login thread; one that is dropped at shutdown is told so. */
    static final class PendingLogin implements Runnable {
        private final ErisHooks hooks;
        private final Connection connection;
        private final GameProfile profile;
        private final boolean transferred;
        private final Consumer<GameProfile> proceed;
        private final Consumer<Component> refuse;

        PendingLogin(
                ErisHooks hooks,
                Connection connection,
                GameProfile profile,
                boolean transferred,
                Consumer<GameProfile> proceed,
                Consumer<Component> refuse) {
            this.hooks = hooks;
            this.connection = connection;
            this.profile = profile;
            this.transferred = transferred;
            this.proceed = proceed;
            this.refuse = refuse;
        }

        @Override
        public void run() {
            runPreLogin(hooks, connection, profile, transferred, proceed, refuse);
        }

        /** The bridge closed before this login got a thread: disconnect it and say so. */
        void drop() {
            hooks.log(
                    System.Logger.Level.WARNING,
                    "Dropping the pending login of "
                            + profile.getName()
                            + ": the server is closing",
                    null);
            try {
                refuse.accept(Component.translatable("multiplayer.disconnect.server_shutdown"));
            } catch (Throwable t) {
                try {
                    connection.disconnect(
                            Component.translatable("multiplayer.disconnect.server_shutdown"));
                } catch (Throwable ignored) {
                    // the connection is closing with the server anyway
                }
            }
        }
    }

    private static void runPreLogin(
            ErisHooks hooks,
            Connection connection,
            GameProfile profile,
            boolean transferred,
            Consumer<GameProfile> proceed,
            Consumer<Component> refuse) {
        if (!connection.isConnected()) {
            return; // the client gave up, or the slow-login timer disconnected it
        }
        Component refusal = null;
        GameProfile use = profile;
        try {
            ProfileData original = data(profile);
            PlayerPreLogin event =
                    new PlayerPreLogin(
                            profile.getName(),
                            profile.getId(),
                            inet(connection.getRemoteAddress()),
                            transferred,
                            "",
                            original);
            hooks.preLoginHook().fire(event);
            if (event.result() != LoginResult.ALLOWED) {
                refusal = message(hooks, event.messageJson(), event.result());
            } else if (!event.profile().equals(original)) {
                use = rebuild(profile, event.profile());
            }
        } catch (Throwable t) {
            // A broken hook must not lock players out: the login continues as if no plugin ran.
            hooks.log(
                    System.Logger.Level.ERROR, "The pre-login hook failed; the login continues", t);
            refusal = null;
            use = profile;
        }
        if (!connection.isConnected()) {
            return;
        }
        try {
            if (refusal != null) {
                refuse.accept(refusal);
            } else {
                proceed.accept(use);
            }
        } catch (Throwable t) {
            hooks.log(System.Logger.Level.ERROR, "Could not continue a login after pre-login", t);
            abandon(hooks, connection, refuse);
        }
    }

    /**
     * A login that cannot go on is ended with a generic message instead of waiting for the timeout.
     */
    private static void abandon(
            ErisHooks hooks, Connection connection, Consumer<Component> refuse) {
        Component generic = Component.translatable("multiplayer.disconnect.generic");
        try {
            refuse.accept(generic);
        } catch (Throwable t) {
            try {
                connection.disconnect(generic);
            } catch (Throwable ignored) {
                hooks.log(
                        System.Logger.Level.ERROR, "Could not disconnect a failed login", ignored);
            }
        }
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
        return new ProfileData(profile.getId(), profile.getName(), properties);
    }

    /** The game profile with the properties of {@code changed}; id and name never change. */
    private static GameProfile rebuild(GameProfile profile, ProfileData changed) {
        GameProfile result = new GameProfile(profile.getId(), profile.getName());
        for (ProfileProperty property : changed.properties()) {
            result.getProperties()
                    .put(
                            property.name(),
                            new Property(
                                    property.name(),
                                    property.value(),
                                    property.signature().orElse(null)));
        }
        return result;
    }

    @Nullable
    private static InetAddress inet(SocketAddress address) {
        return address instanceof InetSocketAddress inet ? inet.getAddress() : null;
    }

    // --- login -----------------------------------------------------------------------------

    /**
     * Removes the expired ban of the profile and of the address before the game's check (ADR-054
     * section 5). {@code canPlayerLogin} asks {@code isBanned}, which counts an expired entry, then
     * {@code get}, which removes it, and fails on the null. {@code get} here goes first. Callers
     * check {@code PlatformHooks.LOGIN}: without plugins the game behaves as it does.
     */
    public static void dropExpiredBans(
            PlayerList list, SocketAddress address, GameProfile profile) {
        list.getBans().get(profile);
        list.getIpBans().get(address);
    }

    /**
     * The outcome of the login hook.
     *
     * @param refusal why the login is refused, or {@code null} to let the player in
     * @param player the {@code ServerPlayer} created for the event; the game must place this one
     */
    public record LoginDecision(@Nullable Component refusal, ServerPlayer player) {}

    /**
     * The game's verdict of the configuration phase's check, with the whitelist listeners asked
     * (ADR-070). Nothing else asks them: the login phase's check and calls of mods do not.
     */
    public static Verdict check(java.util.function.Supplier<Component> gameCheck) {
        Component verdict;
        Component whitelist;
        ServerFlow.beginLoginCheck();
        try {
            verdict = gameCheck.get();
        } finally {
            whitelist = ServerFlow.endLoginCheck();
        }
        return verdict(verdict, whitelist);
    }

    private static Verdict verdict(@Nullable Component game, @Nullable Component whitelist) {
        // A ban verdict never gets here with a whitelist note: the game asks the ban list first.
        if (game != null
                && whitelist != null
                && "multiplayer.disconnect.not_whitelisted".equals(keyOf(game))) {
            return new Verdict(whitelist, LoginResult.KICK_WHITELIST);
        }
        return new Verdict(game, classify(game));
    }

    /** The refusal of the game and of the whitelist listeners, and its Bukkit kind. */
    public record Verdict(@Nullable Component refusal, LoginResult result) {}

    /**
     * Creates the player, fires the login hook with the game's own verdict and returns the final
     * one; {@code null} when nobody subscribed (the caller keeps the game's verdict and creates the
     * player itself).
     */
    @Nullable
    public static LoginDecision login(
            PlayerList list,
            SocketAddress address,
            GameProfile profile,
            ClientInformation information,
            @Nullable Component verdict) {
        return loginChecked(
                list, address, profile, information, new Verdict(verdict, classify(verdict)));
    }

    /** {@link #login} with the verdict of {@link #check}. */
    @Nullable
    public static LoginDecision loginChecked(
            PlayerList list,
            SocketAddress address,
            GameProfile profile,
            ClientInformation information,
            Verdict game) {
        Component verdict = game.refusal();
        ErisHooks hooks = pick(ErisHooks::loginHook);
        if (hooks == null) {
            return null;
        }
        ErisGameBridge bridge = hooks.bridge();
        ServerPlayer player = null;
        try {
            // A wrapper left by a login that never reached the world must not be reused: it
            // would point at a player object nobody placed.
            bridge.forget(profile.getId());
            player = list.getPlayerForLogin(profile, information);
            String gameJson = verdict == null ? "" : toJson(hooks, verdict);
            PlayerLogin event =
                    new PlayerLogin(
                            bridge.wrap(player), inet(address), "", game.result(), gameJson);
            hooks.loginHook().fire(event);
            Component refusal;
            if (event.result() == LoginResult.ALLOWED) {
                refusal = null;
            } else if (verdict != null
                    && event.result() == event.gameResult()
                    && event.messageJson().equals(gameJson)) {
                refusal = verdict; // untouched: keep the game's own component
            } else {
                refusal = message(hooks, event.messageJson(), event.result());
            }
            if (refusal != null) {
                bridge.forget(player);
            }
            return new LoginDecision(refusal, player);
        } catch (Throwable t) {
            // Fail open, like pre-login: the game's own verdict stands (a null verdict lets the
            // player in), whatever a plugin's malformed message or the hook machinery did.
            hooks.log(
                    System.Logger.Level.ERROR,
                    "The login hook failed for "
                            + profile.getName()
                            + "; the game's own verdict stands",
                    t);
            if (player == null) {
                return null; // the game creates the player itself, as it would without plugins
            }
            bridge.forget(player);
            return new LoginDecision(verdict, player);
        }
    }

    // Connections whose login-phase check the game would have refused: for them the "an online
    // session has the same profile" step was postponed too (a refused joiner must never kick it).
    private static final java.util.Set<Connection> REFUSED_AT_LOGIN =
            java.util.Collections.synchronizedSet(
                    java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>()));

    /** Login phase: the game would have refused this connection; its duplicate step waits. */
    public static void markRefusedAtLogin(Connection connection) {
        REFUSED_AT_LOGIN.add(connection);
    }

    /** Whether the duplicate-session step of this connection was postponed (see above). */
    public static boolean duplicatePostponed(Connection connection) {
        return REFUSED_AT_LOGIN.contains(connection);
    }

    /**
     * Configuration phase, after the login hook let a connection in that the game would have
     * refused: handles an online session with the same profile exactly like the game does for a
     * duplicate login (disconnect the old session, then continue). If the old session is somehow
     * still there, the newcomer is refused with the duplicate-login message.
     *
     * @return the refusal, or {@code null} to let the player in
     */
    @Nullable
    public static Component resolveDuplicate(
            PlayerList list, GameProfile profile, Connection connection) {
        if (!REFUSED_AT_LOGIN.remove(connection) || list.getPlayer(profile.getId()) == null) {
            return null;
        }
        list.disconnectAllPlayersWithProfile(profile);
        return list.getPlayer(profile.getId()) == null
                ? null
                : PlayerList.DUPLICATE_LOGIN_DISCONNECT_MESSAGE;
    }

    /** The player never reached the world after a positive login decision. */
    public static void placementFailed(ServerPlayer player) {
        for (ErisHooks hooks : OPEN) {
            hooks.bridge().forget(player);
        }
    }

    static LoginResult classify(@Nullable Component verdict) {
        if (verdict == null) {
            return LoginResult.ALLOWED;
        }
        String key = keyOf(verdict);
        if (key == null) {
            return LoginResult.KICK_OTHER;
        }
        if (key.startsWith("multiplayer.disconnect.banned")) {
            return LoginResult.KICK_BANNED;
        }
        return switch (key) {
            case "multiplayer.disconnect.not_whitelisted" -> LoginResult.KICK_WHITELIST;
            case "multiplayer.disconnect.server_full" -> LoginResult.KICK_FULL;
            default -> LoginResult.KICK_OTHER;
        };
    }

    private static Component message(ErisHooks hooks, String json, LoginResult result) {
        Component parsed =
                json.isEmpty()
                        ? Component.empty()
                        : Texts.json(json, hooks.bridge().server().registryAccess());
        if (!parsed.getString().isEmpty() || !parsed.getSiblings().isEmpty()) {
            return parsed;
        }
        return Component.translatable(
                switch (result) {
                    case KICK_FULL -> "multiplayer.disconnect.server_full";
                    case KICK_BANNED -> "multiplayer.disconnect.banned";
                    case KICK_WHITELIST -> "multiplayer.disconnect.not_whitelisted";
                    default -> "multiplayer.disconnect.generic";
                });
    }

    private static String toJson(ErisHooks hooks, Component component) {
        return Texts.toJson(component, hooks.bridge().server().registryAccess());
    }

    // --- kick ------------------------------------------------------------------------------

    /** What to do with a kick after the hook ran. */
    public record KickDecision(
            boolean cancelled,
            @Nullable DisconnectionDetails details,
            @Nullable Component leaveMessage) {}

    private static final KickDecision PROCEED = new KickDecision(false, null, null);

    /**
     * Fires the kick hook for a player in the world. Returns {@code null} when the kick proceeds
     * untouched without anyone having been asked (no subscriber, not on the server thread, server
     * stopping), otherwise the decision.
     */
    @Nullable
    public static KickDecision kick(ServerPlayer player, DisconnectionDetails details) {
        ErisHooks hooks = pick(ErisHooks::kickHook);
        if (hooks == null) {
            return null;
        }
        ErisGameBridge bridge = hooks.bridge();
        if (!bridge.server().isSameThread() || bridge.isStopping()) {
            return null; // ADR-009 decision 7: an outcome-bearing hook never fires off-thread
        }
        String key = keyOf(details.reason());
        if ("multiplayer.disconnect.server_shutdown".equals(key)) {
            return null;
        }
        KickCause cause = pluginKick ? KickCause.PLUGIN : causeOf(key);
        Component leave =
                Component.translatable("multiplayer.player.left", player.getDisplayName())
                        .withStyle(ChatFormatting.YELLOW);
        String reasonJson = toJson(hooks, details.reason());
        String leaveJson = toJson(hooks, leave);
        PlayerKick event = new PlayerKick(bridge.wrap(player), cause, reasonJson, leaveJson);
        hooks.kickHook().fire(event);
        if (event.cancelled() && cause != KickCause.DUPLICATE_LOGIN) {
            return new KickDecision(true, null, null);
        }
        DisconnectionDetails changed = null;
        if (!event.reasonJson().equals(reasonJson)) {
            changed =
                    new DisconnectionDetails(
                            Texts.json(event.reasonJson(), bridge.server().registryAccess()),
                            details.report(),
                            details.bugReportLink());
        }
        Component leaveChanged = null;
        if (!event.leaveMessageJson().equals(leaveJson)) {
            leaveChanged = Texts.json(event.leaveMessageJson(), bridge.server().registryAccess());
        }
        if (changed == null && leaveChanged == null) {
            return PROCEED;
        }
        return new KickDecision(false, changed, leaveChanged);
    }

    @Nullable
    private static String keyOf(Component component) {
        return component.getContents() instanceof TranslatableContents translatable
                ? translatable.getKey()
                : null;
    }

    static KickCause causeOf(@Nullable String key) {
        if (key == null) {
            return KickCause.UNKNOWN;
        }
        return switch (key) {
            case "multiplayer.disconnect.kicked" -> KickCause.KICK_COMMAND;
            case "multiplayer.disconnect.flying" -> KickCause.FLYING_PLAYER;
            case "disconnect.timeout" -> KickCause.TIMEOUT;
            case "multiplayer.disconnect.idling" -> KickCause.IDLING;
            case "multiplayer.disconnect.invalid_vehicle_movement" ->
                    KickCause.INVALID_VEHICLE_MOVEMENT;
            case "multiplayer.disconnect.invalid_player_movement" ->
                    KickCause.INVALID_PLAYER_MOVEMENT;
            case "multiplayer.disconnect.invalid_entity_attacked" ->
                    KickCause.INVALID_ENTITY_ATTACKED;
            case "disconnect.spam" -> KickCause.SPAM;
            case "multiplayer.disconnect.illegal_characters" -> KickCause.ILLEGAL_CHARACTERS;
            case "multiplayer.disconnect.chat_validation_failed" ->
                    KickCause.CHAT_VALIDATION_FAILED;
            case "multiplayer.disconnect.too_many_pending_chats" ->
                    KickCause.TOO_MANY_PENDING_CHATS;
            case "multiplayer.disconnect.duplicate_login" -> KickCause.DUPLICATE_LOGIN;
            case "multiplayer.disconnect.expired_public_key" ->
                    KickCause.EXPIRED_PROFILE_PUBLIC_KEY;
            case "multiplayer.requiredTexturePrompt.disconnect" ->
                    KickCause.RESOURCE_PACK_REJECTION;
            default -> KickCause.UNKNOWN;
        };
    }
}
