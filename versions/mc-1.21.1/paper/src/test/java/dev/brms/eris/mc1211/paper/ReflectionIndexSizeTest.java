// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.brms.eris.plugin.remap.ReflectionIndex;
import dev.brms.eris.plugin.remap.TinyMappings;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * Opt-in measurement of the resident size of the {@link ReflectionIndex} built from the real {@code
 * reobf.tiny} (ADR-017 Amendment C section 2.4: budget at most 32 MB). Never run by default and no
 * mapping data is committed: {@code -Peris.remap.reobfTiny=path/to/reobf.tiny}. The result is
 * printed, and the test fails only above the budget.
 */
class ReflectionIndexSizeTest {

    private static final String TINY = System.getProperty("eris.remap.reobfTiny");
    private static final long BUDGET_BYTES = 32L << 20;

    private static long used() throws InterruptedException {
        for (int i = 0; i < 6; i++) {
            System.gc();
            Thread.sleep(50);
        }
        Runtime rt = Runtime.getRuntime();
        return rt.totalMemory() - rt.freeMemory();
    }

    @Test
    void theIndexOfTheRealFileFitsTheBudget() throws Exception {
        assumeTrue(TINY != null, "opt-in: -Peris.remap.reobfTiny=...");
        long before = used();
        long t0 = System.nanoTime();
        TinyMappings tiny;
        try (InputStream in = Files.newInputStream(Path.of(TINY))) {
            tiny = TinyMappings.read(in);
        }
        long parsed = System.nanoTime();
        ReflectionIndex index = ReflectionIndex.of(tiny);
        long built = System.nanoTime();
        int members = 0;
        int identity = 0;
        for (TinyMappings.ClassEntry c : tiny.classes()) {
            for (TinyMappings.Member m : c.fields()) {
                members++;
                identity += m.mojangName().equals(m.spigotName()) ? 1 : 0;
            }
            for (TinyMappings.Member m : c.methods()) {
                members++;
                identity += m.mojangName().equals(m.spigotName()) ? 1 : 0;
            }
        }
        int duplicates = 0;
        for (TinyMappings.ClassEntry c : tiny.classes()) {
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (TinyMappings.Member m : c.fields()) {
                duplicates += seen.add("f " + m.spigotName()) ? 0 : 1;
            }
            for (TinyMappings.Member m : c.methods()) {
                String d = m.mojangDescriptor();
                duplicates +=
                        seen.add("m " + m.spigotName() + d.substring(0, d.indexOf(')'))) ? 0 : 1;
            }
        }
        System.out.println("ReflectionIndex duplicate keys in the file: " + duplicates);
        int classes = tiny.classes().size();
        tiny = null;
        long resident = used() - before;
        System.out.printf(
                "ReflectionIndex: %d classes in the file, %d renamed, %d tables, %d field and %d"
                        + " method entries (%d of %d file members are identity entries); parse %d"
                        + " ms, build %d ms, resident %.1f MB%n",
                classes,
                index.renamedClassCount(),
                index.tableCount(),
                index.fieldEntryCount(),
                index.methodEntryCount(),
                identity,
                members,
                (parsed - t0) / 1_000_000,
                (built - parsed) / 1_000_000,
                resident / 1048576.0);
        assertThat(index.tableCount()).isPositive();
        assertThat(resident).isLessThanOrEqualTo(BUDGET_BYTES);
    }
}
