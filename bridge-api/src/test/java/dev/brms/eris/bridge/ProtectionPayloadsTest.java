// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** The contracts of the world-protection hooks (ADR-039). */
class ProtectionPayloadsTest {

    private static final BlockCoord AT = new BlockCoord(1, 64, 2);
    private static final BlockCoord FROM = new BlockCoord(1, 64, 3);

    private static final List<Class<?>> PAYLOADS =
            List.of(
                    BlockIgnite.class,
                    BlockBurn.class,
                    BlockSpread.class,
                    BlockForm.class,
                    BlockFlow.class,
                    PlayerBucket.class,
                    PlayerCommand.class,
                    InventoryMove.class,
                    InventoryPickup.class,
                    HangingPlace.class,
                    HangingBreak.class,
                    ObjectDamage.class);

    @Test
    void everyPayloadIsFinalCancellableAndDecidedAtTheSite() throws Exception {
        for (Class<?> type : PAYLOADS) {
            assertThat(Modifier.isFinal(type.getModifiers())).as(type.getSimpleName()).isTrue();
            assertThat(type.getMethod("cancelled").getReturnType()).isEqualTo(boolean.class);
            assertThat(type.getMethod("cancelled", boolean.class)).isNotNull();
            // Fired after every mod decided, so there is no mod-cancelled variant to deliver.
            assertThat(Vetoable.class.isAssignableFrom(type)).as(type.getSimpleName()).isFalse();
        }
    }

    @Test
    void aPayloadStartsAllowedAndAPluginMayCancelAndUncancel() {
        BlockFlow flow = new BlockFlow("minecraft:overworld", FROM, BlockSide.NORTH);
        assertThat(flow.cancelled()).isFalse();
        flow.cancelled(true);
        assertThat(flow.cancelled()).isTrue();
        flow.cancelled(false);
        assertThat(flow.cancelled()).isFalse();
    }

    @Test
    void theHooksOfAnOlderImplementationNeverFire() throws Exception {
        List<Method> added =
                List.of(
                        BlockHooks.class.getMethod("ignite"),
                        BlockHooks.class.getMethod("burn"),
                        BlockHooks.class.getMethod("spread"),
                        BlockHooks.class.getMethod("form"),
                        BlockHooks.class.getMethod("flow"),
                        InventoryHooks.class.getMethod("moveItem"),
                        InventoryHooks.class.getMethod("pickupItem"),
                        EntityHooks.class.getMethod("hangingPlace"),
                        EntityHooks.class.getMethod("hangingBreak"),
                        EntityHooks.class.getMethod("objectDamage"),
                        PlayerHooks.class.getMethod("bucket"),
                        PlayerHooks.class.getMethod("command"));
        for (Method method : added) {
            assertThat(method.isDefault()).as(method.getName()).isTrue();
            assertThat(method.isAnnotationPresent(AnyThread.class)).as(method.getName()).isTrue();
            Object hooks =
                    java.lang.reflect.Proxy.newProxyInstance(
                            getClass().getClassLoader(),
                            new Class<?>[] {method.getDeclaringClass()},
                            java.lang.reflect.InvocationHandler::invokeDefault);
            assertThat(method.invoke(hooks)).as(method.getName()).isSameAs(HookPoint.none());
        }
    }

    @Test
    void theNewStateOfASpreadIsReadOnceAndOnlyWhenAsked() {
        AtomicInteger reads = new AtomicInteger();
        BlockSpread spread =
                new BlockSpread(
                        "minecraft:overworld",
                        AT,
                        FROM,
                        () -> "minecraft:fire[age=" + reads.incrementAndGet() + "]");
        spread.cancelled(true);
        assertThat(spread.edited()).isFalse();
        assertThat(reads).hasValue(0);
        assertThat(spread.newState()).isEqualTo("minecraft:fire[age=1]");
        assertThat(spread.newState()).isEqualTo("minecraft:fire[age=1]");
        assertThat(reads).hasValue(1);
        assertThat(spread.edited()).isFalse();
    }

    @Test
    void aReplacedStateWinsWithoutReadingTheOriginal() {
        BlockForm form =
                new BlockForm(
                        "minecraft:overworld",
                        AT,
                        () -> {
                            throw new AssertionError("the original must not be read");
                        });
        form.newState("minecraft:obsidian");
        assertThat(form.edited()).isTrue();
        assertThat(form.newState()).isEqualTo("minecraft:obsidian");
        assertThatNullPointerException().isThrownBy(() -> form.newState(null));
    }

    @Test
    void theMovedItemIsReadOnceAndTheInitiatorFollowsTheDirection() {
        AtomicInteger reads = new AtomicInteger();
        ItemEndpoint hopper =
                new ItemEndpoint.Block(new BlockRef("minecraft:overworld", AT), Optional.empty());
        ItemEndpoint machine =
                new ItemEndpoint.Block(new BlockRef("minecraft:overworld", FROM), Optional.empty());
        InventoryMove push =
                new InventoryMove(
                        hopper,
                        machine,
                        true,
                        () -> {
                            reads.incrementAndGet();
                            return ItemSnapshot.of("minecraft:stone", 1);
                        });
        assertThat(push.initiator()).isSameAs(hopper);
        assertThat(reads).hasValue(0);
        assertThat(push.item()).isSameAs(push.item());
        assertThat(reads).hasValue(1);
        InventoryMove pull = new InventoryMove(machine, hopper, false, push::item);
        assertThat(pull.initiator()).isSameAs(hopper);
    }

    @Test
    void aCommandIsEditedOnlyWhenItsTextChanged() {
        PlayerCommand command = new PlayerCommand(null, "/home");
        assertThat(command.edited()).isFalse();
        command.message("/home");
        assertThat(command.edited()).isFalse();
        command.message("/spawn");
        assertThat(command.edited()).isTrue();
        assertThat(command.message()).isEqualTo("/spawn");
        assertThatNullPointerException().isThrownBy(() -> command.message(null));
    }

    @Test
    void theCausesAreBukkitNames() {
        assertThat(Arrays.stream(BlockIgnite.Cause.values()).map(Enum::name))
                .containsExactly(
                        "LAVA", "FLINT_AND_STEEL", "SPREAD", "LIGHTNING", "FIREBALL", "EXPLOSION");
        assertThat(Arrays.stream(HangingBreak.Cause.values()).map(Enum::name))
                .containsExactly("ENTITY", "EXPLOSION", "OBSTRUCTION", "PHYSICS", "DEFAULT");
    }
}
