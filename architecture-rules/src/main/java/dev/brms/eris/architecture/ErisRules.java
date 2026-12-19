// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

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
                    "org.spigotmc..");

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

    /** Lombok is banned everywhere (project convention). */
    public static ArchRule noLombok() {
        return noClasses()
                .should()
                .dependOnClassesThat()
                .resideInAPackage("lombok..")
                .as("Lombok must not be used")
                .allowEmptyShould(true);
    }

    /** Every class lives under {@code dev.brms.eris}. */
    public static ArchRule classesUnderRootPackage() {
        return classes()
                .should()
                .resideInAPackage(ROOT_PACKAGE)
                .as("All classes must live under dev.brms.eris")
                .allowEmptyShould(true);
    }

    /** The rules that apply to a module with the given profile. */
    public static List<ArchRule> forProfile(ArchitectureProfile profile) {
        return switch (profile) {
            case CORE ->
                    List.of(noGameOrPluginApiDependencies(), noLombok(), classesUnderRootPackage());
            case VERSIONED -> List.of(noLombok(), classesUnderRootPackage());
        };
    }
}
