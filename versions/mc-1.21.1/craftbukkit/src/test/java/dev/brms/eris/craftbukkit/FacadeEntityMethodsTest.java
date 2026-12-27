// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.craftbukkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.AttributeBridge;
import dev.brms.eris.bridge.DamageRequest;
import dev.brms.eris.bridge.GameBridge;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.TickSource;
import dev.brms.eris.mc1211.paper.EntityShape;
import dev.brms.eris.mc1211.paper.ErisEntity;
import dev.brms.eris.mc1211.paper.ErisServer;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
import org.junit.jupiter.api.Test;
import sun.reflect.ReflectionFactory;

/**
 * The ADR-066 entity calls through the CraftBukkit classes, which forward to an Eris object of
 * their own and are not {@code ErisLivingEntity}.
 */
@SuppressWarnings({"deprecation", "removal"})
class FacadeEntityMethodsTest {

    /** Every call recorded; unnamed ones answer the zero of their return type. */
    private static <T> T recording(
            Class<T> type, String typeKey, List<Object[]> calls, Object attribute) {
        UUID uuid = UUID.randomUUID();
        return type.cast(
                Proxy.newProxyInstance(
                        FacadeEntityMethodsTest.class.getClassLoader(),
                        new Class<?>[] {type},
                        (proxy, method, args) -> {
                            calls.add(new Object[] {method.getName(), args});
                            Class<?> returns = method.getReturnType();
                            return switch (method.getName()) {
                                case "typeKey" -> typeKey;
                                case "uuid" -> uuid;
                                case "hashCode" -> uuid.hashCode();
                                case "equals" -> proxy == args[0];
                                case "toString" -> typeKey;
                                case "attribute" -> Optional.ofNullable(attribute);
                                default ->
                                        returns == Optional.class
                                                ? Optional.empty()
                                                : returns.isPrimitive() && returns != void.class
                                                        ? Array.get(
                                                                Array.newInstance(returns, 1), 0)
                                                        : null;
                            };
                        }));
    }

    private static CraftServer mainThreadServer() throws Exception {
        TickSource ticks =
                (TickSource)
                        Proxy.newProxyInstance(
                                FacadeEntityMethodsTest.class.getClassLoader(),
                                new Class<?>[] {TickSource.class},
                                (proxy, method, args) ->
                                        method.getReturnType() == boolean.class ? true : null);
        GameBridge game =
                (GameBridge)
                        Proxy.newProxyInstance(
                                FacadeEntityMethodsTest.class.getClassLoader(),
                                new Class<?>[] {GameBridge.class},
                                (proxy, method, args) ->
                                        method.getName().equals("ticks") ? ticks : null);
        Constructor<?> allocate =
                ReflectionFactory.getReflectionFactory()
                        .newConstructorForSerialization(
                                CraftServer.class, Object.class.getDeclaredConstructor());
        CraftServer server = (CraftServer) allocate.newInstance();
        Field bridge = ErisServer.class.getDeclaredField("bridge");
        bridge.setAccessible(true);
        bridge.set(server, game);
        return server;
    }

    /**
     * A {@code CraftPlayer} with its bridge alone: its constructor needs a whole binding, and the
     * calls here only take the player as an argument.
     */
    private static Player facadePlayer(PlayerBridge bridge) throws Exception {
        CraftPlayer player =
                (CraftPlayer)
                        ReflectionFactory.getReflectionFactory()
                                .newConstructorForSerialization(
                                        CraftPlayer.class, Object.class.getDeclaredConstructor())
                                .newInstance();
        Field field = ErisEntity.class.getDeclaredField("bridge");
        field.setAccessible(true);
        field.set(player, bridge);
        return player;
    }

    private static Object[] call(List<Object[]> calls, String name) {
        return calls.stream()
                .filter(made -> made[0].equals(name))
                .map(made -> (Object[]) made[1])
                .findFirst()
                .orElseThrow(() -> new AssertionError("no call of " + name));
    }

    @Test
    void facadeEntitiesAreAcceptedAndForwarded() throws Exception {
        CraftServer server = mainThreadServer();
        CraftFacadeImpl facade = new CraftFacadeImpl();
        List<Object[]> calls = new ArrayList<>();
        AttributeBridge health =
                recording(AttributeBridge.class, "health", new ArrayList<>(), null);
        LivingEntityBridge zombie =
                recording(LivingEntityBridge.class, "minecraft:zombie", calls, health);
        LivingEntityBridge pig =
                recording(LivingEntityBridge.class, "minecraft:pig", new ArrayList<>(), null);
        PlayerBridge gamer =
                recording(PlayerBridge.class, "minecraft:player", new ArrayList<>(), null);
        LivingEntity mob = facade.newLivingEntity(server, zombie, EntityShape.MONSTER);
        LivingEntity other = facade.newLivingEntity(server, pig, EntityShape.ANIMALS);
        Player player = facadePlayer(gamer);

        mob.setKiller(player);
        assertThat(call(calls, "setKiller")[0]).isSameAs(gamer);
        mob.attack(other);
        assertThat(call(calls, "attack")[0]).isSameAs(pig);

        DamageType type =
                (DamageType)
                        Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {DamageType.class},
                                (proxy, method, args) ->
                                        method.getName().equals("getKey")
                                                ? NamespacedKey.minecraft("arrow")
                                                : null);
        DamageSource source =
                (DamageSource)
                        Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {DamageSource.class},
                                (proxy, method, args) ->
                                        switch (method.getName()) {
                                            case "getDamageType" -> type;
                                            case "getDirectEntity" -> other;
                                            case "getCausingEntity" -> player;
                                            default -> null;
                                        });
        mob.damage(2, source);
        DamageRequest request = (DamageRequest) call(calls, "damage")[1];
        assertThat(request.damageTypeKey()).isEqualTo("minecraft:arrow");
        assertThat(request.direct()).isSameAs(pig);
        assertThat(request.causing()).isSameAs(gamer);

        // Its constructor needs the damage type registry; only the object is passed on.
        EntityDamageEvent event =
                (EntityDamageEvent)
                        ReflectionFactory.getReflectionFactory()
                                .newConstructorForSerialization(
                                        EntityDamageEvent.class,
                                        Object.class.getDeclaredConstructor())
                                .newInstance();
        mob.setLastDamageCause(event);
        assertThat(mob.getLastDamageCause()).isSameAs(event);

        assertThat(mob.getAttribute(Attribute.GENERIC_MAX_HEALTH)).isNotNull();
        assertThat(mob.getCanPickupItems()).isFalse();
        mob.setCanPickupItems(true); // gone or not a mob: nothing to switch, nothing thrown
    }
}
