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

    /** While the saved ride of a joining player is restored. */
    void eris$restoring(boolean value);

    boolean eris$restoring();
}
