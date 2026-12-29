// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A sound played to one player. Main thread; a handler must not retain the instance. */
public record LockSound(String key, String source, float volume, float pitch) {

    public LockSound {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(source, "source");
    }
}
