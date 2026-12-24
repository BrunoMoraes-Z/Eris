// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisLivingEntity;
import dev.brms.eris.mc1211.paper.UnsupportedAgeableMembers;
import net.minecraft.world.entity.AgeableMob;
import org.bukkit.craftbukkit.CraftServer;

/**
 * Paper's {@code CraftAgeable}: the Ageable creatures the game models as {@code AgeableMob} (a
 * villager, a wandering trader and, through {@link CraftAnimals}, every animal, a mod's too). The
 * age is read and written on the game entity; the plain Eris object cannot answer it (no bridge
 * method). The age lock and the breeding members are not implemented.
 */
@SuppressWarnings({"unchecked", "deprecation"}) // erased stubs inherited from the binding
public class CraftAgeable extends CraftCreature implements UnsupportedAgeableMembers {

    public CraftAgeable(CraftServer server, LivingEntityBridge bridge) {
        super(server, bridge);
    }

    protected CraftAgeable(
            CraftServer server, LivingEntityBridge bridge, ErisLivingEntity delegate) {
        super(server, bridge, delegate);
    }

    private AgeableMob ageableHandle() {
        return (AgeableMob) getHandle();
    }

    @Override
    public int getAge() {
        return ageableHandle().getAge();
    }

    @Override
    public void setAge(int age) {
        onServerThread("Ageable#setAge", () -> ageableHandle().setAge(age));
    }

    @Override
    public boolean isAdult() {
        return AgeRules.isAdult(getAge());
    }

    @Override
    public void setBaby() {
        onServerThread(
                "Ageable#setBaby",
                () -> AgeRules.setBaby(ageableHandle()::getAge, ageableHandle()::setAge));
    }

    @Override
    public void setAdult() {
        onServerThread(
                "Ageable#setAdult",
                () -> AgeRules.setAdult(ageableHandle()::getAge, ageableHandle()::setAge));
    }

    // Breedable declares these four again, so an animal needs them from a class.

    @Override
    public void setAgeLock(boolean lock) {
        UnsupportedAgeableMembers.super.setAgeLock(lock);
    }

    @Override
    public boolean getAgeLock() {
        return UnsupportedAgeableMembers.super.getAgeLock();
    }

    @Override
    public boolean canBreed() {
        return UnsupportedAgeableMembers.super.canBreed();
    }

    @Override
    public void setBreed(boolean breed) {
        UnsupportedAgeableMembers.super.setBreed(breed);
    }
}
