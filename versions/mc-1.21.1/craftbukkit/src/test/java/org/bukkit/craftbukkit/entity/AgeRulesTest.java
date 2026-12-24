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

    /** The generated Tameable base must not forward over what {@code CraftAnimals} answers. */
    @Test
    void aTameableAnswersWithTheAnimalMethods() throws Exception {
        for (String name : new String[] {"isAdult", "setBaby", "setAdult"}) {
            assertThat(CraftTameable.class.getMethod(name).getDeclaringClass())
                    .as(name)
                    .isEqualTo(CraftAnimals.class);
        }
        assertThat(org.bukkit.entity.Tameable.class).isAssignableFrom(CraftTameable.class);
    }
}
