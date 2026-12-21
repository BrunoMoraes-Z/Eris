// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

/**
 * A class loader superclass whose static initialiser has a visible side effect, for the test that
 * the {@code defineClass} hierarchy check does not initialise what it resolves.
 */
public class InitBase extends ClassLoader {

    static {
        System.setProperty("eris.test.initbase", "initialised");
    }

    protected InitBase() {}
}
