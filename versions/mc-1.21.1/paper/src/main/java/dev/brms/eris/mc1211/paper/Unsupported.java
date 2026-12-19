// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

/** Builds the error thrown by every generated stub method. */
public final class Unsupported {

    private Unsupported() {}

    /** An {@link UnsupportedOperationException} naming the Paper API method that Eris lacks. */
    public static UnsupportedOperationException method(String signature) {
        return new UnsupportedOperationException(
                signature + " is not implemented in Eris (Paper API 1.21.1 binding)");
    }
}
