// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** The payloads and default hook points of ADR-071 and the last ones of ADR-069. */
class EntityPlayerBlockPayloadsTest {

    private static final BlockRef BLOCK =
            new BlockRef("minecraft:overworld", new BlockCoord(1, 2, 3));
    private static final ItemSnapshot STONE = ItemSnapshot.of("minecraft:stone", 1);
    private static final LocationRecord HERE =
            new LocationRecord("minecraft:overworld", 1, 2, 3, 0, 0);

    private static <T> T fake(Class<T> type) {
        return type.cast(
                java.lang.reflect.Proxy.newProxyInstance(
                        type.getClassLoader(),
                        new Class<?>[] {type},
                        (proxy, method, args) ->
                                method.isDefault()
                                        ? java.lang.reflect.InvocationHandler.invokeDefault(
                                                proxy, method, args)
                                        : null));
    }

    private static int silentHooks(Class<?> type, Object instance, List<String> names)
            throws Exception {
        int hooks = 0;
        for (Method method : type.getDeclaredMethods()) {
            if (method.getReturnType() == HookPoint.class && method.isDefault()) {
                if (names == null || names.contains(method.getName())) {
                    assertThat(((HookPoint<?>) method.invoke(instance)).hasSubscribers())
                            .as(type.getSimpleName() + "." + method.getName())
                            .isFalse();
                    hooks++;
                }
            }
        }
        return hooks;
    }

    @Test
    void theNewInterfacesHaveEveryHookOfTheAdrAndNoSubscriber() throws Exception {
        PlayerHooks player = fake(PlayerHooks.class);
        BlockHooks block = fake(BlockHooks.class);
        EntityHooks entity = fake(EntityHooks.class);
        assertThat(silentHooks(PlayerInputHooks.class, player.input(), null)).isEqualTo(8);
        assertThat(silentHooks(ItemUseHooks.class, player.items(), null)).isEqualTo(22);
        assertThat(silentHooks(ExperienceHooks.class, player.experience(), null)).isEqualTo(6);
        assertThat(silentHooks(MachineBlockHooks.class, block.machines(), null)).isEqualTo(9);
        assertThat(silentHooks(CombatHooks.class, entity.combat(), null)).isEqualTo(8);
        assertThat(silentHooks(AnimalHooks.class, entity.animals(), null)).isEqualTo(8);
        assertThat(silentHooks(MobHooks.class, entity.mobs(), null)).isEqualTo(30);
    }

    @Test
    void theHooksAddedToOlderInterfacesHaveNoSubscriber() throws Exception {
        assertThat(
                        silentHooks(
                                PlayerHooks.class,
                                fake(PlayerHooks.class),
                                List.of(
                                        "respawned",
                                        "track",
                                        "untrack",
                                        "spawnPoint",
                                        "attack",
                                        "stopUsing",
                                        "bedFail",
                                        "deepSleep",
                                        "spectate",
                                        "attackCooldown",
                                        "disconnected",
                                        "recipeDiscover",
                                        "slotChange",
                                        "exhaustion",
                                        "statistic",
                                        "chatDecorate",
                                        "commandList",
                                        "recipeClick",
                                        "advancement")))
                .isEqualTo(19);
        assertThat(
                        silentHooks(
                                BlockHooks.class,
                                fake(BlockHooks.class),
                                List.of(
                                        "damageAbort",
                                        "signOpen",
                                        "cauldron",
                                        "moisture",
                                        "fluidLevel",
                                        "sponge",
                                        "sculkBloom",
                                        "tntPrime",
                                        "bell",
                                        "note",
                                        "canBuild",
                                        "breakProgress",
                                        "physics",
                                        "redstone",
                                        "experience",
                                        "breakByBlock",
                                        "beacon",
                                        "beaconEffect",
                                        "lockCheck",
                                        "receiveGameEvent")))
                .isEqualTo(20);
        assertThat(
                        silentHooks(
                                EntityHooks.class,
                                fake(EntityHooks.class),
                                List.of(
                                        "added",
                                        "removed",
                                        "discarded",
                                        "leash",
                                        "unleash",
                                        "dropItem")))
                .isEqualTo(6);
        assertThat(
                        silentHooks(
                                MenuHooks.class,
                                MenuHooks.none(),
                                List.of("trade", "anvilDamage", "pickRecipe", "beaconChoice")))
                .isEqualTo(4);
        assertThat(
                        silentHooks(
                                ProjectileHooks.class,
                                ProjectileHooks.none(),
                                List.of("targetHit", "expBottle", "waterSplash")))
                .isEqualTo(3);
        assertThat(
                        silentHooks(
                                PortalHooks.class,
                                PortalHooks.none(),
                                List.of("enter", "ready", "exit")))
                .isEqualTo(3);
        assertThat(fake(BlockBridge.class).gameEvents()).isEmpty();
    }

    @Test
    void settersClampAChangedValueAndLeaveTheCurrentOne() {
        BlockRedstone redstone = new BlockRedstone(BLOCK, 0, 20);
        redstone.newCurrent(20);
        assertThat(redstone.newCurrent()).isEqualTo(20);
        redstone.newCurrent(99);
        assertThat(redstone.newCurrent()).isEqualTo(15);
        TurtleEggs eggs = new TurtleEggs(fake(EntityBridge.class), TurtleEggs.Kind.LAY, HERE, 2);
        eggs.eggs(0);
        assertThat(eggs.eggs()).isEqualTo(1);
        CookStart cook =
                new CookStart(BLOCK, CookStart.Kind.CAMPFIRE, STONE, Optional.empty(), 600, 0);
        cook.total(0);
        cook.recipeTotal(0);
        assertThat(cook.total()).isEqualTo(1);
        assertThat(cook.recipeTotal()).isZero();
    }

