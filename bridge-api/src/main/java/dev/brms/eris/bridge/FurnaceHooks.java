// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Hook points of furnaces and brewing stands (ADR-070), reached through {@link
 * InventoryHooks#furnaces()}. All fire on the main thread.
 */
public interface FurnaceHooks {

    /** A furnace is about to burn a fuel. */
    @AnyThread
    default HookPoint<FurnaceBurn> burn() {
        return HookPoint.none();
    }

    /** A furnace is about to start cooking an item. */
    @AnyThread
    default HookPoint<FurnaceStart> startSmelt() {
        return HookPoint.none();
    }

    /** A furnace is about to finish cooking an item. */
    @AnyThread
    default HookPoint<FurnaceSmelt> smelt() {
        return HookPoint.none();
    }

    /** A player takes from a furnace output and gets experience. */
    @AnyThread
    default HookPoint<FurnaceExtract> extract() {
        return HookPoint.none();
    }

    /** A brewing stand is about to take a fuel. */
    @AnyThread
    default HookPoint<BrewFuel> brewFuel() {
        return HookPoint.none();
    }

    /** A brewing stand is about to finish brewing. */
    @AnyThread
    default HookPoint<Brew> brew() {
        return HookPoint.none();
    }

    /** The instance without any event. */
    @AnyThread
    static FurnaceHooks none() {
        return new FurnaceHooks() {};
    }
}
