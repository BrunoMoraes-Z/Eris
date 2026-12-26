// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

/** Duck interface added to {@code AbstractMinecart} by {@code AbstractMinecartMixin} (ADR-057). */
public interface MinecartSettingsCarrier {

    /** The settings, {@code null} until a plugin changed one. */
    MinecartSettings eris$minecartSettings();

    /** The settings, created on the first call. Server thread only. */
    MinecartSettings eris$createMinecartSettings();
}
