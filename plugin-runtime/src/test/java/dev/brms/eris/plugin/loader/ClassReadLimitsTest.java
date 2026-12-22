// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.loader;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ClassReadLimitsTest {

    @TempDir Path dir;

    private Path jar(int... sizes) throws IOException {
        Path jar = dir.resolve("j.jar");
        try (OutputStream out = Files.newOutputStream(jar);
                ZipOutputStream zip = new ZipOutputStream(out)) {
            for (int i = 0; i < sizes.length; i++) {
                zip.putNextEntry(new ZipEntry("c" + i + ".class"));
                zip.write(new byte[sizes[i]]);
                zip.closeEntry();
            }
        }
        return jar;
    }

    @Test
    void anEntryAndTheTotalAreLimitedOnTheBytesReallyRead() throws IOException {
        try (ZipFile zip = new ZipFile(jar(100, 101, 100, 100).toFile())) {
            ClassReadLimits limits = new ClassReadLimits(100, 250);
            assertThat(limits.read(zip, zip.getEntry("c0.class"))).hasSize(100);
            assertThatThrownBy(() -> limits.read(zip, zip.getEntry("c1.class")))
                    .isInstanceOf(ClassReadLimits.TooLarge.class);
            limits.read(zip, zip.getEntry("c2.class"));
            assertThatThrownBy(() -> limits.read(zip, zip.getEntry("c3.class")))
                    .isInstanceOf(ClassReadLimits.TooLarge.class)
                    .hasMessageContaining("in total");
        }
    }

    @Test
    void theDeclaredSizesRejectAJarBeforeItIsRead() throws IOException {
        try (ZipFile zip = new ZipFile(jar(101).toFile())) {
            assertThatThrownBy(() ->
                            new ClassReadLimits(100, 250).checkDeclared(zip.getEntry("c0.class")))
                    .isInstanceOf(ClassReadLimits.TooLarge.class);
        }
    }
}
