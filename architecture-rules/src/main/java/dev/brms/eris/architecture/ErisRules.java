// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaCall;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.properties.HasName;
import com.tngtech.archunit.core.domain.properties.HasOwner;
import com.tngtech.archunit.lang.ArchRule;
import java.util.List;

/** The architecture rules shared by every Eris module. */
public final class ErisRules {

    /** Packages that only {@code versions/*} modules may use. */
    public static final List<String> FORBIDDEN_OUTSIDE_VERSIONS =
            List.of(
                    "net.minecraft..",
                    "com.mojang..",
                    "net.neoforged..",
                    "cpw.mods..",
                    "org.bukkit..",
                    "io.papermc..",
                    "com.destroystokyo..",
                    "org.spigotmc..",
                    // ASM lives in the plugin layer (ADR-024), never in the game layer that holds
                    // plugin-runtime, where the only ASM is NeoForge's (ADR-017 Amendment B).
                    "org.objectweb.asm..");

    /** Packages of the per-version modules, for example {@code dev.brms.eris.mc1211.boot}. */
    public static final String VERSION_MODULE_PACKAGES = "dev.brms.eris.mc*..";

    /** Packages of the bootstrap modules ({@code bootstrap} and {@code bootstrap-core}). */
    public static final String BOOTSTRAP_PACKAGES = "dev.brms.eris.bootstrap..";

    /** Root package of every class written in this repository. */
    public static final String ROOT_PACKAGE = "dev.brms.eris..";

    private ErisRules() {}

    /** Modules outside {@code versions/} must not depend on game, loader or plugin-API classes. */
    public static ArchRule noGameOrPluginApiDependencies() {
        return noClasses()
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(FORBIDDEN_OUTSIDE_VERSIONS.toArray(String[]::new))
                .as(
                        "Modules outside versions/ must not depend on Minecraft, NeoForge or Paper APIs")
                .allowEmptyShould(true);
    }

    /** Only {@code versions/*} modules may import the per-version packages. */
    public static ArchRule noVersionModuleImports() {
        return noClasses()
                .should()
                .dependOnClassesThat()
                .resideInAPackage(VERSION_MODULE_PACKAGES)
                .as("Modules outside versions/ must not import dev.brms.eris.mc*..")
                .allowEmptyShould(true);
    }

    /**
     * Only the bootstrap modules and {@code versions/*}{@code /boot} may import the bootstrap
     * packages; nothing that runs in-game depends on the bootstrap.
     */
    public static ArchRule noBootstrapImports() {
        return noClasses()
                .should()
                .dependOnClassesThat()
                .resideInAPackage(BOOTSTRAP_PACKAGES)
                .as(
                        "Only bootstrap, bootstrap-core and versions/*/boot may"
                                + " import dev.brms.eris.bootstrap..")
                .allowEmptyShould(true);
    }

    /**
     * Brigadier is part of the Paper API surface, so {@code com.mojang.brigadier..} is allowed; the
     * rest of Minecraft, NeoForge and the module loader are not.
     */
    public static ArchRule noMinecraftOrLoaderDependencies() {
        return noClasses()
                .should()
                .dependOnClassesThat(
                        JavaClass.Predicates.resideInAnyPackage(
                                        "net.minecraft..",
                                        "com.mojang..",
                                        "net.neoforged..",
                                        "cpw.mods..")
                                .and(
                                        DescribedPredicate.not(
                                                JavaClass.Predicates.resideInAPackage(
                                                        "com.mojang.brigadier.."))))
                .as(
                        "The Paper binding and fixtures must not depend on Minecraft, NeoForge or"
                                + " the module loader (com.mojang.brigadier is allowed)")
                .allowEmptyShould(true);
    }

    /** The Paper binding must not reach into the other per-version modules. */
    public static ArchRule paperDoesNotImportPlatformOrBoot() {
        return noClasses()
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage("dev.brms.eris.mc*.platform..", "dev.brms.eris.mc*.boot..")
                .as("versions/*/paper must not import versions/*/platform or versions/*/boot")
                .allowEmptyShould(true);
    }

