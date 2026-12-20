// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * An opaque copy of a game stack, carried by an {@link ItemSnapshot} (ADR-020). The Paper binding
 * and plugins can hold and pass it on but must not look inside: the only way in is {@link
 * #nativeHandle()}, which the {@code nativeHandle} architecture rule restricts to {@code
 * versions/*}{@code /platform} and {@code versions/*}{@code /craftbukkit}. It prints as a fixed
 * word, never its content, and two origins are never equal, so an origin cannot leak into logs or
 * influence the equality of snapshots.
 */
public final class OpaqueOrigin {

    private final Object value;

    public OpaqueOrigin(Object value) {
        this.value = java.util.Objects.requireNonNull(value, "value");
    }

    /** The game stack copy; platform and CraftBukkit layer only (G3). */
    public Object nativeHandle() {
        return value;
    }

    @Override
    public String toString() {
        return "origin";
    }
}
