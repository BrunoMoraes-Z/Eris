// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.remap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.MappingsProvider;
import dev.brms.eris.plugin.loader.ClassReadLimits;
import dev.brms.eris.plugin.loader.NmsGrants;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The decisions of the stage with stand-ins: a counting provider (a file on disk), a fake bytecode
 * engine that appends a marker, and a recording logger. The real engine is covered in the Paper
 * binding's tests.
 */
class SpigotRemapStageTest {

    @TempDir Path dir;

    private final AtomicInteger providerCalls = new AtomicInteger();
    private final AtomicInteger engineCalls = new AtomicInteger();
    private final List<String> lines = new ArrayList<>();
    private Path tiny;

    private final ClassSetRemapper engine =
            (mappings, game, classes) -> {
                engineCalls.incrementAndGet();
                Map<String, byte[]> out = new LinkedHashMap<>();
                classes.forEach((name, bytes) ->
                        out.put(
                                name,
                                (new String(bytes, StandardCharsets.ISO_8859_1) + "|remapped")
                                        .getBytes(StandardCharsets.ISO_8859_1)));
                return out;
            };

    private final System.Logger logger =
            new System.Logger() {
                @Override
                public String getName() {
                    return "test";
                }

                @Override
                public boolean isLoggable(Level level) {
                    return true;
                }

                @Override
                public void log(
                        Level level,
                        java.util.ResourceBundle bundle,
                        String message,
                        Throwable thrown) {
                    lines.add(level + " " + message);
                }

                @Override
                public void log(
                        Level level, java.util.ResourceBundle bundle, String format, Object... p) {
                    lines.add(level + " " + format);
                }
            };

    @BeforeEach
    void tinyFile() throws IOException {
        tiny = dir.resolve("reobf.tiny");
        try (var in = TinyMappingsTest.fixture()) {
            Files.write(tiny, in.readAllBytes());
        }
    }

    @AfterEach
    void clearIndex() {
        ReflectionIndexHolder.clear();
    }

    private SpigotRemapStage indexStage(boolean publish, String... granted) {
        return new SpigotRemapStage(
                true,
                publish,
                NmsGrants.parse(List.of(granted)),
                () -> {
                    providerCalls.incrementAndGet();
                    return Optional.of(tiny);
                },
                ClassHierarchy.NONE,
                engine,
                dir.resolve(".eris").resolve("remapped"),
                logger);
    }

    private SpigotRemapStage stage(boolean enabled, String... granted) {
        return stage(enabled, () -> Optional.of(tiny), granted);
    }

    private SpigotRemapStage stage(boolean enabled, MappingsProvider source, String... granted) {
        MappingsProvider counting =
                () -> {
                    providerCalls.incrementAndGet();
                    return source.reobfTiny();
                };
        return new SpigotRemapStage(
                enabled,
                NmsGrants.parse(List.of(granted)),
                counting,
                ClassHierarchy.NONE,
                engine,
                dir.resolve(".eris").resolve("remapped"),
                logger);
    }

    private Path jar(String name, String namespace, boolean paperPlugin, String classBody)
            throws IOException {
        Path file = dir.resolve(name + ".jar");
        try (OutputStream out = Files.newOutputStream(file);
                ZipOutputStream zip = new ZipOutputStream(out)) {
            String manifest =
                    "Manifest-Version: 1.0\n"
                            + (namespace == null
                                    ? ""
                                    : MappingNamespace.MANIFEST_KEY + ": " + namespace + "\n")
                            + "\n";
            entry(zip, JarFile.MANIFEST_NAME, manifest.getBytes(StandardCharsets.UTF_8));
            entry(zip, paperPlugin ? "paper-plugin.yml" : "plugin.yml", "name: x\n".getBytes());
            entry(zip, "a/Main.class", classBody.getBytes(StandardCharsets.ISO_8859_1));
            entry(zip, "META-INF/SIGNER.SF", "sig".getBytes());
            entry(zip, "data.txt", "hello".getBytes());
        }
        return file;
    }

