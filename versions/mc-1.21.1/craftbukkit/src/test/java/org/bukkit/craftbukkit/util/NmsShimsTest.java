// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.bukkit.Location;
import org.junit.jupiter.api.Test;

/** The shim of {@code ServerGamePacketListenerImpl#teleport(Location)} (ADR-012 Amendment M5). */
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
}
