// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

/**
 * The members of {@code Ageable} for a wrapper that has the interface but no bridge method behind
 * it (no {@code bridge-api} age or baby state yet). The CraftBukkit facade answers them from the
 * game entity.
 */
@SuppressWarnings("deprecation") // the deprecated members of Ageable
public interface UnsupportedAgeableMembers extends org.bukkit.entity.Ageable {

    @Override
    default int getAge() {
        throw Unsupported.method("Ageable#getAge");
    }

    @Override
    default void setAge(int age) {
        throw Unsupported.method("Ageable#setAge");
    }

    @Override
    default void setAgeLock(boolean lock) {
        throw Unsupported.method("Ageable#setAgeLock");
    }

    @Override
    default boolean getAgeLock() {
        throw Unsupported.method("Ageable#getAgeLock");
    }

    @Override
    default void setBaby() {
        throw Unsupported.method("Ageable#setBaby");
    }

    @Override
    default void setAdult() {
        throw Unsupported.method("Ageable#setAdult");
    }

    @Override
    default boolean isAdult() {
        throw Unsupported.method("Ageable#isAdult");
    }

    @Override
    default boolean canBreed() {
        throw Unsupported.method("Ageable#canBreed");
    }

    @Override
    default void setBreed(boolean breed) {
        throw Unsupported.method("Ageable#setBreed");
    }
}
