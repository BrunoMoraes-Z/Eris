// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;

/**
 * The plugin layer compiles and tests against {@code asm} of the version catalog, but on a server
 * it runs on the ASM NeoForge puts in the boot layer (ADR-024). This module's class path holds the
 * version the pinned NeoForge declares ({@code strictly}), so a NeoForge update that moves ASM
 * fails here until the catalog follows.
 */
class AsmVersionTest {

    @Test
    void theCatalogNamesTheAsmThatNeoForgeProvides() {
        String catalog = System.getProperty("eris.asmVersion");
        String jar =
                ClassReader.class.getProtectionDomain().getCodeSource().getLocation().getPath();

        assertThat(catalog).isNotBlank();
        assertThat(jar.substring(jar.lastIndexOf('/') + 1)).isEqualTo("asm-" + catalog + ".jar");
    }
}
