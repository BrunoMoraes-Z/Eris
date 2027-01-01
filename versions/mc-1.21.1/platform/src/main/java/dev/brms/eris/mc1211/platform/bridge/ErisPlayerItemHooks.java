// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.ItemBreak;
import dev.brms.eris.bridge.ItemCooldown;
import dev.brms.eris.bridge.ItemDamage;
import dev.brms.eris.bridge.ItemUseHooks;
import dev.brms.eris.bridge.Riptide;
import dev.brms.eris.bridge.ShieldDisable;

/**
 * The one {@link ItemUseHooks} of the platform: it only hands each hook to the class of its track.
 */
final class ErisPlayerItemHooks implements ItemUseHooks {

    private final ErisGameBridge bridge;

    ErisPlayerItemHooks(ErisGameBridge bridge) {
        this.bridge = bridge;
    }

    // ADR-071 track I2: wear.

    @Override
    public HookPoint<ItemDamage> itemDamage() {
        return bridge.wear().itemDamage();
    }

    @Override
    public HookPoint<ItemBreak> itemBreak() {
        return bridge.wear().itemBreak();
    }

    @Override
    public HookPoint<ItemCooldown> cooldown() {
        return bridge.wear().cooldown();
    }

    @Override
    public HookPoint<ShieldDisable> shieldDisable() {
        return bridge.wear().shieldDisable();
    }

    @Override
    public HookPoint<Riptide> riptide() {
        return bridge.wear().riptide();
    }
}
