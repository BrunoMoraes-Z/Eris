// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

/**
 * The age rules of Paper 1.21.1's {@code CraftAgeable} (read with {@code javap -c}): an animal is
 * an adult from age 0 on, and {@code setBaby} and {@code setAdult} write the age only when the
 * answer would change, so a breeding cooldown (a positive age) and the growth already made (a
 * negative one) are kept.
 */
final class AgeRules {

    /** The age {@code setBaby} writes. */
    private static final int BABY_AGE = -24000;

    /** The cooldown {@code setBreed(false)} writes on an adult. */
    private static final int BREEDING_COOLDOWN = 6000;

    private AgeRules() {}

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

    static void setBreed(boolean breed, IntSupplier age, IntConsumer write) {
        if (breed) {
            write.accept(0);
        } else if (isAdult(age.getAsInt())) {
            write.accept(BREEDING_COOLDOWN);
        }
    }
}
