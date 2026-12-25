// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.GameProfileRepository;
import com.mojang.authlib.ProfileLookupCallback;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.yggdrasil.ProfileNotFoundException;
import com.mojang.authlib.yggdrasil.ProfileResult;
import dev.brms.eris.bridge.OfflinePlayerBridge;
import dev.brms.eris.bridge.ProfileBridge;
import dev.brms.eris.bridge.ProfileData;
import dev.brms.eris.bridge.ProfileProperty;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import net.minecraft.Util;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.StringUtil;

/**
 * Game profiles (name, UUID, signed properties such as the skin). {@code ofPlayer} reads the
 * profile of an online player, {@code cached} and {@code currentOwner} never touch the network, and
 * only {@code lookup} asks Mojang, on the game's non-critical IO pool (never the worker pool that
 * world generation uses).
 */
final class McProfiles implements ProfileBridge {

    private final MinecraftServer server;
    private final McOfflinePlayers directory;

    private final GameProfileRepository repository;
    private final Consumer<String> requireMainThread;

    McProfiles(
            MinecraftServer server,
            McOfflinePlayers directory,
            GameProfileRepository repository,
            Consumer<String> requireMainThread) {
        this.server = server;
        this.directory = directory;
        this.repository = repository;
        this.requireMainThread = requireMainThread;
    }

    @Override
    public Optional<ProfileData> currentOwner(String name) {
        requireMainThread.accept("profile read");
        return directory.currentOwner(name).map(McProfiles::convert);
    }

    /**
     * {@code findProfilesByNames} and not {@code GameProfileCache#get(String)} or {@code getAsync}:
     * those store an offline profile when Mojang gives no answer.
     */
    @Override
    public CompletableFuture<Optional<ProfileData>> lookup(String name) {
        // isValidPlayerName accepts the empty name, for which the repository never calls back.
        if (name.isEmpty() || !StringUtil.isValidPlayerName(name)) {
            return CompletableFuture.completedFuture(Optional.empty());
        }
        return CompletableFuture.supplyAsync(() -> ask(name), Util.nonCriticalIoPool());
    }

    /** Blocks, with authlib's retries and their sleeps: never on a game thread. */
    private Optional<ProfileData> ask(String name) {
        AtomicReference<GameProfile> found = new AtomicReference<>();
        AtomicReference<Exception> failure = new AtomicReference<>();
        repository.findProfilesByNames(
                new String[] {name},
                new ProfileLookupCallback() {
                    @Override
                    public void onProfileLookupSucceeded(GameProfile profile) {
                        found.set(profile);
                    }

                    @Override
                    public void onProfileLookupFailed(String asked, Exception e) {
                        failure.set(e);
                    }
                });
        GameProfile profile = found.get();
        if (profile != null) {
            return Optional.of(new ProfileData(profile.getId(), profile.getName(), List.of()));
        }
        Exception cause = failure.get();
        if (cause instanceof ProfileNotFoundException) {
            return Optional.empty();
        }
        throw new CompletionException(
                cause != null
                        ? cause
                        : new IllegalStateException("The profile service gave no answer"));
    }

    @Override
    public Optional<ProfileData> ofPlayer(UUID uuid) {
        ServerPlayer player = server.getPlayerList().getPlayer(uuid);
        return player == null ? Optional.empty() : Optional.of(convert(player.getGameProfile()));
    }

    @Override
    public Optional<ProfileData> cached(UUID uuid) {
        Optional<ProfileData> online = ofPlayer(uuid);
        if (online.isPresent()) {
            return online;
        }
        return directory.cachedProfile(uuid).map(McProfiles::convert);
    }

    @Override
    public Optional<ProfileData> cached(String name) {
        Optional<OfflinePlayerBridge> known = directory.byName(name);
        if (known.isEmpty()) {
            return Optional.empty();
        }
        UUID uuid = known.get().uuid();
        Optional<ProfileData> data = cached(uuid);
        if (data.isPresent()) {
            return data;
        }
        return Optional.of(new ProfileData(uuid, known.get().name().orElse(name), List.of()));
    }

    @Override
    public CompletableFuture<Optional<ProfileData>> lookup(UUID uuid) {
        // Capture the service on the calling thread; the request itself runs off the server thread.
        var sessionService = server.getSessionService();
        return CompletableFuture.supplyAsync(
                () -> {
                    try {
                        ProfileResult result = sessionService.fetchProfile(uuid, false);
                        return result == null
                                ? Optional.<ProfileData>empty()
                                : Optional.of(convert(result.profile()));
                    } catch (RuntimeException e) {
                        return Optional.<ProfileData>empty();
                    }
                },
                Util.nonCriticalIoPool());
    }

    private static ProfileData convert(GameProfile profile) {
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
}
