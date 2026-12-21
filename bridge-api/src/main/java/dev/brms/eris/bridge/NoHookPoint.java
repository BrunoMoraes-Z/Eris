// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** The shared never-subscribed hook point behind {@link HookPoint#none()}. */
final class NoHookPoint implements HookPoint<Object> {

    static final NoHookPoint INSTANCE = new NoHookPoint();

    private static final Subscription CLOSED = () -> {};

    private NoHookPoint() {}

    @Override
    public Subscription subscribe(Consumer<? super Object> handler, BooleanSupplier wants) {
        return CLOSED;
    }

    @Override
    public boolean wantsCancelled() {
        return false;
    }

    @Override
    public boolean hasSubscribers() {
        return false;
    }
}
