// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

/**
 * The Mixin priority of the ADR-030 movement gates. MixinExtras nests {@code @WrapMethod} by
 * priority: the higher the number, the further out the wrapper (verified in 21.1.268 with the
 * {@code OrderProbe} fixture, see {@code MoveGameTests#wrapOrder}). The gates take a value above
 * the default 1000 that mods use, so a mod's wrapper of the same method runs inside the gate, and
 * the plugin's veto means the mod's wrapper never runs.
 */
final class MoveMixinPriority {

    static final int VALUE = 1_000_000;

    private MoveMixinPriority() {}
}
