// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.net.InetAddress;
import java.util.Objects;
import java.util.UUID;

/**
 * A player authenticated and wants to log in. Like {@link PlayerTabComplete}, and unlike every
 * other hook, it fires <b>off the server thread</b>, on a platform thread that exists only while
 * plugins run, after authentication and before the game checks bans, the whitelist or the player
 * limit: the subscribers may block (read a database) without delaying the game, and the connection
 * simply waits. The platform never blocks the network or server thread for it, and the game's own
 * 30 second login timeout keeps running.
 *
 * <p>The binding may refuse the login ({@link #result(LoginResult)}, {@link #message(String)}) and
 * may replace the profile properties ({@link #profile(ProfileData)}: the id and the name of the
 * authenticated profile are kept). Instances are confined to the thread that fires them and read
 * back by the platform before it continues. The platform guarantees the happens-before edges that
 * make plain fields safe: the event is built before it is handed to the executor (submit
 * happens-before the run), and the platform reads the outcome only after the handlers returned on
 * that same thread; no other thread touches it.
 *
 * <p>Every {@link LoginResult} is a legal refusal here, {@link LoginResult#KICK_FULL} included (the
 * Paper event's result enum has the same five constants). "Empty" text means the Java empty string
 * {@code ""}; a blank component (JSON {@code ""} or {@code {"text":""}}) counts as empty too, and
 * then the game's default message for the result is used.
 *
 * <p>NeoForge has no event for this phase; the platform wraps {@code
 * ServerLoginPacketListenerImpl#startClientVerification} (MixinExtras {@code @WrapMethod}), which
 * the game calls from the network thread (offline mode) or from its authenticator thread (online
 * mode).
 */
public final class PlayerPreLogin {

    private final String name;
    private final UUID uuid;
    private final InetAddress address;
    private final boolean transferred;
    private final String hostname;
    private ProfileData profile;
    private LoginResult result = LoginResult.ALLOWED;
    private String messageJson = "";

    /**
     * @param address the remote address, or {@code null} for an in-memory connection
     * @param hostname the host the client typed, empty when unknown
     */
    public PlayerPreLogin(
            String name,
            UUID uuid,
            InetAddress address,
            boolean transferred,
            String hostname,
            ProfileData profile) {
        this.name = Objects.requireNonNull(name, "name");
        this.uuid = Objects.requireNonNull(uuid, "uuid");
        this.address = address;
        this.transferred = transferred;
        this.hostname = Objects.requireNonNull(hostname, "hostname");
        this.profile = Objects.requireNonNull(profile, "profile");
    }

    public String name() {
        return name;
    }

    public UUID uuid() {
        return uuid;
    }

    /** The remote address, or {@code null} for an in-memory connection. */
    public InetAddress address() {
        return address;
    }

    public boolean transferred() {
        return transferred;
    }

    public String hostname() {
        return hostname;
    }

    public ProfileData profile() {
        return profile;
    }

    public void profile(ProfileData profile) {
        this.profile = Objects.requireNonNull(profile, "profile");
    }

    public LoginResult result() {
        return result;
    }

    public void result(LoginResult result) {
        this.result = Objects.requireNonNull(result, "result");
    }

    /**
     * The refusal message as a Minecraft JSON component; empty or blank text means "the game's
     * default".
     */
    public String messageJson() {
        return messageJson;
    }

    public void messageJson(String componentJson) {
        this.messageJson = Objects.requireNonNull(componentJson, "componentJson");
    }
}
