// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ProfileBridge;
import dev.brms.eris.bridge.ProfileData;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/** A profile cache that tests fill by hand; {@code lookup} answers from the same map. */
final class FakeProfiles implements ProfileBridge {

    final Map<UUID, ProfileData> profiles = new ConcurrentHashMap<>();

    @Override
    public Optional<ProfileData> ofPlayer(UUID uuid) {
        return Optional.ofNullable(profiles.get(uuid));
    }

    @Override
    public Optional<ProfileData> cached(UUID uuid) {
        return Optional.ofNullable(profiles.get(uuid));
    }

    @Override
    public Optional<ProfileData> cached(String name) {
        return profiles.values().stream().filter(p -> p.name().equalsIgnoreCase(name)).findFirst();
    }

    @Override
    public CompletableFuture<Optional<ProfileData>> lookup(UUID uuid) {
        return CompletableFuture.completedFuture(cached(uuid));
    }
}