    /**
     * Every plugin class loader sees {@code dev.brms.eris.plugin..}, so a public or protected
     * static mutator there ({@code publish}, {@code clear}, {@code reset}, {@code set*}) would let
     * any plugin change what the remap index or other shared state says for every other plugin
     * (ADR-017 Amendment D, ruling 6). Test seams live in {@code testFixtures}, which is not
     * scanned.
     */
    public static ArchRule noPublicStaticMutatorsInRemapPackage() {
        String names = "publish|clear|reset|set.*";
        ArchRule open =
                noMethods()
                        .that()
                        .areDeclaredInClassesThat()
                        .resideInAPackage("dev.brms.eris.plugin.remap..")
                        .and()
                        .areStatic()
                        .and()
                        .arePublic()
                        .should()
                        .haveNameMatching(names)
                        .allowEmptyShould(true);
        ArchRule inherited =
                noMethods()
                        .that()
                        .areDeclaredInClassesThat()
                        .resideInAPackage("dev.brms.eris.plugin.remap..")
                        .and()
                        .areStatic()
                        .and()
                        .areProtected()
                        .should()
                        .haveNameMatching(names)
                        .allowEmptyShould(true);
        return com.tngtech.archunit.lang.CompositeArchRule.of(open)
                .and(inherited)
                .as(
                        "No public or protected static publish, clear, reset or set* method in"
                                + " dev.brms.eris.plugin.remap");
    }

    /** The game contract must not know about the engines that consume it. */
    public static ArchRule bridgeDoesNotImportPluginRuntime() {
        return noClasses()
                .that()
                .resideInAPackage("dev.brms.eris.bridge..")
                .should()
                .dependOnClassesThat()
                .resideInAPackage("dev.brms.eris.plugin..")
                .as("bridge-api must not import plugin-runtime")
                .allowEmptyShould(true);
    }

    /**
     * {@code nativeHandle()} returns the live game object behind a bridge (roadmap G3). Only {@code
     * versions/*}{@code /platform} (the implementer) and {@code versions/*}{@code /craftbukkit} may
     * call it; this rule is part of every profile except {@code VERSIONED} and {@code CB_BINDING},
     * and {@code VERSIONED_BOOT}, which does not touch bridges.
     */
    public static ArchRule nativeHandleOnlyForPlatformAndCraftBukkit() {
        return noClasses()
                .should()
                .callMethodWhere(
                        JavaCall.Predicates.target(
                                        HasName.Predicates.name("nativeHandle")
                                                .or(HasName.Predicates.name("snapshotOfHandle"))
                                                .or(HasName.Predicates.name("applyToHandle")))
                                .and(
                                        JavaCall.Predicates.target(
                                                HasOwner.Predicates.With.owner(
                                                        JavaClass.Predicates.resideInAPackage(
                                                                "dev.brms.eris.bridge..")))))
                .as(
                        "Only versions/*/platform and versions/*/craftbukkit may call"
                                + " bridge nativeHandle(), snapshotOfHandle() or applyToHandle()")
                .allowEmptyShould(true);
    }

    /** The one server class outside CraftBukkit's package that plugins read by name (ADR-059). */
    public static final String WATCHDOG_CLASS = "org.spigotmc.WatchdogThread";

    /**
     * CraftBukkit-layer classes live under {@code dev.brms.eris} or the plugin-visible package,
     * except {@link #WATCHDOG_CLASS}, exempt by exact name.
     */
    public static ArchRule classesUnderRootOrCraftBukkitPackage() {
        return classes()
                .that()
                .doNotHaveFullyQualifiedName(WATCHDOG_CLASS)
                .should()
                .resideInAnyPackage(ROOT_PACKAGE, "org.bukkit.craftbukkit..")
                .as(
                        "All classes must live under dev.brms.eris or org.bukkit.craftbukkit,"
                                + " or be "
                                + WATCHDOG_CLASS
                                + " (ADR-059)")
                .allowEmptyShould(true);
    }

