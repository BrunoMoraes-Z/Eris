// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.ProfileLookupCallback;
import com.mojang.authlib.yggdrasil.ProfileResult;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Entry of the profile Mixins into the bridge (ADR-070 track N). One volatile handler, null unless
 * a plugin listens to a profile event. Unlike the other supports it is called on any thread: the
 * server thread for {@code /op <name>}, a worker for a player head (ADR-009 Amendment H).
 */
public final class ProfileMixinSupport {

    /** What the Mixins call; implemented by the bridge's profile hooks. */
    public interface Handler {
        /**
         * Looks one name up: asks the plugins first, and only when none answers runs {@code
         * request}, the game's own request, with a callback that tells them what was found.
         */
        void lookup(
                String name,
                ProfileLookupCallback callback,
                Consumer<ProfileLookupCallback> request);

        /**
         * Fills the profile {@code id}: {@code known} is what the caller already has (null for an
         * id alone), and {@code request} asks the session service.
         */
        ProfileResult fill(GameProfile known, UUID id, Function<UUID, ProfileResult> request);
    }

    private static volatile Handler handler;

    // What the game no longer passes on: the name before the cache lowered it, and the profile a
    // name lookup found before only its id is asked for. Set around one call on one thread.
    private static final ThreadLocal<String> ASKED = new ThreadLocal<>();
    private static final ThreadLocal<GameProfile> KNOWN = new ThreadLocal<>();

    private ProfileMixinSupport() {}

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

    public static String asked() {
        return ASKED.get();
    }

    /** Returns the previous value, to restore with this method. */
    public static String asked(String name) {
        String previous = ASKED.get();
        if (name == null) {
            ASKED.remove();
        } else {
            ASKED.set(name);
        }
        return previous;
    }

    public static GameProfile known() {
        return KNOWN.get();
    }

    /** Returns the previous value, to restore with this method. */
    public static GameProfile known(GameProfile profile) {
        GameProfile previous = KNOWN.get();
        if (profile == null) {
            KNOWN.remove();
        } else {
            KNOWN.set(profile);
        }
        return previous;
    }
}
