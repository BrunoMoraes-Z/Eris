// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Paper's {@code CraftAgeable} rules, and the facade classes that must answer with them. */
class AgeRulesTest {

    private final List<Integer> written = new ArrayList<>();

    @Test
    void anAnimalIsAnAdultFromAgeZero() {
        assertThat(AgeRules.isAdult(-1)).isFalse();
        assertThat(AgeRules.isAdult(0)).isTrue();
        assertThat(AgeRules.isAdult(6000)).isTrue();
    }

    @Test
    void theAgeIsWrittenOnlyWhenTheAnswerChanges() {
        AgeRules.setBaby(() -> -100, written::add);
        AgeRules.setAdult(() -> 6000, written::add);
        assertThat(written).isEmpty();

        AgeRules.setBaby(() -> 6000, written::add);
        AgeRules.setAdult(() -> -100, written::add);
        assertThat(written).containsExactly(-24000, 0);
    }

    @Test
    void aMonsterWithABabyFlagAnswersWithMinusOneOrZero() {
        assertThat(AgeRules.ageOfBabyFlag(true)).isEqualTo(-1);
        assertThat(AgeRules.ageOfBabyFlag(false)).isZero();
        assertThat(AgeRules.babyFlagOfAge(-24000)).isTrue();
        assertThat(AgeRules.babyFlagOfAge(0)).isFalse();
        assertThat(AgeRules.babyFlagOfAge(6000)).isFalse();
    }

    @Test
    void theAgeableChainsAnswerFromTheirOwnClass() throws Exception {
        assertThat(CraftAgeable.class).isAssignableFrom(CraftAnimals.class);
        for (Class<?> type : new Class<?>[] {CraftAgeable.class, CraftAgeableMonster.class}) {
            assertThat(org.bukkit.entity.Ageable.class).isAssignableFrom(type);
            for (java.lang.reflect.Method method :
                    new java.lang.reflect.Method[] {
                        type.getMethod("getAge"),
                        type.getMethod("setAge", int.class),
                        type.getMethod("isAdult"),
                        type.getMethod("setBaby"),
                        type.getMethod("setAdult")
                    }) {
                assertThat(method.getDeclaringClass()).as(method.getName()).isEqualTo(type);
            }
        }
        assertThat(CraftAnimals.class.getMethod("getAge").getDeclaringClass())
                .isEqualTo(CraftAgeable.class);
    }

    /** The generated Tameable base must not forward over what {@code CraftAnimals} answers. */
    @Test
    void aTameableAnswersWithTheAnimalMethods() throws Exception {
        for (String name : new String[] {"getAge", "isAdult", "setBaby", "setAdult"}) {
            assertThat(CraftTameable.class.getMethod(name).getDeclaringClass())
                    .as(name)
                    .isEqualTo(CraftAgeable.class);
        }
        assertThat(org.bukkit.entity.Tameable.class).isAssignableFrom(CraftTameable.class);
    }
}