    /** Lombok is banned everywhere (project convention). */
    public static ArchRule noLombok() {
        return noClasses()
                .should()
                .dependOnClassesThat()
                .resideInAPackage("lombok..")
                .as("Lombok must not be used")
                .allowEmptyShould(true);
    }

    /** The one package outside {@code dev.brms.eris} a Paper binding may use (ADR-026). */
    public static final String PAPER_LOADER_LIBRARY_PACKAGE =
            "io.papermc.paper.plugin.loader.library.impl";

    /** Every class lives under {@code dev.brms.eris}. */
    public static ArchRule classesUnderRootPackage() {
        return classes()
                .should()
                .resideInAPackage(ROOT_PACKAGE)
                .as("All classes must live under dev.brms.eris")
                .allowEmptyShould(true);
    }

    /**
     * The Paper binding's classes live under {@code dev.brms.eris}, except the Eris replacements of
     * Paper API classes that must keep their Paper name to be the ones plugins get (ADR-026, {@code
     * MavenLibraryResolver}). The exemption is one package, so every other rule still applies to
     * those classes.
     */
    public static ArchRule classesUnderRootOrPaperLoaderLibraryPackage() {
        return classes()
                .should()
                .resideInAnyPackage(ROOT_PACKAGE, PAPER_LOADER_LIBRARY_PACKAGE)
                .as(
                        "All classes must live under dev.brms.eris, or in "
                                + PAPER_LOADER_LIBRARY_PACKAGE
                                + " for the ADR-026 replacement")
                .allowEmptyShould(true);
    }

    /** The rules that apply to a module with the given profile. */
    public static List<ArchRule> forProfile(ArchitectureProfile profile) {
        return switch (profile) {
            case CORE ->
                    List.of(
                            noGameOrPluginApiDependencies(),
                            noVersionModuleImports(),
                            noBootstrapImports(),
                            bridgeDoesNotImportPluginRuntime(),
                            noPublicStaticMutatorsInRemapPackage(),
                            nativeHandleOnlyForPlatformAndCraftBukkit(),
                            noLombok(),
                            classesUnderRootPackage());
            case BOOTSTRAP ->
                    List.of(
                            noGameOrPluginApiDependencies(),
                            noVersionModuleImports(),
                            nativeHandleOnlyForPlatformAndCraftBukkit(),
                            noLombok(),
                            classesUnderRootPackage());
            case VERSIONED -> List.of(noBootstrapImports(), noLombok(), classesUnderRootPackage());
            case VERSIONED_BOOT -> List.of(noLombok(), classesUnderRootPackage());
            case PAPER_BINDING ->
                    List.of(
                            noMinecraftOrLoaderDependencies(),
                            paperDoesNotImportPlatformOrBoot(),
                            nativeHandleOnlyForPlatformAndCraftBukkit(),
                            noBootstrapImports(),
                            noLombok(),
                            classesUnderRootOrPaperLoaderLibraryPackage());
            case CB_BINDING ->
                    // noVersionModuleImports does not apply: the layer is itself a versions/*
                    // module; paperDoesNotImportPlatformOrBoot already forbids platform and boot.
                    List.of(
                            paperDoesNotImportPlatformOrBoot(),
                            noBootstrapImports(),
                            noLombok(),
                            classesUnderRootOrCraftBukkitPackage());
            case PAPER_FIXTURE ->
                    List.of(
                            noMinecraftOrLoaderDependencies(),
                            noVersionModuleImports(),
                            nativeHandleOnlyForPlatformAndCraftBukkit(),
                            noBootstrapImports(),
                            noLombok(),
                            classesUnderRootPackage());
        };
    }
}
