// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * One particle packet (ADR-066). Immutable, so a call from another thread can carry it to the
 * server thread.
 *
 * @param particleKey the particle type's registry key
 * @param data what the type needs
 * @param position the centre
 * @param count how many; with 0 the client makes one that moves along {@code offset}
 * @param offset the spread on each axis
 * @param extra the speed for most types
 * @param force show it from further away and past the client's particle setting
 */
public record ParticleBurst(
        String particleKey,
        ParticleData data,
        Vec3d position,
        int count,
        Vec3d offset,
        double extra,
        boolean force) {

    public ParticleBurst {
        Objects.requireNonNull(particleKey, "particleKey");
        Objects.requireNonNull(data, "data");
        Objects.requireNonNull(position, "position");
        Objects.requireNonNull(offset, "offset");
    }
}
