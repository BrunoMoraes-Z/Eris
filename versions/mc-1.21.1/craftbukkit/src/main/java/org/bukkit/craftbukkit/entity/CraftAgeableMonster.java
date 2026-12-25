// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.Unsupported;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Zoglin;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.monster.piglin.AbstractPiglin;
import org.bukkit.craftbukkit.CraftServer;

/**
 * The Ageable monsters. None is an {@code AgeableMob} in the game: each has its own baby flag, and
 * Paper 1.21.1's {@code CraftZombie}, {@code CraftPiglinAbstract} and {@code CraftZoglin} (read
 * with {@code javap -c}) answer {@code Ageable} from it: the age is -1 for a baby and 0 otherwise,
 * and a negative age makes a baby. Paper has no shared class for the three; the age lock and the
 * breeding members are not implemented.
 */
@SuppressWarnings({"unchecked", "deprecation"}) // erased stubs inherited from the binding
public class CraftAgeableMonster extends CraftMonster implements org.bukkit.entity.Ageable {

    public CraftAgeableMonster(CraftServer server, LivingEntityBridge bridge) {
        super(server, bridge);
    }

    protected CraftAgeableMonster(
            CraftServer server,
            LivingEntityBridge bridge,
            dev.brms.eris.mc1211.paper.ErisLivingEntity delegate) {
        super(server, bridge, delegate);
    }

    private boolean baby() {
        LivingEntity handle = getHandle();
        if (handle instanceof Zombie zombie) {
            return zombie.isBaby();
        }
        if (handle instanceof AbstractPiglin piglin) {
            return piglin.isBaby();
        }
        if (handle instanceof Zoglin zoglin) {
            return zoglin.isBaby();
        }
        throw noBabyFlag(handle);
    }

    private void writeBaby(boolean baby) {
        LivingEntity handle = getHandle();
        if (handle instanceof Zombie zombie) {
            zombie.setBaby(baby);
        } else if (handle instanceof AbstractPiglin piglin) {
            piglin.setBaby(baby);
        } else if (handle instanceof Zoglin zoglin) {
            zoglin.setBaby(baby);
        } else {
            throw noBabyFlag(handle);
        }
    }

    private static UnsupportedOperationException noBabyFlag(LivingEntity handle) {
        return new UnsupportedOperationException(
                "Ageable is not implemented in Eris for " + handle.getClass().getName());
    }

    @Override
    public int getAge() {
        return AgeRules.ageOfBabyFlag(baby());
    }

    @Override
    public void setAge(int age) {
        onServerThread("Ageable#setAge", () -> writeBaby(AgeRules.babyFlagOfAge(age)));
    }

    @Override
    public boolean isAdult() {
        return !baby();
    }

    @Override
    public void setBaby() {
        onServerThread("Ageable#setBaby", () -> writeBaby(true));
    }

    @Override
    public void setAdult() {
        onServerThread("Ageable#setAdult", () -> writeBaby(false));
    }

    @Override
    public void setAgeLock(boolean lock) {
        throw Unsupported.method("Ageable#setAgeLock");
    }

    @Override
    public boolean getAgeLock() {
        throw Unsupported.method("Ageable#getAgeLock");
    }

    @Override
    public boolean canBreed() {
        throw Unsupported.method("Ageable#canBreed");
    }

    @Override
    public void setBreed(boolean breed) {
        throw Unsupported.method("Ageable#setBreed");
    }
}
