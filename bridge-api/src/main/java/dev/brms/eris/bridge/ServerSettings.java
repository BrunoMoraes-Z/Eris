// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * What the server was started with and plugins may read (ADR-072), mostly {@code
 * server.properties}.
 *
 * @param viewDistance the distance in chunks players are sent, now
 * @param simulationDistance the distance in chunks that ticks around players, now
 * @param worldType the {@code level-type}, as written in the file
 * @param generateStructures whether new chunks get structures
 * @param allowFlight whether flying players are not kicked
 * @param hardcore whether the worlds are hardcore
 * @param hideOnlinePlayers whether the server list does not name players
 * @param logIps whether addresses are written to the log
 * @param secureProfiles whether clients without a signed chat key are refused
 * @param acceptsTransfers whether clients may come from another server
 * @param maxWorldSize the {@code max-world-size}
 * @param enabledPacks the data packs enabled for a new world
 * @param disabledPacks the data packs disabled for a new world
 * @param resourcePack the server's own resource pack
 */
public record ServerSettings(
        int viewDistance,
        int simulationDistance,
        String worldType,
        boolean generateStructures,
        boolean allowFlight,
        boolean hardcore,
        boolean hideOnlinePlayers,
        boolean logIps,
        boolean secureProfiles,
        boolean acceptsTransfers,
        int maxWorldSize,
        List<String> enabledPacks,
        List<String> disabledPacks,
        Optional<ResourcePack> resourcePack) {

    /** The defaults of the game's own {@code server.properties}. */
    public static final ServerSettings DEFAULTS =
            new ServerSettings(
                    10,
                    10,
                    "minecraft:normal",
                    true,
                    false,
                    false,
                    false,
                    true,
                    true,
                    false,
                    29999984,
                    List.of("vanilla"),
                    List.of(),
                    Optional.empty());

    public ServerSettings {
        Objects.requireNonNull(worldType, "worldType");
        enabledPacks = List.copyOf(enabledPacks);
        disabledPacks = List.copyOf(disabledPacks);
        Objects.requireNonNull(resourcePack, "resourcePack");
    }
}
