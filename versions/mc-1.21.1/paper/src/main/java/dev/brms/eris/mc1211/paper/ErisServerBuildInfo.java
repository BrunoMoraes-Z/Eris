// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import io.papermc.paper.ServerBuildInfo;
import java.time.Instant;
import java.util.Optional;
import java.util.OptionalInt;
import net.kyori.adventure.key.Key;

/** The {@link ServerBuildInfo} service: Bukkit prints it when the server singleton is set. */
public final class ErisServerBuildInfo implements ServerBuildInfo {

    static final Key BRAND_ID = Key.key("eris", "eris");

    @Override
    public Key brandId() {
        return BRAND_ID;
    }

    @Override
    public boolean isBrandCompatible(Key brandId) {
        return brandId.equals(BRAND_ID) || brandId.equals(BRAND_PAPER_ID);
    }

    @Override
    public String brandName() {
        return "Eris";
    }

    @Override
    public String minecraftVersionId() {
        return "1.21.1";
    }

    @Override
    public String minecraftVersionName() {
        return "1.21.1";
    }

    @Override
    public OptionalInt buildNumber() {
        return OptionalInt.empty();
    }

    @Override
    public Instant buildTime() {
        return Instant.EPOCH;
    }

    @Override
    public Optional<String> gitBranch() {
        return Optional.empty();
    }

    @Override
    public Optional<String> gitCommit() {
        return Optional.empty();
    }

    @Override
    public String asString(StringRepresentation representation) {
        return "Eris (MC: 1.21.1)";
    }
}
