// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.test.fixturelib;

import dev.brms.eris.test.fixturelib.dep.FixtureDep;

/**
 * Fixture library (coordinates {@code dev.brms.eris.test:fixture-lib:1.0}); needs fixture-lib-dep.
 */
public final class FixtureLib {

    private FixtureLib() {}

    /** Names this library and its transitive dependency. */
    public static String describe() {
        return "fixture-lib 1.0 + " + FixtureDep.NAME;
    }

    /** What the library's own copy of {@link Shared} says: the library never sees a plugin's. */
    public static String sharedAsSeenByTheLibrary() {
        return Shared.WHO;
    }
}
