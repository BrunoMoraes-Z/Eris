// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** Handle returned by every registration; closing it undoes the registration. */
@AnyThread
public interface Subscription extends AutoCloseable {

    /** Removes the registration. Idempotent. Does not throw. */
    @Override
    void close();
}
