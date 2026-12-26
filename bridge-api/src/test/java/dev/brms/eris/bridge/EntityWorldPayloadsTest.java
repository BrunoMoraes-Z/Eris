// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** The contracts of the entity world-change hooks (ADR-045). */
class EntityWorldPayloadsTest {

    private static final String WORLD = "minecraft:overworld";
    private static final BlockCoord AT = new BlockCoord(1, 64, 2);

    @Test
    void everyPayloadIsFinalCancellableAndDecidedAtTheSite() throws Exception {
        for (Class<?> type :
                List.of(EntityBlockChange.class, EntityBlockUse.class, EntityBlockForm.class)) {
            assertThat(Modifier.isFinal(type.getModifiers())).as(type.getSimpleName()).isTrue();
            assertThat(type.getMethod("cancelled").getReturnType()).isEqualTo(boolean.class);
            assertThat(type.getMethod("cancelled", boolean.class)).isNotNull();
            assertThat(Vetoable.class.isAssignableFrom(type)).as(type.getSimpleName()).isFalse();
        }
    }

    @Test
    void anOlderPlatformNeverFiresTheHooks() throws Exception {
        Method accessor = EntityHooks.class.getMethod("entityWorld");
        assertThat(accessor.isDefault()).isTrue();
        EntityHooks older =
                (EntityHooks)
                        Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {EntityHooks.class},
                                InvocationHandler::invokeDefault);
        EntityWorldHooks hooks = older.entityWorld();
        assertThat(hooks).isSameAs(EntityWorldHooks.none());
        for (HookPoint<?> hook :
                List.of(hooks.changeBlock(), hooks.useBlock(), hooks.formBlock())) {
            assertThat(hook).isSameAs(HookPoint.none());
        }
    }

    @Test
    void theNewStateOfAChangeIsReadOnceAndOnlyWhenAsked() {
        AtomicInteger reads = new AtomicInteger();
        EntityBlockChange change =
                new EntityBlockChange(
                        EntityBlockChange.Kind.CHANGE,
                        null,
                        WORLD,
                        AT,
                        () -> "minecraft:carrots[age=" + reads.incrementAndGet() + "]");
        change.cancelled(true);
        assertThat(change.cancelled()).isTrue();
        assertThat(reads).hasValue(0);
        assertThat(change.newState()).isEqualTo("minecraft:carrots[age=1]");
        assertThat(change.newState()).isEqualTo("minecraft:carrots[age=1]");
        assertThat(reads).hasValue(1);
    }

    @Test
    void aReplacedFormWinsWithoutReadingTheOriginal() {
        EntityBlockForm form =
                new EntityBlockForm(
                        null,
                        WORLD,
                        AT,
                        () -> {
                            throw new AssertionError("the original must not be read");
                        });
        assertThat(form.edited()).isFalse();
        form.newState("minecraft:snow[layers=2]");
        assertThat(form.edited()).isTrue();
        assertThat(form.newState()).isEqualTo("minecraft:snow[layers=2]");
        assertThatNullPointerException().isThrownBy(() -> form.newState(null));
    }

    @Test
    void aUseStartsAllowed() {
        EntityBlockUse use = new EntityBlockUse(null, WORLD, AT);
        assertThat(use.cancelled()).isFalse();
        use.cancelled(true);
        assertThat(use.cancelled()).isTrue();
    }
}
