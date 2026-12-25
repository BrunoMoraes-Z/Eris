// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;
import org.junit.jupiter.api.Test;

/** The payloads and default hook points of the entity state contracts (ADR-050). */
class EntityStatePayloadsTest {

    private static EntityBridge entity() {
        return (EntityBridge)
                java.lang.reflect.Proxy.newProxyInstance(
                        EntityBridge.class.getClassLoader(),
                        new Class<?>[] {EntityBridge.class},
                        (proxy, method, args) -> null);
    }

    @Test
    void combustFormsCarryTheirSourceAndTheDurationIsEditable() {
        EntityBridge victim = entity();
        EntityCombust lava = EntityCombust.byBlock(victim, Optional.empty(), 15);
        assertThat(lava.source()).isEqualTo(EntityCombust.Source.BLOCK);
        assertThat(lava.block()).isEmpty();
        assertThat(lava.combuster()).isEmpty();
        assertThat(EntityCombust.plain(victim, 8).source()).isEqualTo(EntityCombust.Source.PLAIN);
        EntityCombust burnt = EntityCombust.byEntity(victim, victim, 5);
        assertThat(burnt.source()).isEqualTo(EntityCombust.Source.ENTITY);
        assertThat(burnt.combuster()).isPresent();
        assertThat(burnt.cancelled()).isFalse();
        burnt.seconds(2.5f);
        assertThat(burnt.seconds()).isEqualTo(2.5f);
    }

    @Test
    void olderImplementationsNeverFireTheNewHooks() {
        EntityStateHooks hooks = EntityStateHooks.none();
        assertThat(hooks.combust().hasSubscribers()).isFalse();
        assertThat(hooks.tame().hasSubscribers()).isFalse();
        assertThat(hooks.convert().hasSubscribers()).isFalse();
        assertThat(hooks.creeperPower().hasSubscribers()).isFalse();
    }
}
