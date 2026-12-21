// SPDX-License-Identifier: GPL-3.0-only

package com.destroystokyo.paper;

/**
 * A marker for the plugins the server admin listed in {@code [plugins] paper-identity} (ADR-035
 * item 2): the other class plugins load by name to decide that the server is Paper. Paper build 133
 * keeps it as an empty public class with a public constructor; so does this stub. The plugin loader
 * defines it from the {@code eris-gate-stubs} resource for a listed plugin only.
 */
public class PaperConfig {

    public PaperConfig() {}
}
