// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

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

    ErisMachineBlockHooks(ErisDispenseHooks dispense) {
        this.dispense = dispense;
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
}
