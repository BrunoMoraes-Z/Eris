// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Observed;
import dev.brms.eris.testkit.DifferentialRun.Target;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

/**
 * ADR-017 Amendment C, track C4: the run-time reflection differential. The {@code reflect} fixture
 * (a Spigot-mapped {@code plugin.yml} plugin) runs a fixed list of reflective probes at enable and
 * prints one line per probe. Its Spigot names are generated at test time from the {@code
 * reobf.tiny} inside the pinned Paper jar and added to a copy of the fixture jar; nothing from the
 * mappings is committed.
 *
 * <p>Two tests, in order. {@link #paperPrintsTheDocumentedOutput} pins what Paper build 133 prints
 * for every probe (the contract). {@link #erisPrintsTheSameExceptTheLabelledSupersets} runs Eris,
 * with the fixture granted NMS, and compares line by line. The only differences allowed are the
 * supersets of Amendment C, section 2.2: Eris may succeed where Paper throws {@code
 * ClassNotFoundException}, for the 3-argument {@code forName} and {@code ClassLoader.loadClass}.
 *
 * <p>Strict: there is no list of known failures. Any other difference from Paper fails.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ReflectionDifferentialTest {

    /** Probe ids in script order, with the label that explains what each one pins. */
    private static final Map<String, String> PROBES = new LinkedHashMap<>();

    static {
        PROBES.put("P01", "forName, constant Spigot name");
        PROBES.put("P02", "forName, Spigot name read from a resource");
        PROBES.put("P03", "forName, craftbukkit name built from the server package");
        PROBES.put("P04", "forName, craftbukkit name built with the version token");
        PROBES.put("P05", "forName, versioned craftbukkit name that does not exist");
        PROBES.put("P06", "forName, array form of a Spigot name");
        PROBES.put("P07", "forName, 3 arguments (superset)");
        PROBES.put("P08", "ClassLoader.loadClass (superset)");
        PROBES.put("P09", "forName from another thread");
        PROBES.put("P10", "getDeclaredField on obj.getClass()");
        PROBES.put("P11", "getDeclaredField of an inherited member (must not walk)");
        PROBES.put("P12", "getField of an inherited member");
        PROBES.put("P13", "getMethod of an inherited member");
        PROBES.put("P14", "getDeclaredMethod on obj.getClass()");
        PROBES.put("P15", "getMethod with a parameter type, inherited");
        PROBES.put("P16", "getDeclaredMethod with an unknown name");
        PROBES.put("P17", "getMethod on a JDK class (pass-through)");
        PROBES.put("P18", "package name of the server class");
        PROBES.put("P20", "Lookup.findVirtual");
        PROBES.put("P21", "Lookup.findStatic");
        PROBES.put("P22", "Lookup.findSpecial (mapped name reaches the caller check)");
        PROBES.put("P23", "Lookup.findGetter");
        PROBES.put("P24", "Lookup.findSetter (final field)");
        PROBES.put("P25", "Lookup.findStaticGetter");
        PROBES.put("P26", "Lookup.findStaticSetter (final field)");
        PROBES.put("P27", "Lookup.findVarHandle");
        PROBES.put("P28", "Lookup.findStaticVarHandle");
        PROBES.put("P29", "Lookup.bind");
        PROBES.put("P30", "Lookup.findClass");
        PROBES.put("P31", "Lookup.findClass, craftbukkit versioned name");
        PROBES.put("P32", "Lookup.findConstructor (no rule in Paper)");
        PROBES.put("P33", "MethodType.fromMethodDescriptorString");
        PROBES.put("P34", "fromMethodDescriptorString, array of a Spigot class");
        PROBES.put("P35", "LambdaMetafactory.metafactory, direct call");
        PROBES.put("P36", "LambdaMetafactory.altMetafactory, direct call");
        PROBES.put("P37", "ConstantBootstraps.getStaticFinal, direct call");
        PROBES.put("P38", "ConstantBootstraps.fieldVarHandle, direct call");
        PROBES.put("P39", "ConstantBootstraps.staticFieldVarHandle, direct call");
        PROBES.put("P50", "control: direct forName in the method-reference class");
        PROBES.put("P51", "method reference Class::forName");
        PROBES.put("P52", "method reference Class::getMethod");
        PROBES.put("P53", "method reference Class::getDeclaredField");
        PROBES.put("P54", "method reference Lookup::findVirtual");
        PROBES.put("P55", "method reference Class::forName, 3 arguments");
        PROBES.put("P56", "method reference ClassLoader::loadClass");
        PROBES.put("P57", "lambda with a body calling Class.forName");
        PROBES.put("P60", "defineClass(String, byte[], int, int)");
        PROBES.put("P61", "defineClass(byte[], int, int)");
        PROBES.put("P62", "defineClass with a ProtectionDomain");
        PROBES.put("P63", "defineClass with a ByteBuffer and a ProtectionDomain");
        PROBES.put("P64", "SecureClassLoader defineClass with a CodeSource");
        PROBES.put("P65", "SecureClassLoader defineClass, ByteBuffer and CodeSource");
        PROBES.put("P66", "Lookup.defineClass (not rewritten by Paper)");
        PROBES.put("P99", "end marker");
    }

    /**
     * What Paper build 133 printed for each probe, recorded from a real run (the contract Eris is
     * held to). A change here means Paper's behaviour changed: investigate before editing.
     */
    static final Map<String, String> PAPER_EXPECTED = new LinkedHashMap<>();

    static {
        PAPER_EXPECTED.put("P01", "P01 OK Level");
        PAPER_EXPECTED.put("P02", "P02 OK Level");
        PAPER_EXPECTED.put("P03", "P03 OK CraftServer");
        PAPER_EXPECTED.put("P04", "P04 OK CraftServer");
        PAPER_EXPECTED.put("P05", "P05 FAIL ClassNotFoundException");
        PAPER_EXPECTED.put("P06", "P06 OK Level[]");
        PAPER_EXPECTED.put("P07", "P07 FAIL ClassNotFoundException");
        PAPER_EXPECTED.put("P08", "P08 FAIL ClassNotFoundException");
        PAPER_EXPECTED.put("P09", "P09 OK Level");
        PAPER_EXPECTED.put("P10", "P10 OK emptyTime/ServerLevel");
        PAPER_EXPECTED.put("P11", "P11 FAIL NoSuchFieldException");
        PAPER_EXPECTED.put("P12", "P12 OK random/Level");
        PAPER_EXPECTED.put("P13", "P13 OK getGameTime/Level");
        PAPER_EXPECTED.put("P14", "P14 OK getSeed/ServerLevel");
        PAPER_EXPECTED.put("P15", "P15 OK getBlockState/Level");
        PAPER_EXPECTED.put("P16", "P16 FAIL NoSuchMethodException");
        PAPER_EXPECTED.put("P17", "P17 OK length/String");
        PAPER_EXPECTED.put("P18", "P18 OK org.bukkit.craftbukkit");
        PAPER_EXPECTED.put("P20", "P20 OK (Level)long");
        PAPER_EXPECTED.put("P21", "P21 OK (float)int");
        PAPER_EXPECTED.put("P22", "P22 FAIL IllegalAccessException");
        PAPER_EXPECTED.put("P23", "P23 OK (Level)RandomSource");
        PAPER_EXPECTED.put("P24", "P24 FAIL IllegalAccessException");
        PAPER_EXPECTED.put("P25", "P25 OK ()ResourceKey");
        PAPER_EXPECTED.put("P26", "P26 FAIL IllegalAccessException");
        PAPER_EXPECTED.put("P27", "P27 OK RandomSource");
        PAPER_EXPECTED.put("P28", "P28 OK ResourceKey");
        PAPER_EXPECTED.put("P29", "P29 OK ()long");
        PAPER_EXPECTED.put("P30", "P30 OK Level");
        PAPER_EXPECTED.put("P31", "P31 OK CraftServer");
        PAPER_EXPECTED.put("P32", "P32 OK ()String");
        PAPER_EXPECTED.put("P33", "P33 OK (Level)void");
        PAPER_EXPECTED.put("P34", "P34 OK (Level[],int)String");
        PAPER_EXPECTED.put("P35", "P35 OK hello");
        PAPER_EXPECTED.put("P36", "P36 OK hello");
        PAPER_EXPECTED.put("P37", "P37 OK ResourceKey[minecraft:dimension / minecraft:overworld]");
        PAPER_EXPECTED.put("P38", "P38 OK RandomSource");
        PAPER_EXPECTED.put("P39", "P39 OK ResourceKey");
        PAPER_EXPECTED.put("P50", "P50 OK Level");
        PAPER_EXPECTED.put("P51", "P51 OK Level");
        PAPER_EXPECTED.put("P52", "P52 OK getGameTime/Level");
        PAPER_EXPECTED.put("P53", "P53 OK emptyTime/ServerLevel");
        PAPER_EXPECTED.put("P54", "P54 OK (Level)long");
        PAPER_EXPECTED.put("P55", "P55 FAIL ClassNotFoundException");
        PAPER_EXPECTED.put("P56", "P56 FAIL ClassNotFoundException");
        PAPER_EXPECTED.put("P57", "P57 OK Level");
        PAPER_EXPECTED.put("P60", "P60 OK Level");
        PAPER_EXPECTED.put("P61", "P61 OK Level");
        PAPER_EXPECTED.put("P62", "P62 OK Level");
        PAPER_EXPECTED.put("P63", "P63 OK Level");
        PAPER_EXPECTED.put("P64", "P64 OK Level");
        PAPER_EXPECTED.put("P65", "P65 OK Level");
        PAPER_EXPECTED.put("P66", "P66 FAIL ClassNotFoundException");
        PAPER_EXPECTED.put("P99", "P99 OK done");
    }

    /**
     * Probes where Eris may succeed where Paper fails with {@code ClassNotFoundException}
     * (Amendment C, 2.2): a superset, never a different answer where Paper succeeds. The value is
     * what Eris must print for the superset to count.
     */
    static final Map<String, String> SUPERSETS =
            Map.of("P07", "P07 OK Level", "P08", "P08 OK Level");

    private static Observed paper;

    private static FixtureScript script() throws Exception {
        Path paperJar =
                PaperReference.pinned()
                        .preparedBase()
                        .resolve("versions")
                        .resolve(PaperReference.pinned().minecraftVersion())
                        .resolve("paper-" + PaperReference.pinned().minecraftVersion() + ".jar");
        ReflectionNames names = ReflectionNames.fromPaperJar(paperJar);
        Path fixture =
                ReflectionNames.withNames(
                        TestEnvironment.reflectPlugin(),
                        TestEnvironment.workRoot()
                                .resolve("generated")
                                .resolve("reflect-fixture.jar"),
                        names.fixtureProperties());
        FixtureScript.Builder builder =
                FixtureScript.named("reflect")
                        .plugin(fixture)
                        .prepare((target, directory) -> {
                            if (target == Target.ERIS) {
                                // The pinned download is the Paperclip launcher, which does not
                                // hold reobf.tiny (the patched jar does), so Eris reads the file
                                // from the local patched jar (ADR-017 decision 3).
                                Path toml = directory.resolve("eris.toml");
                                Files.writeString(
                                        toml,
                                        Files.readString(toml)
                                                + "\n[plugins]\nremap-spigot-paper-jar = '"
                                                + paperJar.toString().replace('\\', '/')
                                                + "'\n");
                                Path config =
                                        Files.createDirectories(
                                                directory.resolve("config").resolve("eris"));
                                Files.writeString(
                                        config.resolve("nms-plugins.txt"),
                                        "# reflection differential\nReflectFixture\n");
                            }
                        });
        for (String id : PROBES.keySet()) {
            builder.awaitConsole(id, Pattern.quote("reflect: " + id + " ") + ".*");
        }
        return builder.stop().build();
    }

    /** The probe lines of a run, by id, without the {@code console: } prefix. */
    static Map<String, String> probeLines(Observed side) {
        Map<String, String> lines = new LinkedHashMap<>();
        for (DifferentialRun.Observation observation : side.observations()) {
            String text = observation.text();
            if (observation.status() == DifferentialRun.Status.OBSERVED
                    && text.startsWith("console: reflect: ")) {
                String line = text.substring("console: reflect: ".length());
                lines.put(line.substring(0, line.indexOf(' ')), line.trim());
            } else if (observation.status() != DifferentialRun.Status.OBSERVED) {
                lines.put(observation.description(), text);
            }
        }
        return lines;
    }

    @Test
    @Order(1)
    void paperPrintsTheDocumentedOutput() throws Exception {
        paper = DifferentialRun.run(script(), Target.PAPER);
        Map<String, String> lines = probeLines(paper);
        lines.forEach((id, line) -> System.out.println("PAPER " + line));

        assertThat(paper.exitCode()).as("Paper exit code").isZero();
        assertThat(lines.keySet()).as("every probe printed").containsAll(PROBES.keySet());
        assertThat(lines).as("Paper build 133 output per probe").isEqualTo(PAPER_EXPECTED);
    }

    @Test
    @Order(2)
    void erisPrintsTheSameExceptTheLabelledSupersets() throws Exception {
        FixtureScript script = script();
        if (paper == null) {
            paper = DifferentialRun.run(script, Target.PAPER);
        }
        Observed eris = DifferentialRun.run(script, Target.ERIS);
        Map<String, String> paperLines = probeLines(paper);
        Map<String, String> erisLines = probeLines(eris);
        erisLines.forEach((id, line) -> System.out.println("ERIS  " + line));

        List<String> failures = new ArrayList<>();
        for (String id : PROBES.keySet()) {
            String expected = paperLines.get(id);
            String actual = erisLines.get(id);
            boolean same = expected != null && expected.equals(actual);
            boolean superset =
                    expected != null
                            && expected.endsWith("FAIL ClassNotFoundException")
                            && SUPERSETS.containsKey(id)
                            && SUPERSETS.get(id).equals(actual);
            String report =
                    id
                            + " ("
                            + PROBES.get(id)
                            + "): Paper '"
                            + expected
                            + "' vs Eris '"
                            + actual
                            + "'";
            if (!same && !superset) {
                failures.add(report);
            }
        }

        assertThat(failures).as("unexpected differences from Paper").isEmpty();
        assertThat(eris.exitCode()).as("Eris exit code").isZero();
    }
}
