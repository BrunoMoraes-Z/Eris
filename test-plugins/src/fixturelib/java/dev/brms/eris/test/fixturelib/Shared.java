// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.test.fixturelib;

/** A class that a fixture plugin also ships: the plugin's copy must win in the plugin's loader. */
public final class Shared {

    public static final String WHO = "library";

    private Shared() {}
}
