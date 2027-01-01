// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.CampfireCook;
import dev.brms.eris.bridge.Compost;
import dev.brms.eris.bridge.CookStart;
import dev.brms.eris.bridge.CrafterCraft;
import dev.brms.eris.bridge.DispenseArmor;
import dev.brms.eris.bridge.DispenseLoot;
import dev.brms.eris.bridge.FailedDispense;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.MachineBlockHooks;
import dev.brms.eris.bridge.PreDispense;
import dev.brms.eris.bridge.VaultDisplay;

/**
 * {@link MachineBlockHooks} of this platform: each family of machines has a class of its own, and
 * this one only hands their hook points out (ADR-071 tracks I5 and I7).
 */
final class ErisMachineBlockHooks implements MachineBlockHooks {

    private final ErisDispenseHooks dispense;

    private final ErisCookingHooks cooking;

    ErisMachineBlockHooks(ErisDispenseHooks dispense, ErisCookingHooks cooking) {
        this.dispense = dispense;
        this.cooking = cooking;
    }

    @Override
    public HookPoint<PreDispense> preDispense() {
        return dispense.preDispense();
    }

    @Override
    public HookPoint<FailedDispense> failedDispense() {
        return dispense.failedDispense();
    }

    @Override
    public HookPoint<DispenseArmor> dispenseArmor() {
        return dispense.dispenseArmor();
    }

    @Override
    public HookPoint<DispenseLoot> dispenseLoot() {
        return dispense.dispenseLoot();
    }

    @Override
    public HookPoint<VaultDisplay> vaultDisplay() {
        return dispense.vaultDisplay();
    }

    @Override
    public HookPoint<Compost> compost() {
        return cooking.compost();
    }

    @Override
    public HookPoint<CookStart> cookStart() {
        return cooking.cookStart();
    }

    @Override
    public HookPoint<CampfireCook> campfireCook() {
        return cooking.campfireCooked();
    }

    @Override
    public HookPoint<CrafterCraft> crafter() {
        return cooking.crafter();
    }
}
