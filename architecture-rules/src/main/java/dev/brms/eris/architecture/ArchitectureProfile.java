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
    VERSIONED_BOOT,
    /**
     * {@code versions/*}{@code /paper}: the Paper binding. May use the Paper API (and Brigadier,
     * which is part of it) but not Minecraft, NeoForge or the other version modules ({@code
     * platform}, {@code boot}); everything from the game comes through {@code bridge-api}.
     */
    PAPER_BINDING,
    /**
     * {@code versions/*}{@code /craftbukkit} (ADR-012): the CraftBukkit facade. May use the Paper
     * API and Minecraft, may call {@code nativeHandle()}, must not import {@code platform}, {@code
     * boot} or the bootstrap; its classes live under {@code dev.brms.eris} or {@code
     * org.bukkit.craftbukkit}.
     */
    CB_BINDING,
    /**
     * {@code test-plugins}: fixture plugins written against the Paper API only. No Minecraft, no
     * Eris internals.
     */
    PAPER_FIXTURE
}