    private static void entry(ZipOutputStream zip, String name, byte[] bytes) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(bytes);
        zip.closeEntry();
    }

    private static String read(Path jar, String entry) throws IOException {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            ZipEntry e = zip.getEntry(entry);
            return e == null
                    ? null
                    : new String(zip.getInputStream(e).readAllBytes(), StandardCharsets.ISO_8859_1);
        }
    }

    private static final String NMS_CLASS = "xx net/minecraft/world/level/World xx";

    // ---- the switch and the zero-cost rules ------------------------------------------------

    @Test
    void switchOffReturnsTheJarAndOpensNothing() throws IOException {
        Path missing = dir.resolve("does-not-exist.jar");
        assertThat(stage(false, "WorldEdit").prepare("WorldEdit", missing)).isEqualTo(missing);
        assertThat(providerCalls).hasValue(0);
        assertThat(lines).isEmpty();
    }

    @Test
    void mojangMappedPluginIsNeverRemappedNorAsked() throws IOException {
        Path jar = jar("m", "mojang+yarn", false, NMS_CLASS);
        assertThat(stage(true, "M").prepare("M", jar)).isEqualTo(jar);
        assertThat(providerCalls).hasValue(0);
        assertThat(lines).isEmpty();
    }

    @Test
    void paperPluginWithoutNamespaceIsLeftAlone() throws IOException {
        Path jar = jar("p", null, true, NMS_CLASS);
        assertThat(stage(true, "P").prepare("P", jar)).isEqualTo(jar);
        assertThat(providerCalls).hasValue(0);
    }

    @Test
    void pluginWithNoReferenceToTheGameIsLeftAloneEvenWhenGranted() throws IOException {
        Path jar = jar("v", null, false, "just a plugin using org/bukkit/entity/Player");
        assertThat(stage(true, "V").prepare("V", jar)).isEqualTo(jar);
        assertThat(providerCalls).hasValue(0);
        assertThat(lines).isEmpty();
    }

    @Test
    void ungrantedSpigotPluginGetsOneInfoLineAndNoDownload() throws IOException {
        Path jar = jar("w", "spigot", false, NMS_CLASS);
        assertThat(stage(true).prepare("W", jar)).isEqualTo(jar);
        assertThat(providerCalls).hasValue(0);
        assertThat(lines).hasSize(1);
        assertThat(lines.get(0)).startsWith("INFO").contains("W").contains("nms-plugins");
    }

    @Test
    void pluginTheDatabaseRefusesGetsNoHintToGrantIt() throws IOException {
        Path jar = jar("w", "spigot", false, NMS_CLASS);
        SpigotRemapStage stage = stage(true);
        stage.refusedByDatabase("W"::equals);

        assertThat(stage.prepare("W", jar)).isEqualTo(jar);
        assertThat(lines).isEmpty();
        assertThat(providerCalls).hasValue(0);

        // Another plugin that nothing decided about still gets it.
        assertThat(stage.prepare("Other", jar)).isEqualTo(jar);
        assertThat(lines).singleElement().asString().contains("Other").contains("nms-plugins");
    }

    @Test
    void gameNamesOnlyInClassesForANewerJavaAreNotAReason() throws IOException {
        // A class file header for Java 206, far beyond any running one.
        String newer = "\u00ca\u00fe\u00ba\u00be\0\0\0\u00fa" + NMS_CLASS;
        Path jar = jar("w", "spigot", false, newer);

        assertThat(stage(true).prepare("W", jar)).isEqualTo(jar);
        assertThat(stage(true, "W").prepare("W", jar)).isEqualTo(jar);

        assertThat(lines).isEmpty();
        assertThat(providerCalls).hasValue(0);
    }

    @Test
    void aClassForANewerJavaDoesNotHideTheGameNamesOfALoadableOne() throws IOException {
        Path jar = dir.resolve("mixed.jar");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            // Java 206 first, as a multi-release or optional class would be.
            entry(
                    zip,
                    "a/Newer.class",
                    "\u00ca\u00fe\u00ba\u00be\0\0\0\u00fa".getBytes(StandardCharsets.ISO_8859_1));
            entry(zip, "b/Loadable.class", NMS_CLASS.getBytes(StandardCharsets.ISO_8859_1));
            entry(
                    zip,
                    JarFile.MANIFEST_NAME,
                    "Manifest-Version: 1.0\npaperweight-mappings-namespace: spigot\n\n"
                            .getBytes(StandardCharsets.UTF_8));
        }

        assertThat(stage(true).prepare("W", jar)).isEqualTo(jar);
        assertThat(lines).singleElement().asString().startsWith("INFO").contains("nms-plugins");
    }

    @Test
    void grantIsPerPluginAndCaseInsensitive() throws IOException {
        Path jar = jar("w", "spigot", false, NMS_CLASS);
        Path out = stage(true, "worldedit").prepare("WorldEdit", jar);
        assertThat(out).isNotEqualTo(jar);
        assertThat(providerCalls).hasValue(1);
    }

    // ---- remapping, the cache and its invalidation -----------------------------------------

    @Test
    void grantedSpigotPluginIsRemappedIntoTheCache() throws IOException {
        Path jar = jar("w", "spigot", false, NMS_CLASS);
        Path out = stage(true, "WorldEdit").prepare("WorldEdit", jar);
        assertThat(out.getParent()).isEqualTo(dir.resolve(".eris").resolve("remapped"));
        assertThat(out.getFileName().toString())
                .matches(
                        "WorldEdit-[0-9a-f]{8}-[0-9a-f]{64}-[0-9a-f]{64}-"
                                + SpigotRemapStage.REMAPPER_VERSION
                                + "-java"
                                + Runtime.version().feature()
                                + "\\.jar");
        assertThat(read(out, "a/Main.class")).isEqualTo(NMS_CLASS + "|remapped");
        assertThat(read(out, "data.txt")).isEqualTo("hello");
        assertThat(read(out, "plugin.yml")).isEqualTo("name: x\n");
        assertThat(read(out, "META-INF/SIGNER.SF")).isNull();
        assertThat(read(out, JarFile.MANIFEST_NAME))
                .contains(MappingNamespace.MANIFEST_KEY + ": mojang+yarn");
        assertThat(read(jar, "a/Main.class")).isEqualTo(NMS_CLASS); // the original is untouched
        assertThat(lines).hasSize(2).allMatch(l -> l.startsWith("INFO"));
    }

    @Test
    void anotherJavaReleaseMakesItsOwnCacheEntry() throws IOException {
        Path jar = jar("w", "spigot", false, NMS_CLASS);
        Path first = stage(true, "W").prepare("W", jar);
        SpigotRemapStage later = stage(true, "W");
        later.javaRelease(Runtime.version().feature() + 4);

        Path second = later.prepare("W", jar);

        assertThat(second).isNotEqualTo(first);
        assertThat(engineCalls).hasValue(2);
    }

    @Test
    void jarWithNoNamespaceKeyAndAPluginYmlIsRemappedToo() throws IOException {
        Path jar = jar("w", null, false, NMS_CLASS);
        assertThat(stage(true, "W").prepare("W", jar)).isNotEqualTo(jar);
        assertThat(engineCalls).hasValue(1);
    }

    @Test
    void secondRunHitsTheCacheAndParsesNothing() throws IOException {
        Path jar = jar("w", "spigot", false, NMS_CLASS);
        Path first = stage(true, "W").prepare("W", jar);
        lines.clear();
        // A new stage, as after a restart; the engine must not run.
        Path second = stage(true, "W").prepare("W", jar);
        assertThat(second).isEqualTo(first);
        assertThat(engineCalls).hasValue(1);
        assertThat(lines).isEmpty();
    }

    @Test
    void changedJarMissesAndRemovesTheStaleEntry() throws IOException {
        Path jar = jar("w", "spigot", false, NMS_CLASS);
        Path first = stage(true, "W").prepare("W", jar);
        Path changed = jar("w", "spigot", false, NMS_CLASS + " changed");
        Path second = stage(true, "W").prepare("W", changed);
        assertThat(second).isNotEqualTo(first);
        assertThat(engineCalls).hasValue(2);
        assertThat(first).doesNotExist();
        assertThat(second).exists();
    }

    @Test
    void changedMappingsMiss() throws IOException {
        Path jar = jar("w", "spigot", false, NMS_CLASS);
        Path first = stage(true, "W").prepare("W", jar);
        Files.writeString(tiny, Files.readString(tiny) + "c\tx/Y\tx/Z\n");
        Path second = stage(true, "W").prepare("W", jar);
        assertThat(second).isNotEqualTo(first);
        assertThat(engineCalls).hasValue(2);
    }

    @Test
    void corruptCacheEntryIsRegenerated() throws IOException {
        Path jar = jar("w", "spigot", false, NMS_CLASS);
        Path first = stage(true, "W").prepare("W", jar);
        Files.writeString(first, "not a zip");
        Path second = stage(true, "W").prepare("W", jar);
        assertThat(second).isEqualTo(first);
        assertThat(read(second, "a/Main.class")).endsWith("|remapped");
        assertThat(engineCalls).hasValue(2);
    }

    @Test
    void providerIsAskedOncePerStageNotPerPlugin() throws IOException {
        SpigotRemapStage stage = stage(true, "A", "B");
        stage.prepare("A", jar("a", "spigot", false, NMS_CLASS));
        stage.prepare("B", jar("b", "spigot", false, NMS_CLASS + "b"));
        assertThat(providerCalls).hasValue(1);
    }

    // ---- failures --------------------------------------------------------------------------

    @Test
    void missingMappingsLoadThePluginUnremappedWithOneWarning() throws IOException {
        Path jar = jar("w", "spigot", false, NMS_CLASS);
        assertThat(stage(true, Optional::empty, "W").prepare("W", jar)).isEqualTo(jar);
        assertThat(lines).hasSize(1);
        assertThat(lines.get(0)).startsWith("WARNING").contains("mapping file");
    }

    @Test
    void unknownNamespaceFailsThePlugin() throws IOException {
        Path jar = jar("w", "official", false, NMS_CLASS);
        assertThatThrownBy(() -> stage(true, "W").prepare("W", jar))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("official");
    }

    @Test
    void engineFailureFailsThePluginAndLeavesNoHalfWrittenEntry() throws IOException {
        Path jar = jar("w", "spigot", false, NMS_CLASS);
        SpigotRemapStage broken =
                new SpigotRemapStage(
                        true,
                        NmsGrants.parse(List.of("W")),
                        () -> Optional.of(tiny),
                        ClassHierarchy.NONE,
                        (m, g, c) -> {
                            throw new IllegalStateException("bad class");
                        },
                        dir.resolve(".eris").resolve("remapped"),
                        logger);
        assertThatThrownBy(() -> broken.prepare("W", jar))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("bad class");
        try (var files = Files.list(dir.resolve(".eris").resolve("remapped"))) {
            assertThat(files).isEmpty();
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }
    }

    // ---- ADR-017 Amendment B ---------------------------------------------------------------

    @Test
    void libraryDeclaringSpigotIsRemappedLikeAPlugin() throws IOException {
        // Paper (PluginRemapper, build 133): a library is skipped only when its namespace is
        // absent or Mojang; an explicit "spigot" falls through to the remap.
        Path jar = jar("lib", "spigot", false, NMS_CLASS);
        Path out = stage(true, "Lib").prepare("Lib", jar, MappingNamespace.Kind.LIBRARY);
        assertThat(out).isNotEqualTo(jar);
        assertThat(read(out, "a/Main.class")).isEqualTo(NMS_CLASS + "|remapped");
    }

    @Test
    void libraryWithNoNamespaceOrAMojangOneIsLeftAlone() throws IOException {
        Path none = jar("l1", null, false, NMS_CLASS);
        Path mojang = jar("l2", "mojang", false, NMS_CLASS);
        SpigotRemapStage stage = stage(true, "L1", "L2");
        assertThat(stage.prepare("L1", none, MappingNamespace.Kind.LIBRARY)).isEqualTo(none);
        assertThat(stage.prepare("L2", mojang, MappingNamespace.Kind.LIBRARY)).isEqualTo(mojang);
        assertThat(providerCalls).hasValue(0);
    }

    @Test
    void aJarWhoseOnlyMentionIsADottedStringConstantIsRemapped() throws IOException {
        Path nms = jar("d1", "spigot", false, "ldc net.minecraft.world.level.World ldc");
        Path cb = jar("d2", "spigot", false, "ldc org.bukkit.craftbukkit.v1_21_R1.CraftWorld");
        SpigotRemapStage stage = stage(true, "D1", "D2");
        assertThat(stage.prepare("D1", nms)).isNotEqualTo(nms);
        assertThat(stage.prepare("D2", cb)).isNotEqualTo(cb);
        assertThat(engineCalls).hasValue(2);
    }

    @Test
    void aJarThatNeverMentionsTheGameReadsNoMappingAndLogsNothing() throws IOException {
        MappingsProvider forbidden =
                () -> {
                    throw new AssertionError("the mapping must not be read");
                };
        // Granted or not, with or without the explicit namespace, plugin or library.
        for (String namespace : new String[] {null, "spigot"}) {
            Path jar = jar("n" + namespace, namespace, false, "uses org/bukkit/entity/Player only");
            SpigotRemapStage stage = stage(true, forbidden, "N" + namespace);
            assertThat(stage.prepare("N" + namespace, jar)).isEqualTo(jar);
            assertThat(stage.prepare("N" + namespace, jar, MappingNamespace.Kind.LIBRARY))
                    .isEqualTo(jar);
            stage.release();
        }
        assertThat(providerCalls).hasValue(0);
        assertThat(engineCalls).hasValue(0);
        assertThat(lines).isEmpty();
        assertThat(dir.resolve(".eris")).doesNotExist();
    }

    @Test
    void namesThatSanitiseToTheSameStringKeepTheirOwnCacheEntries() throws IOException {
        Path a = jar("a", "spigot", false, NMS_CLASS);
        Path b = jar("b", "spigot", false, NMS_CLASS + " b");
        SpigotRemapStage stage = stage(true, "My:Plugin", "My/Plugin");
        Path outA = stage.prepare("My:Plugin", a);
        Path outB = stage.prepare("My/Plugin", b);
        assertThat(outA).isNotEqualTo(outB);
        assertThat(outA).exists();
        assertThat(outB).exists();
        // And a rerun of each still hits its own entry.
        assertThat(stage(true, "My:Plugin", "My/Plugin").prepare("My:Plugin", a)).isEqualTo(outA);
        assertThat(engineCalls).hasValue(2);
    }

    @Test
    void releaseTellsTheHierarchyToDropItsCache() throws IOException {
        AtomicInteger released = new AtomicInteger();
        ClassHierarchy game =
                new ClassHierarchy() {
                    @Override
                    public List<String> supertypes(String internalName) {
                        return null;
                    }

                    @Override
                    public void release() {
                        released.incrementAndGet();
                    }
                };
        new SpigotRemapStage(
                        true,
                        NmsGrants.parse(List.of()),
                        () -> Optional.of(tiny),
                        game,
                        engine,
                        dir.resolve("c"),
                        logger)
                .release();
        assertThat(released).hasValue(1);
    }

    // ---- the reflection index (ADR-017 Amendment C) ----------------------------------------

    @Test
    void theIndexIsPublishedOnACacheMissAndAgainOnACacheHit() throws IOException {
        Path jar = jar("w", "spigot", false, NMS_CLASS);
        indexStage(true, "W").prepare("W", jar);
        assertThat(ReflectionIndexHolder.current()).isNotNull();
        ReflectionIndexHolder.clear();
        // A new stage, as after a restart: the cache hits, the engine does not run, and the
        // member tables are still published, or member mapping would be off from the second run.
        indexStage(true, "W").prepare("W", jar);
        assertThat(engineCalls).hasValue(1);
        assertThat(ReflectionIndexHolder.current()).isNotNull();
        assertThat(
                        ReflectionIndexHolder.current()
                                .mojangClassName("net.minecraft.server.level.WorldServer"))
                .isEqualTo("net.minecraft.server.level.ServerLevel");
    }

    @Test
    void theIndexSurvivesReleaseAndIsBuiltOncePerStage() throws IOException {
        SpigotRemapStage stage = indexStage(true, "A", "B");
        stage.prepare("A", jar("a", "spigot", false, NMS_CLASS));
        ReflectionIndex first = ReflectionIndexHolder.current();
        stage.prepare("B", jar("b", "spigot", false, NMS_CLASS + " b"));
        assertThat(ReflectionIndexHolder.current()).isSameAs(first);
        stage.release();
        assertThat(ReflectionIndexHolder.current()).isSameAs(first);
        assertThat(providerCalls).hasValue(1);
    }

    @Test
    void noIndexWhenTheSwitchIsOffOrNoGrantedSpigotPluginNeedsTheFile() throws IOException {
        indexStage(false, "W").prepare("W", jar("w", "spigot", false, NMS_CLASS));
        assertThat(ReflectionIndexHolder.current()).isNull();
        providerCalls.set(0);
        // Granted but Mojang-mapped, ungranted Spigot-mapped, and no game names: the file is never
        // asked for, so nothing is parsed or published.
        SpigotRemapStage stage = indexStage(true, "M");
        stage.prepare("M", jar("m", "mojang+yarn", false, NMS_CLASS));
        stage.prepare("U", jar("u", "spigot", false, NMS_CLASS));
        stage.prepare("M", jar("p", "spigot", false, "plain"));
        assertThat(providerCalls).hasValue(0);
        assertThat(ReflectionIndexHolder.current()).isNull();
    }

    @Test
    void anUnreadableFileLeavesMemberMappingOffWithOneWarning() throws IOException {
        Files.writeString(tiny, "not a tiny file\n");
        lines.clear();
        assertThatThrownBy(() ->
                        indexStage(true, "W").prepare("W", jar("w", "spigot", false, NMS_CLASS)))
                .isInstanceOf(IOException.class); // the remap itself reports the bad file
        assertThat(ReflectionIndexHolder.current()).isNull();
        assertThat(lines)
                .anyMatch(l -> l.startsWith("WARNING") && l.contains("Reflection remapping"));
    }

    // ---- a cache hit never downloads (Amendment D, ruling 1) -------------------------------

    private SpigotRemapStage localStage(boolean publish, Path local, String... granted) {
        return new SpigotRemapStage(
                true,
                publish,
                NmsGrants.parse(List.of(granted)),
                () -> {
                    providerCalls.incrementAndGet();
                    return Optional.of(tiny);
                },
                ClassHierarchy.NONE,
                engine,
                dir.resolve(".eris").resolve("remapped"),
                local,
                logger);
    }

    @Test
    void aCacheHitWithTheLocalMappingFileMissingNeitherDownloadsNorFails() throws IOException {
        Path jar = jar("w", "spigot", false, NMS_CLASS);
        Path local = dir.resolve(".eris").resolve("mappings").resolve("reobf.tiny");
        Files.createDirectories(local.getParent());
        Files.copy(tiny, local);
        Path first = localStage(true, local, "W").prepare("W", jar);
        assertThat(providerCalls).hasValue(1);
        ReflectionIndexHolder.clear();
        Files.delete(local);
        providerCalls.set(0);
        lines.clear();
        // A restart with the file gone: the cached jar loads, the provider (which would download)
        // is not called, member mapping is off, with one warning.
        Path second = localStage(true, local, "W").prepare("W", jar);
        assertThat(second).isEqualTo(first);
        assertThat(providerCalls).hasValue(0);
        assertThat(engineCalls).hasValue(1);
        assertThat(ReflectionIndexHolder.current()).isNull();
        assertThat(lines).hasSize(1).first().asString().startsWith("WARNING");
    }

    @Test
    void aMissWithTheLocalFileMissingStillAsksTheProvider() throws IOException {
        Path local = dir.resolve(".eris").resolve("mappings").resolve("reobf.tiny");
        Path out = localStage(true, local, "W").prepare("W", jar("w", "spigot", false, NMS_CLASS));
        assertThat(providerCalls).hasValue(1);
        assertThat(out).isNotEqualTo(dir.resolve("w.jar"));
    }

    @Test
    void aCacheHitWithTheSwitchOffParsesNothingAndPublishesNothing() throws IOException {
        Path jar = jar("w", "spigot", false, NMS_CLASS);
        Path local = dir.resolve(".eris").resolve("mappings").resolve("reobf.tiny");
        Files.createDirectories(local.getParent());
        Files.copy(tiny, local);
        localStage(false, local, "W").prepare("W", jar);
        lines.clear();
        Files.delete(local); // no local file: with the switch off nothing may warn either
        Path again = localStage(false, local, "W").prepare("W", jar);
        assertThat(again).isNotEqualTo(jar);
        assertThat(ReflectionIndexHolder.current()).isNull();
        assertThat(lines).isEmpty();
        assertThat(providerCalls).hasValue(1);
    }

    // ---- read limits (ADR-036 Amendment D) -------------------------------------------------

    @Test
    void aClassOverTheLimitIsNotReadAndTheJarIsNotRemapped() throws IOException {
        Path jar = jar("w", "spigot", false, "x".repeat(200) + NMS_CLASS);
        SpigotRemapStage stage = stage(true, "W");
        stage.readLimits(() -> new ClassReadLimits(100, 1000));
        assertThat(stage.prepare("W", jar)).isEqualTo(jar);
        assertThat(providerCalls).hasValue(0);
        assertThat(lines).singleElement().asString().startsWith("WARNING").contains("a/Main.class");
    }

    @Test
    void theRemapItselfReadsWithinTheLimitsToo() throws IOException {
        Path jar = dir.resolve("big.jar");
        try (OutputStream out = Files.newOutputStream(jar);
                ZipOutputStream zip = new ZipOutputStream(out)) {
            entry(zip, "plugin.yml", "name: x\n".getBytes());
            // the first class is enough for the detection, the second one is only read to remap
            entry(zip, "a/Main.class", NMS_CLASS.getBytes(StandardCharsets.ISO_8859_1));
            entry(zip, "a/Big.class", new byte[200]);
        }
        SpigotRemapStage stage = stage(true, "W");
        stage.readLimits(() -> new ClassReadLimits(100, 1000));
        assertThatThrownBy(() -> stage.prepare("W", jar))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("a/Big.class");
    }
}
