// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Everything a {@link ServerLauncher} needs to start a prepared server.
 *
 * @param serverDirectory the prepared server directory (contains {@code libraries/})
 * @param minecraftVersion the Minecraft version, for example {@code 1.21.1}
 * @param neoForgeVersion the exact NeoForge version installed, for example {@code 21.1.268}
 * @param serverArguments arguments for the Minecraft server itself, for example {@code nogui}
 * @param platforms the mods Eris adds to FML's discovery (the Eris platform, and the bundled spark
 *     when it is offered, ADR-021); empty to start official NeoForge only
 */
public record LaunchRequest(
        Path serverDirectory,
        String minecraftVersion,
        String neoForgeVersion,
        List<String> serverArguments,
        List<PlatformEntry> platforms) {

    public LaunchRequest {
        Objects.requireNonNull(serverDirectory, "serverDirectory");
        Objects.requireNonNull(minecraftVersion, "minecraftVersion");
        Objects.requireNonNull(neoForgeVersion, "neoForgeVersion");
        serverArguments = List.copyOf(serverArguments);
        platforms = List.copyOf(platforms);
    }

    /**
     * A mod Eris adds as FML sees it: a Maven repository root and the coordinate of the mod inside
     * it (passed to FML as {@code --fml.mavenRoots} and {@code --fml.mods}).
     */
    public record PlatformEntry(Path mavenRoot, String coordinate) {
        public PlatformEntry {
            Objects.requireNonNull(mavenRoot, "mavenRoot");
            Objects.requireNonNull(coordinate, "coordinate");
        }
    }
}
