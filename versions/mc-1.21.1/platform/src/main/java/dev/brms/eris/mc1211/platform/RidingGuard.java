// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

/**
 * The state of one entity's riding that decides whether plugins may refuse a change (ADR-062
 * section 3). Added to every entity by {@code EntityRidingMixin}; it lives on the entity, not in
 * statics, so that world generation riding entities off the server thread cannot disturb it.
 */
public interface RidingGuard {

    /** Inside {@code unRide}, {@code startRiding}'s own dismount or a logout: depth {@code +-1}. */
    void eris$forcedExit(int delta);

    boolean eris$exitForced();

    /** While the dismount handlers of this rider run. */
    void eris$dismounting(boolean value);

    boolean eris$dismounting();

    /** A plugin's refusal kept this rider on in the given server tick. */
    void eris$refused(int tick);

    /** How many refusals were honoured for this rider in the given server tick. */
    int eris$refusals(int tick);
}
