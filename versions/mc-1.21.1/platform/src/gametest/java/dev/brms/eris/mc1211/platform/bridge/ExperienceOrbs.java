// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import net.minecraft.world.entity.ExperienceOrb;

/**
 * The experience an orb stands for. {@code ExperienceOrb.award} merges an orb into a nearby one of
 * the same value with chance 1/40 ({@code tryMergeToExisting}: a random draw against {@code id %
 * 40}) and keeps the pair as one orb with {@code count = 2}, while {@code getValue()} still reports
 * the value of one. A test that sums {@code getValue()} loses an orb of an amount like 2 (1 + 1), 5
 * (3 + 1 + 1) or 99 (73 + 17 + 7 + 1 + 1) about one run in forty: the intermittent failure of the
 * experience GameTests. The total is {@code value * count}.
 */
final class ExperienceOrbs {

    private static final java.lang.reflect.Field COUNT = countField();

    private ExperienceOrbs() {}

    /** The experience of one orb, merged orbs included. */
    static int total(ExperienceOrb orb) {
        try {
            return orb.getValue() * COUNT.getInt(orb);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("ExperienceOrb.count is not readable", e);
        }
    }

    private static java.lang.reflect.Field countField() {
        try {
            java.lang.reflect.Field field = ExperienceOrb.class.getDeclaredField("count");
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }
}
