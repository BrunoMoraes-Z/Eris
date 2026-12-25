// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/** The contracts of the player action hooks (ADR-043). */
class PlayerActionPayloadsTest {

    private static final BlockRef BED =
            new BlockRef("minecraft:overworld", new BlockCoord(1, 64, 2));

    private static final PlayerBridge PLAYER = stub(PlayerBridge.class);

    private static <T> T stub(Class<T> type) {
        InvocationHandler identityOnly =
                (proxy, method, args) ->
                        switch (method.getName()) {
                            case "equals" -> proxy == args[0];
                            case "hashCode" -> System.identityHashCode(proxy);
                            case "toString" -> type.getSimpleName();
                            default -> throw new UnsupportedOperationException(method.getName());
                        };
        return type.cast(
                Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, identityOnly));
    }

    private static Supplier<ItemSnapshot> counting(AtomicInteger reads, String key) {
        return () -> {
            reads.incrementAndGet();
            return ItemSnapshot.of(key, 1);
        };
    }

    @Test
    void everyPayloadIsFinalAndDecidedAtTheSite() {
        for (Class<?> type :
                List.of(
                        GameModeChange.class,
                        FoodChange.class,
                        HealthRegain.class,
                        ItemConsume.class,
                        BedEnter.class,
                        BedLeave.class,
                        EntityShear.class,
                        PlayerFish.class)) {
            assertThat(Modifier.isFinal(type.getModifiers())).as(type.getSimpleName()).isTrue();
            assertThat(Vetoable.class.isAssignableFrom(type)).as(type.getSimpleName()).isFalse();
        }
    }

    @Test
    void theHooksDefaultToNeverFiring() throws Exception {
        List<Method> added = new ArrayList<>();
        for (String name :
                List.of(
                        "gameModeChange",
                        "foodChange",
                        "consume",
                        "bedEnter",
                        "bedLeave",
                        "fish")) {
            added.add(PlayerHooks.class.getMethod(name));
        }
        added.add(EntityHooks.class.getMethod("regainHealth"));
        added.add(EntityHooks.class.getMethod("shear"));
        for (Method method : added) {
            Object hooks =
                    Proxy.newProxyInstance(
                            getClass().getClassLoader(),
                            new Class<?>[] {method.getDeclaringClass()},
                            InvocationHandler::invokeDefault);
            assertThat(method.invoke(hooks)).as(method.getName()).isSameAs(HookPoint.none());
        }
    }

    @Test
    void theEatenItemIsReadOnceAndOnlyWhenAsked() {
        AtomicInteger reads = new AtomicInteger();
        FoodChange eaten = new FoodChange(PLAYER, 24, counting(reads, "minecraft:bread"));
        eaten.foodLevel(3);
        eaten.cancelled(true);
        assertThat(reads).hasValue(0);
        assertThat(eaten.item()).contains(ItemSnapshot.of("minecraft:bread", 1));
        assertThat(eaten.item()).isPresent();
        assertThat(reads).hasValue(1);
        assertThat(eaten.foodLevel()).isEqualTo(3);
        assertThat(eaten.cancelled()).isTrue();
        assertThat(new FoodChange(PLAYER, 24, null).foodLevel()).isEqualTo(24);
        assertThat(new FoodChange(PLAYER, 19, null).item()).isEmpty();
    }

    @Test
    void aConsumedItemIsOnlyEditedByAWrite() {
        AtomicInteger reads = new AtomicInteger();
        ItemConsume consume = new ItemConsume(PLAYER, true, counting(reads, "minecraft:potion"));
        assertThat(consume.item().typeKey()).isEqualTo("minecraft:potion");
        assertThat(consume.itemEdited()).isFalse();
        assertThat(consume.replacement()).isEmpty();
        consume.item(ItemSnapshot.of("minecraft:apple", 1));
        assertThat(consume.itemEdited()).isTrue();
        assertThat(consume.item().typeKey()).isEqualTo("minecraft:apple");
        assertThat(reads).hasValue(1);
        assertThatNullPointerException().isThrownBy(() -> consume.item(null));
        assertThatNullPointerException().isThrownBy(() -> consume.replacement(null));
    }

    @Test
    void aBedAnswerStartsOpenAndKeepsTheGamesResult() {
        BedEnter enter = new BedEnter(PLAYER, BED, BedEnter.Result.NOT_POSSIBLE_NOW);
        assertThat(enter.use()).isEqualTo(Tri.UNDEFINED);
        enter.use(Tri.TRUE);
        assertThat(enter.use()).isEqualTo(Tri.TRUE);
        assertThat(enter.result()).isEqualTo(BedEnter.Result.NOT_POSSIBLE_NOW);
        assertThatNullPointerException().isThrownBy(() -> enter.use(null));
        BedLeave leave = new BedLeave(PLAYER, BED);
        assertThat(leave.cancelled()).isFalse();
    }

    @Test
    void aShearHasOneActorAndForecastsItsDrops() {
        EntityBridge sheep = stub(EntityBridge.class);
        AtomicInteger reads = new AtomicInteger();
        Supplier<List<ItemSnapshot>> wool =
                () -> {
                    reads.incrementAndGet();
                    return List.of(ItemSnapshot.of("minecraft:white_wool", 1));
                };
        Supplier<ItemSnapshot> shears = () -> ItemSnapshot.of("minecraft:shears", 1);
        EntityShear player = EntityShear.byPlayer(PLAYER, sheep, true, shears, wool);
        assertThat(player.player()).contains(PLAYER);
        assertThat(player.dispenser()).isEmpty();
        assertThat(player.offHand()).isTrue();
        assertThat(reads).hasValue(0);
        assertThat(player.drops()).hasSize(1);
        assertThat(player.drops()).hasSize(1);
        assertThat(reads).hasValue(1);
        assertThat(player.dropsEdited()).isFalse();

        EntityShear dispenser = EntityShear.byDispenser(BED, sheep, shears, wool);
        assertThat(dispenser.player()).isEmpty();
        assertThat(dispenser.dispenser()).contains(BED);
        dispenser.drops(List.of());
        assertThat(dispenser.dropsEdited()).isTrue();
        assertThat(dispenser.drops()).isEmpty();
        assertThat(reads).hasValue(1);
    }

    @Test
    void healthAndExperienceAreEditable() {
        HealthRegain regain =
                new HealthRegain(
                        stub(LivingEntityBridge.class), 1, HealthRegain.Cause.SATIATED, true);
        regain.amount(0.5);
        assertThat(regain.amount()).isEqualTo(0.5);
        assertThat(regain.fast()).isTrue();
        PlayerFish fish =
                new PlayerFish(
                        PLAYER,
                        PlayerFish.State.CAUGHT_FISH,
                        stub(FishingHookBridge.class),
                        Optional.empty(),
                        Optional.of(EquipmentSlotKind.MAIN_HAND),
                        4);
        fish.experience(0);
        assertThat(fish.experience()).isZero();
        assertThat(fish.cancelled()).isFalse();
        fish.cancelled(true);
        assertThat(fish.cancelled()).isTrue();
    }

    @Test
    void theEnumsMirrorPaper() {
        // Paper API 1.21.1; the binding maps by name.
        assertThat(GameModeChange.Cause.values())
                .extracting(Enum::name)
                .containsExactly(
                        "PLUGIN", "COMMAND", "DEFAULT_GAMEMODE", "HARDCORE_DEATH", "UNKNOWN");
        assertThat(HealthRegain.Cause.values())
                .extracting(Enum::name)
                .containsExactly(
                        "REGEN",
                        "SATIATED",
                        "EATING",
                        "ENDER_CRYSTAL",
                        "MAGIC",
                        "MAGIC_REGEN",
                        "WITHER_SPAWN",
                        "WITHER",
                        "CUSTOM");
        assertThat(BedEnter.Result.values())
                .extracting(Enum::name)
                .containsExactly(
                        "OK",
                        "NOT_POSSIBLE_HERE",
                        "NOT_POSSIBLE_NOW",
                        "TOO_FAR_AWAY",
                        "OBSTRUCTED",
                        "NOT_SAFE",
                        "OTHER_PROBLEM");
        assertThat(PlayerFish.State.values())
                .extracting(Enum::name)
                .containsExactly(
                        "FISHING",
                        "CAUGHT_FISH",
                        "CAUGHT_ENTITY",
                        "IN_GROUND",
                        "FAILED_ATTEMPT",
                        "REEL_IN",
                        "BITE",
                        "LURED");
    }
}
