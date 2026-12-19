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
}
