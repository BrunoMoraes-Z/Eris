// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisAgeableMonster;
import org.bukkit.craftbukkit.CraftServer;

/** The Ageable monsters; the behaviour is that of the binding's {@link ErisAgeableMonster}. */
@SuppressWarnings({"unchecked", "deprecation"}) // erased stubs inherited from the binding
public class CraftAgeableMonster extends CraftMonster implements org.bukkit.entity.Ageable {

    public CraftAgeableMonster(CraftServer server, LivingEntityBridge bridge) {
        super(server, bridge, new ErisAgeableMonster(server, bridge));
    }

    protected CraftAgeableMonster(
            CraftServer server,
            LivingEntityBridge bridge,
            dev.brms.eris.mc1211.paper.ErisLivingEntity delegate) {
        super(server, bridge, delegate);
    }

    private org.bukkit.entity.Ageable ageable() {
        return (org.bukkit.entity.Ageable) livingDelegate();
    }

    @Override
    public int getAge() {
        return ageable().getAge();
    }

    @Override
    public void setAge(int age) {
        ageable().setAge(age);
    }

    @Override
    public boolean isAdult() {
        return ageable().isAdult();
    }

    @Override
    public void setBaby() {
        ageable().setBaby();
    }

    @Override
    public void setAdult() {
        ageable().setAdult();
    }

    @Override
    public void setAgeLock(boolean lock) {
        ageable().setAgeLock(lock);
    }

    @Override
    public boolean getAgeLock() {
        return ageable().getAgeLock();
    }

    @Override
    public boolean canBreed() {
        return ageable().canBreed();
    }

    @Override
    public void setBreed(boolean breed) {
        ageable().setBreed(breed);
    }
}
