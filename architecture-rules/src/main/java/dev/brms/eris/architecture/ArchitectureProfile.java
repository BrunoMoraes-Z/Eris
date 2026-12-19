// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.architecture;

/** Which set of rules applies to a module, decided by where the module lives in the repository. */
public enum ArchitectureProfile {
    /**
     * Every module outside {@code versions/} that is not a bootstrap module: no Minecraft,
     * NeoForge, Paper or Bukkit imports, no {@code dev.brms.eris.mc*} and no {@code
     * dev.brms.eris.bootstrap} imports.
     */
    CORE,
    /**
     * {@code bootstrap} and {@code bootstrap-core}: like {@link #CORE}, but they own {@code
     * dev.brms.eris.bootstrap..} and may use it.
     */
    BOOTSTRAP,
    /**
     * Modules under {@code versions/} other than {@code boot} ({@code platform}, {@code paper}):
     * may touch game and platform classes, must not import {@code dev.brms.eris.bootstrap..}.
     */
    VERSIONED,
    /**
     * {@code versions/*}{@code /boot}: may touch the NeoForge boot mechanism and implements the
     * {@code bootstrap-core} port, so it may import {@code dev.brms.eris.bootstrap..}.
     */
    VERSIONED_BOOT
}
