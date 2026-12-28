// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.world;

import java.util.Optional;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.dimension.LevelStem;

/**
 * What a plugin world takes from the running server (ADR-068).
 *
 * @param dimensions the server's own dimension of a key, with the generator it runs
 * @param gameTime the server's game time, the one value every world shares
 */
public record ServerContext(
        RegistryAccess registries,
        Function<ResourceKey<LevelStem>, Optional<LevelStem>> dimensions,
        Supplier<GameRules> gameRules,
        LongSupplier gameTime,
        WorldDataConfiguration dataConfiguration,
        GameType gameType) {

    public static ServerContext of(MinecraftServer server) {
        RegistryAccess registries = server.registryAccess();
        return new ServerContext(
                registries,
                key -> registries.registryOrThrow(Registries.LEVEL_STEM).getOptional(key),
                server::getGameRules,
                () -> server.getWorldData().overworldData().getGameTime(),
                server.getWorldData().getDataConfiguration(),
                server.getWorldData().getGameType());
    }
}
