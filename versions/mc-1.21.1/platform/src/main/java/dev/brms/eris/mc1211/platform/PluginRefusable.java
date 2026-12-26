// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

/** Carried by every {@code Entity}: whether a plugin refused its spawn. */
public interface PluginRefusable {

    boolean eris$pluginRefused();

    void eris$pluginRefused(boolean refused);
}
