// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.remap;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LoaderGameClassBytesTest {

    @Test
    void readsTheClassFileWithoutLoadingTheClass() {
        byte[] bytes =
                new LoaderGameClassBytes(getClass().getClassLoader()).read("java/lang/Object");
        assertThat(bytes).isNotNull();
        assertThat(bytes[0] & 0xff).isEqualTo(0xCA); // class file magic 0xCAFEBABE
        assertThat(bytes[1] & 0xff).isEqualTo(0xFE);
    }

    @Test
    void unknownClassIsNull() {
        assertThat(new LoaderGameClassBytes(getClass().getClassLoader()).read("no/such/Thing"))
                .isNull();
        assertThat(GameClassBytes.NONE.read("java/lang/Object")).isNull();
    }
}
