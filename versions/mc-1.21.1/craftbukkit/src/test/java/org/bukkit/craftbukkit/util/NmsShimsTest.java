// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.plugin.remap.ReflectionIndex;
import dev.brms.eris.plugin.remap.ReflectionIndexTesting;
import dev.brms.eris.plugin.remap.TinyMappings;
import java.io.ByteArrayInputStream;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.bukkit.Location;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** The shims of the facade: {@code teleport(Location)} and the pass-through of the others. */
class NmsShimsTest {

    /** Never constructed: allocated without a constructor, so no game state is needed. */
    private static final class Recording extends ServerGamePacketListenerImpl {
        List<String> calls;

        private Recording() {
            super(null, null, null, null);
        }

        @Override
        public void teleport(double x, double y, double z, float yaw, float pitch) {
            calls.add(x + "," + y + "," + z + "," + yaw + "," + pitch);
        }
    }

    private static Recording recording() throws Exception {
        Field unsafe = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        unsafe.setAccessible(true);
        return (Recording) ((sun.misc.Unsafe) unsafe.get(null)).allocateInstance(Recording.class);
    }

    @Test
    void teleportMovesToTheLocationWithTheVanillaCall() throws Exception {
        Recording connection = recording();
        connection.calls = new ArrayList<>();

        NmsShims.teleport(connection, new Location(null, 1.5, 70.0, -3.25, 90f, 12.5f));

        assertThat(connection.calls).containsExactly("1.5,70.0,-3.25,90.0,12.5");
    }

    /** A class that is not the carrier, with a field a Spigot-mapped plugin names "x". */
    public static class Other {
        public int real = 7;
    }

    @AfterEach
    void clearIndex() {
        ReflectionIndexTesting.clear();
    }

    @Test
    void theReflectiveShimsDoWhatTheReplacedCallDidForAnyOtherClass() throws Throwable {
        MethodHandles.Lookup lookup = MethodHandles.lookup();

        assertThat(
                        (int)
                                NmsShims.findGetter(lookup, Other.class, "real", int.class)
                                        .invokeExact(new Other()))
                .isEqualTo(7);
        Other target = new Other();
        NmsShims.findSetter(lookup, Other.class, "real", int.class).invokeExact(target, 9);
        assertThat(target.real).isEqualTo(9);
        assertThat(
                        NmsShims.unreflect(lookup, Object.class.getMethod("hashCode"))
                                .type()
                                .returnType())
                .isEqualTo(int.class);
        assertThatThrownBy(() -> NmsShims.findGetter(lookup, Other.class, "x", int.class))
                .isInstanceOf(NoSuchFieldException.class);
    }

    @Test
    void theMappedShimsKeepTheNameMappingOfEveryOtherClass() throws Throwable {
        String owner = Other.class.getName().replace('.', '/');
        String tiny =
                "tiny\t2\t0\tmojang+yarn\tspigot\n"
                        + "c\t"
                        + owner
                        + "\tnet/minecraft/spigot/Other\n"
                        + "\tf\tI\treal\tx\n";
        ReflectionIndexTesting.publish(
                ReflectionIndex.of(
                        TinyMappings.read(
                                new ByteArrayInputStream(tiny.getBytes(StandardCharsets.UTF_8)))));
        MethodHandles.Lookup lookup = MethodHandles.lookup();
        Other target = new Other();

        NmsShims.findSetterMapped(lookup, Other.class, "x", int.class).invokeExact(target, 11);

        assertThat(
                        (int)
                                NmsShims.findGetterMapped(lookup, Other.class, "x", int.class)
                                        .invokeExact(target))
                .isEqualTo(11);
    }
}
