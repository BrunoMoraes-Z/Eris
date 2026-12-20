// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.remap;

import java.nio.file.Path;
import java.util.Optional;

/**
 * Where the merged Mojang and Spigot mapping file comes from (ADR-017, owner decision 5).
 *
 * <p>// ADR-017 L1-a: stand-in with the signature the ADR gives. Track L1-a owns the real contract
 * (a {@code bridge-api} interface whose bootstrap implementation downloads and verifies the file);
 * this copy is swapped for it without touching the callers.
 *
 * <p>The call blocks and may download about 50 MB, so the remap stage calls it only when a plugin
 * actually needs remapping, and at most once per server start.
 */
public interface MappingsProvider {

    /**
     * @return the verified {@code reobf.tiny}, or empty when it could not be obtained (the reason
     *     is the provider's to log)
     */
    Optional<Path> reobfTiny();
}
