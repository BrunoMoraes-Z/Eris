// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Proves each rule fails on a violating class, not only that it passes on clean code. Fixtures are
 * compiled at test time into temporary directories, so no forbidden dependency exists in the real
 * source tree.
 */
class ErisRulesTest {

    @TempDir Path tmp;

    @Test
    void cleanClassPassesEveryProfile() throws IOException {
        Path classes =
                compile(
                        "classes",
                        Map.of(
                                "dev/brms/eris/fixture/Clean.java",
                                "package dev.brms.eris.fixture; public class Clean {}"));

        assertThat(ArchitectureCheck.violations(ArchitectureProfile.CORE, List.of(classes)))
                .isEmpty();
        assertThat(ArchitectureCheck.violations(ArchitectureProfile.BOOTSTRAP, List.of(classes)))
                .isEmpty();
        assertThat(ArchitectureCheck.violations(ArchitectureProfile.VERSIONED, List.of(classes)))
                .isEmpty();
        assertThat(
                        ArchitectureCheck.violations(
                                ArchitectureProfile.VERSIONED_BOOT, List.of(classes)))
                .isEmpty();
    }

    @Test
    void emptyModulePasses() throws IOException {
        Path empty = Files.createDirectories(tmp.resolve("empty"));

        assertThat(ArchitectureCheck.violations(ArchitectureProfile.CORE, List.of(empty)))
                .isEmpty();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "net.minecraft.world.Level",
                "com.mojang.brigadier.Command",
                "net.neoforged.fml.ModLoader",
                "cpw.mods.modlauncher.Launcher",
                "org.bukkit.Bukkit",
                "io.papermc.paper.Paper",
                "com.destroystokyo.paper.Legacy",
                "org.spigotmc.Spigot",
                "org.objectweb.asm.ClassReader"
            })
    void forbiddenPackagesAreRejectedOutsideVersionsButAllowedInside(String forbiddenClass)
            throws IOException {
        int dot = forbiddenClass.lastIndexOf('.');
        String pkg = forbiddenClass.substring(0, dot);
        String simple = forbiddenClass.substring(dot + 1);
        Path stubs =
                compile(
                        "stubs",
                        Map.of(
                                forbiddenClass.replace('.', '/') + ".java",
                                "package " + pkg + "; public class " + simple + " {}"));
        Path classes =
                compile(
                        "classes",
                        Map.of(
                                "dev/brms/eris/fixture/Offender.java",
                                "package dev.brms.eris.fixture; public class Offender { "
                                        + forbiddenClass
                                        + " field; }"),
                        stubs);

        List<String> core =
                ArchitectureCheck.violations(ArchitectureProfile.CORE, List.of(classes));
        assertThat(core).isNotEmpty();
        assertThat(String.join("\n", core)).contains("Offender").contains(forbiddenClass);
        assertThat(ArchitectureCheck.violations(ArchitectureProfile.BOOTSTRAP, List.of(classes)))
                .isNotEmpty();
        assertThat(ArchitectureCheck.violations(ArchitectureProfile.VERSIONED, List.of(classes)))
                .isEmpty();
        assertThat(
                        ArchitectureCheck.violations(
                                ArchitectureProfile.VERSIONED_BOOT, List.of(classes)))
                .isEmpty();
    }

    @Test
    void publicOrProtectedStaticMutatorsInTheRemapPackageAreRejected() throws IOException {
        for (String method :
                List.of(
                        "public static void publish(Object o) {}",
                        "public static void clear() {}",
                        "protected static void reset() {}",
                        "public static void setIndex(Object o) {}")) {
            Path classes =
                    compile(
                            "mut" + Math.abs(method.hashCode()),
                            Map.of(
                                    "dev/brms/eris/plugin/remap/Holder.java",
                                    "package dev.brms.eris.plugin.remap; public class Holder { "
                                            + method
                                            + " }"));
            assertThat(
                            String.join(
                                    "\n",
                                    ArchitectureCheck.violations(
                                            ArchitectureProfile.CORE, List.of(classes))))
                    .as(method)
                    .contains("Holder");
        }
        Path ok =
                compile(
                        "mutok",
                        Map.of(
                                "dev/brms/eris/plugin/remap/Holder.java",
                                "package dev.brms.eris.plugin.remap; public class Holder {"
                                        + " static void publish(Object o) {} public static Object"
                                        + " current() { return null; } }"));
        assertThat(ArchitectureCheck.violations(ArchitectureProfile.CORE, List.of(ok))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "dev.brms.eris.mc1211.boot.BootAgent",
                "dev.brms.eris.mc1211.platform.Hook",
                "dev.brms.eris.mc261.boot.BootAgent"
            })
    void versionPackagesAreRejectedOutsideVersions(String versionClass) throws IOException {
        Path classes = offenderUsing(versionClass);

        for (ArchitectureProfile profile :
                List.of(ArchitectureProfile.CORE, ArchitectureProfile.BOOTSTRAP)) {
            assertThat(String.join("\n", ArchitectureCheck.violations(profile, List.of(classes))))
                    .as(profile.name())
                    .contains("Offender")
                    .contains(versionClass);
        }
        for (ArchitectureProfile profile :
                List.of(ArchitectureProfile.VERSIONED, ArchitectureProfile.VERSIONED_BOOT)) {
            assertThat(ArchitectureCheck.violations(profile, List.of(classes)))
                    .as(profile.name())
                    .isEmpty();
        }
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "dev.brms.eris.bootstrap.Main",
                "dev.brms.eris.bootstrap.core.LaunchRequest"
            })
    void bootstrapPackagesAreOnlyForBootstrapModulesAndBootModules(String bootstrapClass)
            throws IOException {
        Path classes = offenderUsing(bootstrapClass);

        for (ArchitectureProfile profile :
                List.of(ArchitectureProfile.CORE, ArchitectureProfile.VERSIONED)) {
            assertThat(String.join("\n", ArchitectureCheck.violations(profile, List.of(classes))))
                    .as(profile.name())
                    .contains("Offender")
                    .contains(bootstrapClass);
        }
        for (ArchitectureProfile profile :
                List.of(ArchitectureProfile.BOOTSTRAP, ArchitectureProfile.VERSIONED_BOOT)) {
            assertThat(ArchitectureCheck.violations(profile, List.of(classes)))
                    .as(profile.name())
                    .isEmpty();
        }
    }

    @Test
    void platformClassesImportingTheBootstrapAreRejected() throws IOException {
        Path stubs =
                compile(
                        "stubs",
                        Map.of(
                                "dev/brms/eris/bootstrap/core/ServerLauncher.java",
                                "package dev.brms.eris.bootstrap.core; public interface ServerLauncher {}"));
        Path classes =
                compile(
                        "classes",
                        Map.of(
                                "dev/brms/eris/mc1211/platform/BadPlatform.java",
                                "package dev.brms.eris.mc1211.platform; public class BadPlatform {"
                                        + " dev.brms.eris.bootstrap.core.ServerLauncher launcher; }"),
                        stubs);

        assertThat(
                        String.join(
                                "\n",
                                ArchitectureCheck.violations(
                                        ArchitectureProfile.VERSIONED, List.of(classes))))
                .contains("BadPlatform")
                .contains("dev.brms.eris.bootstrap");
    }

    private static final List<ArchitectureProfile> PAPER_PROFILES =
            List.of(ArchitectureProfile.PAPER_BINDING, ArchitectureProfile.PAPER_FIXTURE);

    @ParameterizedTest
    @ValueSource(
            strings = {
                "net.minecraft.world.Level",
                "com.mojang.authlib.GameProfile",
                "net.neoforged.fml.ModLoader",
                "cpw.mods.modlauncher.Launcher"
            })
    void paperModulesRejectMinecraftAndLoaderClasses(String forbiddenClass) throws IOException {
        Path classes = offenderUsing(forbiddenClass);

        for (ArchitectureProfile profile : PAPER_PROFILES) {
            assertThat(String.join("\n", ArchitectureCheck.violations(profile, List.of(classes))))
                    .as(profile.name())
                    .contains("Offender")
                    .contains(forbiddenClass);
        }
        assertThat(ArchitectureCheck.violations(ArchitectureProfile.VERSIONED, List.of(classes)))
                .isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"org.bukkit.Bukkit", "com.mojang.brigadier.Command"})
    void paperModulesMayUseThePaperApiAndBrigadier(String allowedClass) throws IOException {
        Path classes = offenderUsing(allowedClass);

        for (ArchitectureProfile profile : PAPER_PROFILES) {
            assertThat(ArchitectureCheck.violations(profile, List.of(classes)))
                    .as(profile.name())
                    .isEmpty();
        }
        assertThat(ArchitectureCheck.violations(ArchitectureProfile.CORE, List.of(classes)))
                .isNotEmpty();
    }

    @Test
    void paperBindingMayHoldOnlyTheLoaderLibraryReplacementOutsideTheRoot() throws IOException {
        Path allowed =
                compile(
                        "allowed",
                        Map.of(
                                "io/papermc/paper/plugin/loader/library/impl/Shadowed.java",
                                "package io.papermc.paper.plugin.loader.library.impl;"
                                        + " public class Shadowed {}"));
        Path stray =
                compile(
                        "stray",
                        Map.of(
                                "io/papermc/paper/Stray.java",
                                "package io.papermc.paper; public class Stray {}"));
        Path mcStub =
                compile(
                        "mcstub",
                        Map.of(
                                "net/minecraft/world/level/Level.java",
                                "package net.minecraft.world.level; public class Level {}"));
        Path minecraft =
                compile(
                        "minecraft",
                        Map.of(
                                "io/papermc/paper/plugin/loader/library/impl/Bad.java",
                                "package io.papermc.paper.plugin.loader.library.impl;"
                                        + " public class Bad { net.minecraft.world.level.Level"
                                        + " field; }"),
                        mcStub);

        assertThat(
                        ArchitectureCheck.violations(
                                ArchitectureProfile.PAPER_BINDING, List.of(allowed)))
                .isEmpty();
        assertThat(ArchitectureCheck.violations(ArchitectureProfile.PAPER_BINDING, List.of(stray)))
                .isNotEmpty();
        assertThat(ArchitectureCheck.violations(ArchitectureProfile.CORE, List.of(allowed)))
                .isNotEmpty();
        assertThat(
                        String.join(
                                "\n",
                                ArchitectureCheck.violations(
                                        ArchitectureProfile.PAPER_BINDING, List.of(minecraft))))
                .contains("net.minecraft");
    }

    @Test
    void paperBindingMustNotImportPlatformOrBoot() throws IOException {
        for (String other :
                List.of(
                        "dev.brms.eris.mc1211.platform.Hook",
                        "dev.brms.eris.mc1211.boot.BootAgent")) {
            Path classes = offenderUsing(other);

            assertThat(
                            String.join(
                                    "\n",
                                    ArchitectureCheck.violations(
                                            ArchitectureProfile.PAPER_BINDING, List.of(classes))))
                    .contains("Offender")
                    .contains(other);
            assertThat(
                            ArchitectureCheck.violations(
                                    ArchitectureProfile.PAPER_FIXTURE, List.of(classes)))
                    .isNotEmpty();
        }
    }

    @Test
    void bridgeApiMustNotImportPluginRuntime() throws IOException {
        Path stubs =
                compile(
                        "stubs",
                        Map.of(
                                "dev/brms/eris/plugin/Engine.java",
                                "package dev.brms.eris.plugin; public class Engine {}"));
        Path offender =
                compile(
                        "bridge",
                        Map.of(
                                "dev/brms/eris/bridge/Leaky.java",
                                "package dev.brms.eris.bridge; public class Leaky {"
                                        + " dev.brms.eris.plugin.Engine engine; }"),
                        stubs);
        Path consumer =
                compile(
                        "consumer",
                        Map.of(
                                "dev/brms/eris/paperish/Uses.java",
                                "package dev.brms.eris.paperish; public class Uses {"
                                        + " dev.brms.eris.plugin.Engine engine; }"),
                        stubs);

        assertThat(
                        String.join(
                                "\n",
                                ArchitectureCheck.violations(
                                        ArchitectureProfile.CORE, List.of(offender))))
                .contains("Leaky")
                .contains("dev.brms.eris.plugin.Engine");
        assertThat(ArchitectureCheck.violations(ArchitectureProfile.CORE, List.of(consumer)))
                .isEmpty();
    }

    /** Compiles {@code dev.brms.eris.fixture.Offender}, which has a field of the given class. */
    private Path offenderUsing(String fullyQualifiedClass) throws IOException {
        int dot = fullyQualifiedClass.lastIndexOf('.');
        Path stubs =
                compile(
                        "stubs",
                        Map.of(
                                fullyQualifiedClass.replace('.', '/') + ".java",
                                "package "
                                        + fullyQualifiedClass.substring(0, dot)
                                        + "; public class "
                                        + fullyQualifiedClass.substring(dot + 1)
                                        + " {}"));
        return compile(
                "classes",
                Map.of(
                        "dev/brms/eris/fixture/Offender.java",
                        "package dev.brms.eris.fixture; public class Offender { "
                                + fullyQualifiedClass
                                + " field; }"),
                stubs);
    }

    @Test
    void nativeHandleIsCallableOnlyFromPlatformAndCraftBukkit() throws IOException {
        Path stubs =
                compile(
                        "stubs",
                        Map.of(
                                "dev/brms/eris/bridge/PlayerBridge.java",
                                "package dev.brms.eris.bridge; public interface PlayerBridge {"
                                        + " Object nativeHandle(); }"));
        Path classes =
                compile(
                        "classes",
                        Map.of(
                                "dev/brms/eris/fixture/Peeker.java",
                                "package dev.brms.eris.fixture; public class Peeker { Object peek("
                                        + "dev.brms.eris.bridge.PlayerBridge p) { return"
                                        + " p.nativeHandle(); } }"),
                        stubs);

        for (ArchitectureProfile profile :
                List.of(
                        ArchitectureProfile.CORE,
                        ArchitectureProfile.BOOTSTRAP,
                        ArchitectureProfile.PAPER_BINDING,
                        ArchitectureProfile.PAPER_FIXTURE)) {
            assertThat(String.join("\n", ArchitectureCheck.violations(profile, List.of(classes))))
                    .as(profile.name())
                    .contains("Peeker")
                    .contains("nativeHandle");
        }
        for (ArchitectureProfile profile :
                List.of(ArchitectureProfile.VERSIONED, ArchitectureProfile.CB_BINDING)) {
            assertThat(ArchitectureCheck.violations(profile, List.of(classes)))
                    .as(profile.name())
                    .isEmpty();
        }
    }

    @Test
    void craftBukkitProfileAllowsMinecraftAndItsOwnPackageButNotPlatform() throws IOException {
        Path stubs =
                compile(
                        "stubs",
                        Map.of(
                                "net/minecraft/server/level/ServerPlayer.java",
                                "package net.minecraft.server.level; public class ServerPlayer {}",
                                "dev/brms/eris/mc1211/platform/Hook.java",
                                "package dev.brms.eris.mc1211.platform; public class Hook {}"));
        Path good =
                compile(
                        "good",
                        Map.of(
                                "org/bukkit/craftbukkit/CraftPlayer.java",
                                "package org.bukkit.craftbukkit; public class CraftPlayer {"
                                        + " net.minecraft.server.level.ServerPlayer handle; }"),
                        stubs);
        assertThat(ArchitectureCheck.violations(ArchitectureProfile.CB_BINDING, List.of(good)))
                .isEmpty();
        Path bad =
                compile(
                        "bad",
                        Map.of(
                                "dev/brms/eris/craftbukkit/Bad.java",
                                "package dev.brms.eris.craftbukkit; public class Bad {"
                                        + " dev.brms.eris.mc1211.platform.Hook hook; }"),
                        stubs);
        assertThat(
                        String.join(
                                "\n",
                                ArchitectureCheck.violations(
                                        ArchitectureProfile.CB_BINDING, List.of(bad))))
                .contains("Bad")
                .contains("platform");
        // ADR-059: one server class by exact name, nothing else of its package.
        Path watchdog =
                compile(
                        "watchdog",
                        Map.of(
                                "org/spigotmc/WatchdogThread.java",
                                "package org.spigotmc; public class WatchdogThread {}"));
        assertThat(ArchitectureCheck.violations(ArchitectureProfile.CB_BINDING, List.of(watchdog)))
                .isEmpty();
        Path other =
                compile(
                        "other",
                        Map.of(
                                "org/spigotmc/RestartCommand.java",
                                "package org.spigotmc; public class RestartCommand {}"));
        assertThat(
                        String.join(
                                "\n",
                                ArchitectureCheck.violations(
                                        ArchitectureProfile.CB_BINDING, List.of(other))))
                .contains("RestartCommand");
    }

    @Test
    void lombokIsRejectedInEveryProfile() throws IOException {
        Path stubs =
                compile(
                        "stubs",
                        Map.of(
                                "lombok/Getter.java",
                                "package lombok; public @interface Getter {}"));
        Path classes =
                compile(
                        "classes",
                        Map.of(
                                "dev/brms/eris/fixture/UsesLombok.java",
                                "package dev.brms.eris.fixture; @lombok.Getter public class UsesLombok {}"),
                        stubs);

        for (ArchitectureProfile profile : ArchitectureProfile.values()) {
            assertThat(String.join("\n", ArchitectureCheck.violations(profile, List.of(classes))))
                    .as(profile.name())
                    .contains("UsesLombok")
                    .contains("lombok.Getter");
        }
    }

    @Test
    void classesOutsideTheRootPackageAreRejectedInEveryProfile() throws IOException {
        Path classes =
                compile(
                        "classes",
                        Map.of(
                                "org/example/Stray.java",
                                "package org.example; public class Stray {}"));

        for (ArchitectureProfile profile : ArchitectureProfile.values()) {
            assertThat(String.join("\n", ArchitectureCheck.violations(profile, List.of(classes))))
                    .as(profile.name())
                    .contains("org.example.Stray");
        }
    }

    private Path compile(String outName, Map<String, String> sources, Path... classpath)
            throws IOException {
        Path srcDir = Files.createDirectories(tmp.resolve(outName + "-src"));
        Path out = Files.createDirectories(tmp.resolve(outName));
        List<String> args = new ArrayList<>(List.of("-d", out.toString(), "-proc:none"));
        if (classpath.length > 0) {
            args.add("-cp");
            args.add(
                    String.join(
                            System.getProperty("path.separator"),
                            java.util.Arrays.stream(classpath).map(Path::toString).toList()));
        }
        for (Map.Entry<String, String> source : sources.entrySet()) {
            Path file = srcDir.resolve(source.getKey());
            Files.createDirectories(file.getParent());
            Files.writeString(file, source.getValue());
            args.add(file.toString());
        }
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertThat(compiler).as("tests must run on a JDK").isNotNull();
        int status = compiler.run(null, null, null, args.toArray(String[]::new));
        assertThat(status).as("fixture compilation").isZero();
        return out;
    }
}