    @Test
    void theFieldsTheBukkitEventsInheritOrNeed() {
        BlockBreakBlock broken = new BlockBreakBlock(BLOCK, BLOCK, List.of(), 3);
        broken.experience(-1);
        assertThat(broken.experience()).isZero();
        ItemMend mend =
                new ItemMend(
                        fake(PlayerBridge.class),
                        fake(EntityBridge.class),
                        fake(LiveStack.class),
                        EquipmentSlotKind.CHEST,
                        4,
                        2);
        mend.repair(8);
        assertThat(mend.consumedExperience()).isEqualTo(2);
        PickItem pick = new PickItem(fake(PlayerBridge.class), 0, 9);
        pick.sourceSlot(99);
        assertThat(pick.sourceSlot()).isEqualTo(35);
    }

    @Test
    void anEventThatCannotBeRefusedIgnoresTheCancel() {
        Compost hopper = new Compost(BLOCK, STONE, Optional.empty(), true);
        hopper.cancelled(true);
        assertThat(hopper.cancellable()).isFalse();
        assertThat(hopper.cancelled()).isFalse();
        EntityUnleash gone =
                new EntityUnleash(
                        fake(EntityBridge.class),
                        EntityUnleash.Reason.HOLDER_GONE,
                        Optional.empty(),
                        false,
                        true);
        gone.cancelled(true);
        assertThat(gone.cancelled()).isFalse();
        EntityUnleash far =
                new EntityUnleash(
                        fake(EntityBridge.class),
                        EntityUnleash.Reason.DISTANCE,
                        Optional.empty(),
                        false,
                        true);
        far.cancelled(true);
        assertThat(far.cancelled()).isTrue();
    }

    @Test
    void someEventsStartCancelled() {
        PlayerAttack harmless =
                new PlayerAttack(fake(PlayerBridge.class), fake(EntityBridge.class), false);
        assertThat(harmless.cancelled()).isTrue();
        harmless.cancelled(false);
        assertThat(harmless.cancelled()).isTrue();
        Resurrect noTotem = new Resurrect(fake(LivingEntityBridge.class), Optional.empty(), true);
        assertThat(noTotem.cancelled()).isTrue();
        noTotem.cancelled(false);
        assertThat(noTotem.cancelled()).isFalse();
        assertThat(
                        new EndermanStare(fake(EntityBridge.class), fake(PlayerBridge.class), true)
                                .cancelled())
                .isTrue();
    }

    @Test
    void aPrimedTntNamesACauseOfAtLeastOneEvent() {
        assertThatThrownBy(() ->
                        new TntPrime(
                                BLOCK,
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void listsAreCopies() {
        List<ItemSnapshot> given = new ArrayList<>(List.of(STONE));
        BlockBreakBlock broken = new BlockBreakBlock(BLOCK, BLOCK, given, 3);
        given.clear();
        assertThat(broken.items()).containsExactly(STONE);
        broken.items(List.of());
        assertThat(broken.items()).isEmpty();
    }

    @Test
    void theChangedStateOfAPhysicsEventIsBuiltOnceAndOnlyWhenRead() {
        AtomicInteger built = new AtomicInteger();
        BlockPhysics physics =
                new BlockPhysics(BLOCK, () -> "minecraft:stone#" + built.incrementAndGet(), BLOCK);
        assertThat(built).hasValue(0);
        assertThat(physics.changed()).isEqualTo(physics.changed());
        assertThat(built).hasValue(1);
    }

    @Test
    void theOlderPayloadsKeepTheirMeaningAndTakeTheNewParts() {
        PlayerBridge player = fake(PlayerBridge.class);
        EntityBridge entity = fake(EntityBridge.class);
        assertThat(new EntitySpawn(entity, false).origin()).isEmpty();
        SpawnSource source = new SpawnSource("spawner", Optional.of(BLOCK));
        assertThat(new EntitySpawn(entity, false, false, false, source).origin()).contains(source);
        assertThat(new EntityTeleport(entity, HERE, HERE, TeleportReason.COMMAND).gateway())
                .isEmpty();
        PortalTravel gateway = PortalTravel.throughEndGateway(entity, HERE, HERE, BLOCK);
        assertThat(gateway.reason()).isEqualTo(TeleportReason.END_GATEWAY);
        assertThat(gateway.gateway()).contains(BLOCK);
        assertThat(gateway.canCreatePortal()).isFalse();
        assertThat(PortalTravel.throughModPortal(entity, HERE, HERE).reason())
                .isEqualTo(TeleportReason.UNKNOWN);
        assertThat(new PlayerCommand(player, "/a").sign()).isEmpty();
        assertThat(new PlayerCommand(player, "/a", BLOCK, true).sign()).contains(BLOCK);
        PlayerChat plain = new PlayerChat(player, "hi");
        assertThat(plain.messageJson()).isEmpty();
        assertThat(plain.recipients()).isEmpty();
        assertThat(plain.renderer()).isEmpty();
        PlayerChat rich = new PlayerChat(player, "hi", "\"hi\"", List.of(player), false);
        assertThat(rich.recipients()).contains(List.of(player));
    }

    @Test
    void onlyAListedCommandCanBeHidden() {
        PlayerCommandList list =
                new PlayerCommandList(fake(PlayerBridge.class), List.of("help", "mod:thing"));
        list.hide("mod:thing");
        list.hide("absent");
        assertThat(list.hidden()).containsExactly("mod:thing");
        assertThat(
                        new ConnectionClosed(
                                new UUID(1, 2), "a", java.net.InetAddress.getLoopbackAddress()))
                .isNotNull();
    }
}
