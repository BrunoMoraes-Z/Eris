// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Modifier;
import java.util.Arrays;
import org.bukkit.craftbukkit.util.NmsShims;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.Type;

/**
 * Every row of the binding's {@code NmsShimRewriter} names a method the facade has: a wrong
 * descriptor would only show as a {@code NoSuchMethodError} when the plugin makes the call.
 */
class NmsShimRowsTest {

    @Test
    void everyRowNamesAPublicStaticShimWithItsDescriptor() {
        assertThat(NmsShimRewriter.ROWS)
                .allSatisfy(row ->
                        assertThat(Arrays.stream(NmsShims.class.getDeclaredMethods()))
                                .as(row.shimName() + row.shimDescriptor())
                                .anyMatch(method ->
                                        method.getName().equals(row.shimName())
                                                && Type.getMethodDescriptor(method)
                                                        .equals(row.shimDescriptor())
                                                && Modifier.isPublic(method.getModifiers())
                                                && Modifier.isStatic(method.getModifiers())));
    }
}
