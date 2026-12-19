// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core.json;

/** The text is not valid JSON, or valid JSON of the wrong shape. */
public final class JsonException extends IllegalArgumentException {
    private static final long serialVersionUID = 1L;

    public JsonException(String message) {
        super(message);
    }
}
