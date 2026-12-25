// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** The facade classes answer with the binding's persistent data container (ADR-019). */
class EntityDataFacadeTest {

    @Test
    void noFacadeEntityAnswersWithAnUnsupportedStub() throws Exception {
        for (Class<?> type :
                new Class<?>[] {CraftEntity.class, CraftLivingEntity.class, CraftPlayer.class}) {
            assertThat(type.getMethod("getPersistentDataContainer").getDeclaringClass().getName())
                    .as(type.getSimpleName())
                    .doesNotContain("Unsupported");
        }
    }
}
