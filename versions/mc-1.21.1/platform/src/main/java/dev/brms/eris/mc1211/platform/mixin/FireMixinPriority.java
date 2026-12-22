// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

/**
 * The explicit Mixin priority of the ADR-039 fire hooks, above the default 1000 that mods use
 * (Supplementaries wraps the fire spread {@code setBlock} at 1000).
 *
 * <p>The chaining with such a wrap does not depend on it: MixinExtras decides a
 * {@code @WrapWithCondition} before any {@code @WrapOperation} of the same call is entered, seen
 * with the Eris priority both below and above the probe wraps ({@code
 * FireGameTests#spreadWrapOrder}). So a refused spread runs no mod wrapper, which may change the
 * target before it calls on.
 */
final class FireMixinPriority {

    static final int VALUE = 1_000_000;

    private FireMixinPriority() {}
}
