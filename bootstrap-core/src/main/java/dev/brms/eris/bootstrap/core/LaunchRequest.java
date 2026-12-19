// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Everything a {@link ServerLauncher} needs to start a prepared server.
 *
 * @param serverDirectory the prepared server directory (contains {@code libraries/})
 * @param minecraftVersion the Minecraft version, for example {@code 1.21.1}
 * @param neoForgeVersion the exact NeoForge version installed, for example {@code 21.1.268}
 * @param serverArguments arguments for the Minecraft server itself, for example {@code nogui}
 * @param platform where the Eris platform jar is, or empty to start official NeoForge only
 */
public record LaunchRequest(
        Path serverDirectory,
        String minecraftVersion,
        String neoForgeVersion,
        List<String> serverArguments,
        Optional<PlatformEntry> platform) {

    public LaunchRequest {
        Objects.requireNonNull(serverDirectory, "serverDirectory");
        Objects.requireNonNull(minecraftVersion, "minecraftVersion");
        Objects.requireNonNull(neoForgeVersion, "neoForgeVersion");
        serverArguments = List.copyOf(serverArguments);
        Objects.requireNonNull(platform, "platform");
    }

    /**
     * The Eris platform as FML sees it: a Maven repository root and the coordinate of the platform
     * mod inside it (passed to FML as {@code --fml.mavenRoots} and {@code --fml.mods}).
     */
    public record PlatformEntry(Path mavenRoot, String coordinate) {
        public PlatformEntry {
            Objects.requireNonNull(mavenRoot, "mavenRoot");
            Objects.requireNonNull(coordinate, "coordinate");
        }
    }
}
