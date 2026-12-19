// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.descriptor;

/** The {@code load} key of {@code plugin.yml}: when in the server start-up the plugin loads. */
public enum LoadStage {
    STARTUP,
    POSTWORLD
}
