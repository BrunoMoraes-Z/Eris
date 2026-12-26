// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Optional;
import org.junit.jupiter.api.Test;

/** The payloads and default hook points of the vehicle contracts (ADR-062). */
class VehiclePayloadsTest {

    private static <T> T fake(Class<T> type) {
        return type.cast(
                java.lang.reflect.Proxy.newProxyInstance(
                        type.getClassLoader(),
                        new Class<?>[] {type},
                        (proxy, method, args) -> null));
    }

    @Test
    void theDamageIsEditableAndTheAttackerOptional() {
        VehicleDamage damage = new VehicleDamage(fake(EntityBridge.class), Optional.empty(), 1.5);
        damage.damage(3);
        assertThat(damage.damage()).isEqualTo(3);
        assertThat(damage.attacker()).isEmpty();
        assertThat(damage.cancelled()).isFalse();
    }

    @Test
    void aDismountThatMustHappenIgnoresACancel() {
        EntityBridge rider = fake(EntityBridge.class);
        EntityBridge mount = fake(EntityBridge.class);
        EntityDismount forced = new EntityDismount(rider, mount, false);
        forced.cancelled(true);
        assertThat(forced.cancelled()).isFalse();
        EntityDismount free = new EntityDismount(rider, mount, true);
        free.cancelled(true);
        assertThat(free.cancelled()).isTrue();
        free.cancelled(false);
        assertThat(free.cancelled()).isFalse();
    }

    @Test
    void anEggIsEditedOnlyByADifferentOutcome() {
        EggThrow egg =
                new EggThrow(
                        fake(PlayerBridge.class),
                        fake(EntityBridge.class),
                        true,
                        4,
                        "minecraft:chicken");
        egg.outcome(true, 4, "minecraft:chicken");
        assertThat(egg.edited()).isFalse();
        egg.outcome(false, 4, "minecraft:chicken");
        assertThat(egg.edited()).isTrue();
        assertThat(egg.hatching()).isFalse();
    }

    @Test
    void aMoveNeedsBothEnds() {
        assertThatThrownBy(() -> new VehicleMove(fake(EntityBridge.class), null, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void olderImplementationsNeverFireTheNewHooks() {
        VehicleHooks hooks = VehicleHooks.none();
        assertThat(hooks.damage().hasSubscribers()).isFalse();
        assertThat(hooks.destroy().hasSubscribers()).isFalse();
        assertThat(hooks.mount().hasSubscribers()).isFalse();
        assertThat(hooks.dismount().hasSubscribers()).isFalse();
        assertThat(hooks.move().hasSubscribers()).isFalse();
    }
}
