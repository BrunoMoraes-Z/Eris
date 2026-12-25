// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

/**
 * Duck interface added to {@code ServerLevel} by {@code ServerLevelPvpMixin} (ADR-058): the PvP
 * setting a plugin gave this dimension, over the server's rule. Never saved.
 */
public interface LevelPvpOverride {

    /** The plugin's setting, {@code null} while none was made and the server's rule applies. */
    Boolean eris$pvpOverride();

    void eris$pvpOverride(Boolean allowed);
}
