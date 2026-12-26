// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.craftbukkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.GameBridge;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.TickSource;
import dev.brms.eris.mc1211.paper.EntityShape;
import dev.brms.eris.mc1211.paper.ErisServer;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Mob;
import org.junit.jupiter.api.Test;
import sun.reflect.ReflectionFactory;

/**
 * A facade wrapper is an {@code ErisEntity} but not an {@code ErisLivingEntity}, so a member that
 * takes another entity as an argument must accept it.
 */
class FacadeTargetTest {

    private static <T> T answering(Class<T> type, String method, Object answer) {
        return type.cast(
                Proxy.newProxyInstance(
                        FacadeTargetTest.class.getClassLoader(),
                        new Class<?>[] {type},
                        (proxy, called, args) -> called.getName().equals(method) ? answer : null));
    }

    private static CraftServer mainThreadServer() throws Exception {
        TickSource ticks = answering(TickSource.class, "isMainThread", true);
        Constructor<?> allocate =
                ReflectionFactory.getReflectionFactory()
                        .newConstructorForSerialization(
                                CraftServer.class, Object.class.getDeclaredConstructor());
        CraftServer server = (CraftServer) allocate.newInstance();
        Field bridge = ErisServer.class.getDeclaredField("bridge");
        bridge.setAccessible(true);
        bridge.set(server, answering(GameBridge.class, "ticks", ticks));
        return server;
    }

    @Test
    void aMobTakesAFacadeWrapperAsItsTarget() throws Exception {
        CraftServer server = mainThreadServer();
        List<Object> targets = new ArrayList<>();
        LivingEntityBridge zombie =
                (LivingEntityBridge)
                        Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {LivingEntityBridge.class},
                                (proxy, called, args) -> {
                                    if (called.getName().equals("setTarget")) {
                                        targets.add(args[0]);
                                    }
                                    return called.getName().equals("typeKey")
                                            ? "minecraft:zombie"
                                            : null;
                                });
        LivingEntityBridge pig = answering(LivingEntityBridge.class, "typeKey", "minecraft:pig");
        CraftFacadeImpl facade = new CraftFacadeImpl();

        Mob mob = (Mob) facade.newLivingEntity(server, zombie, EntityShape.MONSTER);
        mob.setTarget(facade.newLivingEntity(server, pig, EntityShape.ANIMALS));

        assertThat(targets).hasSize(1);
        assertThat(targets.get(0)).isSameAs(pig);
    }
}
