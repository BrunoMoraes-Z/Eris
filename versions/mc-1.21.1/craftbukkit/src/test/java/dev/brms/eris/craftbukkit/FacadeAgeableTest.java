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
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Ageable;
import org.junit.jupiter.api.Test;
import sun.reflect.ReflectionFactory;

/**
 * Under the facade the Ageable shapes get Ageable wrappers; without it they do not (the binding's
 * {@code WorldEntityTest}).
 */
class FacadeAgeableTest {

    private static <T> T answering(Class<T> type, String method, Object answer) {
        return type.cast(
                Proxy.newProxyInstance(
                        FacadeAgeableTest.class.getClassLoader(),
                        new Class<?>[] {type},
                        (proxy, called, args) -> called.getName().equals(method) ? answer : null));
    }

    /**
     * A server that only knows it is off the main thread, which is all building a wrapper asks. A
     * real one needs a running Minecraft server, so no constructor runs.
     */
    private static CraftServer offThreadServer() throws Exception {
        TickSource ticks = answering(TickSource.class, "isMainThread", false);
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

    private static Object wrap(String typeKey, EntityShape shape) throws Exception {
        LivingEntityBridge entity = answering(LivingEntityBridge.class, "typeKey", typeKey);
        return new CraftFacadeImpl().newLivingEntity(offThreadServer(), entity, shape);
    }

    @Test
    void theFacadeWrappersOfTheAgeableShapesAreAgeable() throws Exception {
        assertThat(wrap("minecraft:villager", EntityShape.AGEABLE_CREATURE))
                .isInstanceOf(Ageable.class);
        assertThat(wrap("minecraft:zombie", EntityShape.AGEABLE_MONSTER))
                .isInstanceOf(Ageable.class);
        assertThat(wrap("minecraft:cow", EntityShape.ANIMALS)).isInstanceOf(Ageable.class);
        assertThat(wrap("minecraft:creeper", EntityShape.MONSTER)).isNotInstanceOf(Ageable.class);
        assertThat(wrap("somemod:golem", EntityShape.CREATURE)).isNotInstanceOf(Ageable.class);
    }
}
