// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Game profiles (name, UUID, properties). */
public interface ProfileBridge {

    /** The profile of a connected player, with the properties it joined with. */
    @MainThread
    Optional<ProfileData> ofPlayer(UUID uuid);

    /** A profile from the server's profile cache; never blocks on the network. */
    @MainThread
    Optional<ProfileData> cached(UUID uuid);

    /** A profile from the server's profile cache by name. */
    @MainThread
    Optional<ProfileData> cached(String name);

    /**
     * Completes the profile's properties from the session service. May use the network, so it
     * completes off the main thread; the future never throws, an unknown profile completes empty.
     */
    @AnyThread
    CompletableFuture<Optional<ProfileData>> lookup(UUID uuid);

    /**
     * The player who holds {@code name} now, as far as the server can tell without the network
     * (ADR-054). Unlike {@link #cached(String)}, which returns the first match, this is safe to ban
     * by: it is empty when the server has no recent proof, or when several players are recorded
     * under the name. The match ignores case.
     */
    @MainThread
    Optional<ProfileData> currentOwner(String name);

    /**
     * Asks Mojang's profile service who holds {@code name}. The request runs off the main thread
     * and nothing is stored. The answer carries the UUID and the name as Mojang spells it, no
     * properties. It is empty when no account has the name. The future completes exceptionally when
     * the service gave no answer, so that a caller can tell the two apart.
     */
    @AnyThread
    CompletableFuture<Optional<ProfileData>> lookup(String name);

    /** Profile lookup hooks (ADR-070). Default: hooks that never fire. */
    @AnyThread
    default ProfileHooks hooks() {
        return ProfileHooks.none();
    }
}
