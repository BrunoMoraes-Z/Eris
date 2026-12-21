// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.Test;

/** The one member of Paper's class that the Cloud framework calls. */
class VanillaCommandWrapperTest {

    @Test
    void theMemberHasPapersShape() throws Exception {
        Method getListener =
                VanillaCommandWrapper.class.getDeclaredMethod("getListener", CommandSender.class);

        assertThat(Modifier.isPublic(getListener.getModifiers())).isTrue();
        assertThat(Modifier.isStatic(getListener.getModifiers())).isTrue();
        assertThat(getListener.getReturnType().getName())
                .isEqualTo("net.minecraft.commands.CommandSourceStack");
    }

    @Test
    void aSenderThatIsNeitherAPlayerNorTheConsoleIsRefusedWithPapersMessage() {
        CommandSender other =
                (CommandSender)
                        Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {CommandSender.class},
                                (proxy, method, args) ->
                                        method.getName().equals("toString") ? "Other" : null);

        assertThatThrownBy(() -> VanillaCommandWrapper.getListener(other))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Cannot make Other a vanilla command listener");
    }
}
