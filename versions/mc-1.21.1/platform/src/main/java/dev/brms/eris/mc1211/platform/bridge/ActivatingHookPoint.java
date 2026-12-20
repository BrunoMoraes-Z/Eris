// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.Subscription;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * A hook point that tells its owner when it gains its first subscriber and loses its last, so the
 * platform installs a NeoForge listener (or a Mixin handler) only while a plugin listens: with
 * none, the game's event bus does not even call Eris (ADR-020, ADR-008).
 */
final class ActivatingHookPoint<E> implements HookPoint<E> {

    private final SimpleHookPoint<E> inner;
    private final Runnable onChange;

    ActivatingHookPoint(SimpleHookPoint<E> inner, Runnable onChange) {
        this.inner = inner;
        this.onChange = onChange;
    }

    SimpleHookPoint<E> inner() {
        return inner;
    }

    @Override
    public Subscription subscribe(Consumer<? super E> handler, BooleanSupplier wantsCancelled) {
        Subscription subscription = inner.subscribe(handler, wantsCancelled);
        onChange.run();
        return () -> {
            subscription.close();
            onChange.run();
        };
    }

    @Override
    public boolean hasSubscribers() {
        return inner.hasSubscribers();
    }

    @Override
    public boolean wantsCancelled() {
        return inner.wantsCancelled();
    }
}
