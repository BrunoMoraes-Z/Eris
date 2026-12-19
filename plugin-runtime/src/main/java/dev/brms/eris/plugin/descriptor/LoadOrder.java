// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.descriptor;

/**
 * Where a dependency loads relative to the plugin that declares it, with Paper's vocabulary for
 * {@code paper-plugin.yml}: {@code BEFORE} loads the dependency first, {@code AFTER} loads it after
 * the declaring plugin, {@code OMIT} imposes no order.
 */
public enum LoadOrder {
    BEFORE,
    AFTER,
    OMIT
}
