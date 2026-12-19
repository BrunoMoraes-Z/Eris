// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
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
import net.minecraft.Util;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Game profiles (name, UUID, signed properties such as the skin). {@code ofPlayer} reads the
 * profile of an online player, {@code cached} never touches the network, and only {@code lookup}
 * asks Mojang, on the game's non-critical IO pool (never the worker pool that world generation
 * uses).
 */
final class McProfiles implements ProfileBridge {

    private final MinecraftServer server;
    private final McOfflinePlayers directory;

    McProfiles(MinecraftServer server, McOfflinePlayers directory) {
        this.server = server;
        this.directory = directory;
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
