// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

/**
 * Duck interface added to {@code AbstractHorse} by {@code AbstractHorseMixin} (ADR-057 section 8):
 * the maximum domestication a plugin set, or the one read from the entity's data.
 */
public interface HorseTemperCarrier {

    /** Paper's key in the entity's data. */
    String KEY = "Bukkit.MaxDomestication";

    /** The stored maximum, 0 when unset. */
    int eris$maxTemper();

    /** Stores the maximum; 0 unsets it. Server thread only. */
    void eris$setMaxTemper(int max);
}
