// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.bukkit.World;
import org.junit.jupiter.api.Test;

/**
 * The {@code worlds} map WorldEdit's and FastAsyncWorldEdit's adapter constructors reach with
 * {@code CraftServer.class.getDeclaredField("worlds")} and {@code setAccessible(true)}.
 */
class CraftServerWorldsMapTest {

    private static World world(String name) {
        return (World)
                Proxy.newProxyInstance(
                        CraftServerWorldsMapTest.class.getClassLoader(),
                        new Class<?>[] {World.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "getName" -> name;
                                    case "toString" -> "World{" + name + "}";
                                    case "hashCode" -> name.hashCode();
                                    case "equals" -> proxy == args[0];
                                    default ->
                                            throw new UnsupportedOperationException(
                                                    method.getName());
                                });
    }

    @Test
    void theAdaptersFindTheFieldTheWayPaperDeclaresIt() throws Exception {
        Field field = CraftServer.class.getDeclaredField("worlds");
        field.setAccessible(true);

        assertThat(field.getType()).isEqualTo(Map.class);
        assertThat(Modifier.isPrivate(field.getModifiers())).isTrue();
        assertThat(Modifier.isFinal(field.getModifiers())).isTrue();
        assertThat(Modifier.isStatic(field.getModifiers())).isFalse();
        assertThat(field.getGenericType().getTypeName())
                .isEqualTo("java.util.Map<java.lang.String, org.bukkit.World>");
    }

    @Test
    void theMapIsLiveAndKeyedByTheLowerCasedName() {
        List<World> loaded = new ArrayList<>(List.of(world("World")));
        Map<String, World> map =
                new CraftServer.LiveWorldMap(() -> true, () -> List.copyOf(loaded));

        assertThat(map).containsOnlyKeys("world");
        assertThat(map.get("world").getName()).isEqualTo("World");

        loaded.add(world("World_Nether"));
        assertThat(map).containsOnlyKeys("world", "world_nether");
        assertThat(map.values()).hasSize(2);

        loaded.remove(0);
        assertThat(map).containsOnlyKeys("world_nether");
        assertThat(map.containsKey("world")).isFalse();
    }

    @Test
    void aPluginCanPutATemporaryWorldInAndTakeItOut() {
        List<World> loaded = List.of(world("world"));
        Map<String, World> map = new CraftServer.LiveWorldMap(() -> true, () -> loaded);
        World temporary = world("regen_temp");

        assertThat(map.put("regen_temp", temporary)).isNull();
        assertThat(map.get("regen_temp")).isSameAs(temporary);
        assertThat(map).containsOnlyKeys("world", "regen_temp");
        assertThat(map.remove("regen_temp")).isSameAs(temporary);
        assertThat(map).containsOnlyKeys("world");
    }

    @Test
    void otherThreadsReadTheLastSnapshotInsteadOfAskingTheGame() {
        AtomicBoolean main = new AtomicBoolean(true);
        List<World> loaded = new ArrayList<>(List.of(world("world")));
        Map<String, World> map =
                new CraftServer.LiveWorldMap(
                        main::get,
                        () -> {
                            if (!main.get()) {
                                throw new AssertionError("asked the game off the main thread");
                            }
                            return List.copyOf(loaded);
                        });
        assertThat(map).containsOnlyKeys("world");

        main.set(false);
        loaded.add(world("other"));

        assertThat(map).containsOnlyKeys("world");
    }
}
