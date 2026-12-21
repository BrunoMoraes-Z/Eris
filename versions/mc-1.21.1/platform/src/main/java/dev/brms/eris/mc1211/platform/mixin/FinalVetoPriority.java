// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

/**
 * The Mixin priority of the ADR-031 wraps around {@code IEventBus.post}. MixinExtras nests
 * {@code @WrapOperation}s of one call by priority: the higher the number, the further out the
 * wrapper. The wraps take the same high value as the ADR-030 movement gates, so a mod's own wrap of
 * the same post call sits inside Eris's and the plugin verdict is re-applied after it, not before.
 */
final class FinalVetoPriority {

    static final int VALUE = 1_000_000;

    /** The {@code IEventBus.post(Event)} call every wrap targets (verified in the 21.1.268 jar). */
    static final String POST =
            "Lnet/neoforged/bus/api/IEventBus;post(Lnet/neoforged/bus/api/Event;)Lnet/neoforged/bus/api/Event;";

    private FinalVetoPriority() {}
}
