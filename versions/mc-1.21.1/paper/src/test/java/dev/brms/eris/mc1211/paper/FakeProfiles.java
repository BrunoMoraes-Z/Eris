// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ProfileBridge;
import dev.brms.eris.bridge.ProfileData;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** A profile cache that tests fill by hand; {@code lookup} answers from the same map. */
final class FakeProfiles implements ProfileBridge {

    private final FakeBridge game;

    FakeProfiles(FakeBridge game) {
        this.game = game;
    }

    final Map<UUID, ProfileData> profiles = new ConcurrentHashMap<>();

    /** Who `currentOwner` answers, by lower-case name. */
    final Map<String, ProfileData> owners = new ConcurrentHashMap<>();

    /** The open name lookups in request order, for the test to complete. */
    final List<Lookup> lookups = new CopyOnWriteArrayList<>();

    record Lookup(String name, CompletableFuture<Optional<ProfileData>> answer) {}

    @Override
    public dev.brms.eris.bridge.ProfileHooks hooks() {
        return game.profilesHooks;
    }

    @Override
    public Optional<ProfileData> currentOwner(String name) {
        return Optional.ofNullable(owners.get(name.toLowerCase(Locale.ROOT)));
    }

    @Override
    public CompletableFuture<Optional<ProfileData>> lookup(String name) {
        var answer = new CompletableFuture<Optional<ProfileData>>();
        lookups.add(new Lookup(name, answer));
        return answer;
    }

    @Override
    public Optional<ProfileData> ofPlayer(UUID uuid) {
        // As on the platform: only a player in the player list.
        return game.online.stream().anyMatch(p -> p.uuid().equals(uuid))
                ? cached(uuid)
                : Optional.empty();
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
