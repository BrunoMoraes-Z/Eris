// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

/**
 * The baby and adult rules of Paper 1.21.1's {@code CraftAgeable} (read with {@code javap -c}): an
 * animal is an adult from age 0 on, and the age is only written when the answer would change, so a
 * breeding cooldown (a positive age) and the growth already made (a negative one) are kept.
 */
final class AgeRules {

    /** The age {@code setBaby} writes. */
    private static final int BABY_AGE = -24000;

    private AgeRules() {}

    /** The age of a monster that only has a baby flag. */
    static int ageOfBabyFlag(boolean baby) {
        return baby ? -1 : 0;
    }

    static boolean babyFlagOfAge(int age) {
        return age < 0;
    }

    static boolean isAdult(int age) {
        return age >= 0;
    }

    static void setBaby(IntSupplier age, IntConsumer write) {
        if (isAdult(age.getAsInt())) {
            write.accept(BABY_AGE);
        }
    }

    static void setAdult(IntSupplier age, IntConsumer write) {
        if (!isAdult(age.getAsInt())) {
            write.accept(0);
        }
    }
}
