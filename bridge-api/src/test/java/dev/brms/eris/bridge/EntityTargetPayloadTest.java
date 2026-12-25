// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;
import org.junit.jupiter.api.Test;

/** The payload and the default hook point of the target contract (ADR-052). */
class EntityTargetPayloadTest {

    private static EntityBridge entity() {
        return (EntityBridge)
                java.lang.reflect.Proxy.newProxyInstance(
                        EntityBridge.class.getClassLoader(),
                        new Class<?>[] {EntityBridge.class},
                        (proxy, method, args) -> null);
    }

    @Test
    void aReplacedTargetIsReportedAsChangedAlsoWhenItIsRemoved() {
        EntityTarget target =
                new EntityTarget(entity(), Optional.of(entity()), EntityTarget.Reason.TEMPT);
        assertThat(target.target()).isPresent();
        assertThat(target.targetChanged()).isFalse();
        target.target(Optional.empty());
        assertThat(target.target()).isEmpty();
        assertThat(target.targetChanged()).isTrue();
    }

    @Test
    void aCancelIsNotAChangeOfTarget() {
        EntityTarget target =
                new EntityTarget(entity(), Optional.empty(), EntityTarget.Reason.TARGET_DIED);
        assertThat(target.cancelled()).isFalse();
        target.cancelled(true);
        assertThat(target.cancelled()).isTrue();
        assertThat(target.targetChanged()).isFalse();
    }

    @Test
    void anOlderImplementationNeverFiresTheHook() {
        assertThat(EntityStateHooks.none().target().hasSubscribers()).isFalse();
    }
}
