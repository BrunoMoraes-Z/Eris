// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import io.papermc.paper.ServerBuildInfo;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.OptionalInt;
import net.kyori.adventure.key.Key;

/**
 * The {@link ServerBuildInfo} service: Bukkit prints it when the server singleton is set, and
 * {@code Server#getVersion()} is derived from it exactly as Paper does.
 *
 * <p>The string shape is Paper's ({@code ServerBuildInfoImpl#asString} in the "Expose server build
 * information" patch, present from the 1.21.1 line to ver/1.21.4): {@code <minecraft id>-<build
 * number or DEV>[-<git branch>@][<git commit>] [(<build time>)]}. Plugins that parse the version
 * (update checkers, PaperLib-style helpers) therefore get the layout they expect. The brand stays
 * "Eris", and the identity of the Eris build travels in the commit slot as a token without hyphens,
 * so a plugin that splits on {@code -} still finds the Minecraft id first.
 */
public final class ErisServerBuildInfo implements ServerBuildInfo {

    static final Key BRAND_ID = Key.key("eris", "eris");

    private static final Instant BOOT_TIME = Instant.now();
    private static final String MINECRAFT_ID = "1.21.1";

    private static volatile String commitToken = "eris";

    /** Records the Eris build for the commit slot; called once when the server is created. */
    static void identify(String erisVersion) {
        commitToken = "eris" + erisVersion.replaceAll("[^A-Za-z0-9.]", "");
    }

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
        return MINECRAFT_ID;
    }

    @Override
    public String minecraftVersionName() {
        return MINECRAFT_ID;
    }

    @Override
    public OptionalInt buildNumber() {
        return OptionalInt.empty();
    }

    @Override
    public Instant buildTime() {
        return BOOT_TIME;
    }

    @Override
    public Optional<String> gitBranch() {
        return Optional.empty();
    }

    @Override
    public Optional<String> gitCommit() {
        return Optional.of(commitToken);
    }

    @Override
    public String asString(StringRepresentation representation) {
        StringBuilder sb = new StringBuilder(MINECRAFT_ID).append("-");
        sb.append(buildNumber().isPresent() ? String.valueOf(buildNumber().getAsInt()) : "DEV");
        sb.append('-').append(commitToken);
        if (representation == StringRepresentation.VERSION_FULL) {
            sb.append(" (").append(BOOT_TIME.truncatedTo(ChronoUnit.SECONDS)).append(')');
        }
        return sb.toString();
    }
}
