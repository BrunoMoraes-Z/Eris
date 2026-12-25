// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import org.bukkit.entity.Ageable;

/**
 * Paper's {@code CraftAgeable}: the creatures the game models as {@code AgeableMob} (a villager, a
 * wandering trader and, through {@link ErisAnimals} and {@link ErisTameable}, every animal). The
 * age lock is a field Paper adds to the game: here nothing is ever locked and locking is refused.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal"}) // erased stubs inherited
public class ErisAgeable extends ErisCreature implements Ageable {

    private final ErisServer server;
    private final LivingEntityBridge bridge;

    public ErisAgeable(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
        this.server = server;
        this.bridge = bridge;
    }

    @Override
    public int getAge() {
        return bridge.age();
    }

    @Override
    public void setAge(int age) {
        AsyncGuard.run(server, "Ageable#setAge", () -> bridge.setAge(age));
    }

    @Override
    public boolean isAdult() {
        return AgeRules.isAdult(getAge());
    }

    @Override
    public void setBaby() {
        AsyncGuard.run(
                server, "Ageable#setBaby", () -> AgeRules.setBaby(bridge::age, bridge::setAge));
    }

    @Override
    public void setAdult() {
        AsyncGuard.run(
                server, "Ageable#setAdult", () -> AgeRules.setAdult(bridge::age, bridge::setAge));
    }

    @Override
    public boolean canBreed() {
        return getAge() == 0;
    }

    @Override
    public void setBreed(boolean breed) {
        AsyncGuard.run(
                server,
                "Ageable#setBreed",
                () -> AgeRules.setBreed(breed, bridge::age, bridge::setAge));
    }

    @Override
    public boolean getAgeLock() {
        return false;
    }

    @Override
    public void setAgeLock(boolean lock) {
        if (lock) {
            throw Unsupported.method("Ageable#setAgeLock");
        }
    }
}
