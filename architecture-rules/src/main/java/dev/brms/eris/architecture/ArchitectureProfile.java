// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.architecture;

/** Which set of rules applies to a module, decided by where the module lives in the repository. */
public enum ArchitectureProfile {
    /** Every module outside {@code versions/}: no Minecraft, NeoForge, Paper or Bukkit imports. */
    CORE,
    /**
     * Modules under {@code versions/}: may touch game and platform classes (finer rules come
     * later).
     */
    VERSIONED
}
