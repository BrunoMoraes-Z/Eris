// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisAgeable;
import dev.brms.eris.mc1211.paper.ErisLivingEntity;
import org.bukkit.craftbukkit.CraftServer;

/**
 * Paper's {@code CraftAgeable}: the Ageable creatures the game models as {@code AgeableMob} (a
 * villager, a wandering trader and, through {@link CraftAnimals}, every animal, a mod's too). The
 * behaviour is that of the binding's {@link ErisAgeable}, or of the subclass's Eris object.
 */
@SuppressWarnings({"unchecked", "deprecation"}) // erased stubs inherited from the binding
public class CraftAgeable extends CraftCreature implements org.bukkit.entity.Ageable {

    public CraftAgeable(CraftServer server, LivingEntityBridge bridge) {
        this(server, bridge, new ErisAgeable(server, bridge));
    }

    protected CraftAgeable(
            CraftServer server, LivingEntityBridge bridge, ErisLivingEntity delegate) {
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
