// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Everything a {@link ServerLauncher} needs to start a prepared server.
 *
 * @param serverDirectory the prepared server directory (contains {@code libraries/})
 * @param minecraftVersion the Minecraft version, for example {@code 1.21.1}
 * @param neoForgeVersion the exact NeoForge version installed, for example {@code 21.1.268}
 * @param serverArguments arguments for the Minecraft server itself, for example {@code nogui}
 * @param platforms the mods Eris adds to FML's discovery (the Eris platform, and the bundled spark
 *     when it is offered, ADR-021); empty to start official NeoForge only
 * @param reobfTiny the lazy source of the Spigot plugin mappings (ADR-017 Amendment A). Blocking,
 *     called at most once per boot on first need, never throws (failure is {@code Optional.empty()}
 *     after the reason was logged), safe from any thread. Never null; {@link #NO_MAPPINGS} when the
 *     release pins none
 */
public record LaunchRequest(
        Path serverDirectory,
        String minecraftVersion,
        String neoForgeVersion,
        List<String> serverArguments,
        List<PlatformEntry> platforms,
        Supplier<Optional<Path>> reobfTiny) {

    /** The default {@code reobfTiny}: no mappings. The launcher publishes nothing for it. */
    public static final Supplier<Optional<Path>> NO_MAPPINGS = Optional::empty;

    /** A request without a mappings source. */
    public LaunchRequest(
            Path serverDirectory,
            String minecraftVersion,
            String neoForgeVersion,
            List<String> serverArguments,
            List<PlatformEntry> platforms) {
        this(
                serverDirectory,
                minecraftVersion,
                neoForgeVersion,
                serverArguments,
                platforms,
                NO_MAPPINGS);
    }

    public LaunchRequest {
        Objects.requireNonNull(serverDirectory, "serverDirectory");
        Objects.requireNonNull(minecraftVersion, "minecraftVersion");
        Objects.requireNonNull(neoForgeVersion, "neoForgeVersion");
        serverArguments = List.copyOf(serverArguments);
        platforms = List.copyOf(platforms);
        Objects.requireNonNull(reobfTiny, "reobfTiny");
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
