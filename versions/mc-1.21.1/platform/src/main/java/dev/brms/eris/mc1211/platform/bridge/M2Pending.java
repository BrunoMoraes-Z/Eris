// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

/**
 * Marks bridge members of roadmap milestone M2 whose platform implementation is still to be written
 * (docs/PLUGIN-ROADMAP.md, M2). The contract exists in {@code bridge-api}; until the platform track
 * lands, the stub fails loudly with the member name instead of returning a wrong value. Delete this
 * class when the last stub is gone.
 */
final class M2Pending {

    private M2Pending() {}

    static UnsupportedOperationException of(String member) {
        return new UnsupportedOperationException("M2 platform implementation pending: " + member);
    }
}
