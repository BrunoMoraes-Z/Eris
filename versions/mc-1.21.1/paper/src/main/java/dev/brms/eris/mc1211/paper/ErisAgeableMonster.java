// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import org.bukkit.entity.Ageable;

/**
 * The Ageable monsters: the zombies, the piglins and the zoglin. They only have a baby flag, and
 * Paper 1.21.1's {@code CraftZombie}, {@code CraftPiglinAbstract} and {@code CraftZoglin} (read
 * with {@code javap -c}) answer {@code Ageable} from it: the age is -1 or 0, a negative age makes a
 * baby, and the breeding and lock members do nothing.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal"}) // erased stubs inherited
public class ErisAgeableMonster extends ErisMonster implements Ageable {

    private final ErisServer server;
    private final LivingEntityBridge bridge;

    public ErisAgeableMonster(ErisServer server, LivingEntityBridge bridge) {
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
        AsyncGuard.run(server, "Ageable#setBaby", () -> bridge.setAge(-1));
    }

    @Override
    public void setAdult() {
        AsyncGuard.run(server, "Ageable#setAdult", () -> bridge.setAge(0));
    }

    @Override
    public boolean canBreed() {
        return false;
    }

    @Override
    public void setBreed(boolean breed) {}

    @Override
    public boolean getAgeLock() {
        return false;
    }

    @Override
    public void setAgeLock(boolean lock) {}
}
