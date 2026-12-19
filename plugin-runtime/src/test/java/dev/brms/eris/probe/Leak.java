// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.probe;

/** Present on the test class path and, packed into a jar, in the layer: the layer must win. */
public final class Leak {
    public static String where() {
        return Leak.class.getClassLoader().getName();
    }
}
