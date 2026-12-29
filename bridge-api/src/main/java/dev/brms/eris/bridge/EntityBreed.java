// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/** Two animals are about to have a child. Main thread; a handler must not retain the instance. */
public final class EntityBreed {

    private final LivingEntityBridge child;
    private final LivingEntityBridge mother;
    private final LivingEntityBridge father;
    private final Optional<LivingEntityBridge> breeder;
    private final Optional<ItemSnapshot> item;
    private int experience;
    private boolean cancelled;

    public EntityBreed(
            LivingEntityBridge child,
            LivingEntityBridge mother,
            LivingEntityBridge father,
            Optional<LivingEntityBridge> breeder,
            Optional<ItemSnapshot> item,
            int experience) {
        this.child = Objects.requireNonNull(child, "child");
        this.mother = Objects.requireNonNull(mother, "mother");
        this.father = Objects.requireNonNull(father, "father");
        this.breeder = Objects.requireNonNull(breeder, "breeder");
        this.item = Objects.requireNonNull(item, "item");
        this.experience = experience;
    }

    public LivingEntityBridge child() {
        return child;
    }

    public LivingEntityBridge mother() {
        return mother;
    }

    public LivingEntityBridge father() {
        return father;
    }

    public Optional<LivingEntityBridge> breeder() {
        return breeder;
    }

    public Optional<ItemSnapshot> item() {
        return item;
    }

    public int experience() {
        return experience;
    }

    /** Setting the current value changes nothing. Kept at 0 or more. */
    public void experience(int experience) {
        if (experience != this.experience) {
            this.experience = Math.max(0, experience);
        }
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
