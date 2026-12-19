// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.descriptor;

/** A descriptor is missing, malformed or invalid. */
public final class DescriptorException extends Exception {

    private static final long serialVersionUID = 1L;

    public DescriptorException(String message) {
        super(message);
    }

    public DescriptorException(String message, Throwable cause) {
        super(message, cause);
    }
}
