// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.remap;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class JarMappingTest {

    private static final String WORLD = "net/minecraft/world/level/World";
    private static final String WORLD_SERVER = "net/minecraft/server/level/WorldServer";
    private static final String BLOCK = "net/minecraft/world/level/block/Block";

    private static SpigotMappings mappings() throws IOException {
        return SpigotMappings.of(TinyMappings.read(TinyMappingsTest.fixture()));
    }

    /** ServerLevel extends Level, in Mojang names, as the game's classes say. */
    private static final ClassHierarchy GAME =
            name ->
                    switch (name) {
                        case "net/minecraft/server/level/ServerLevel" ->
                                List.of(
                                        "net/minecraft/world/level/Level",
                                        "java/lang/AutoCloseable");
                        case "net/minecraft/world/level/Level" -> List.of("java/lang/Object");
                        case "java/lang/Object" -> List.of();
                        default -> null;
                    };

    @Test
    void mapsClassesAndTheCraftBukkitRelocation() throws IOException {
        JarMapping jar = new JarMapping(mappings(), GAME, LocalClasses.NONE);
        assertThat(jar.mapClass(WORLD)).isEqualTo("net/minecraft/world/level/Level");
        assertThat(jar.mapClass("org/bukkit/craftbukkit/v1_21_R1/CraftWorld"))
                .isEqualTo("org/bukkit/craftbukkit/CraftWorld");
        assertThat(jar.mapClass("org/bukkit/craftbukkit/v1_21_R1/util/CraftMagicNumbers"))
                .isEqualTo("org/bukkit/craftbukkit/util/CraftMagicNumbers");
        assertThat(jar.mapClass("org/bukkit/entity/Player")).isEqualTo("org/bukkit/entity/Player");
        assertThat(mappings().versionToken()).isEqualTo("v1_21_R1");
    }

    @Test
    void mapsDescriptorsAndSeparatesOverloadsByDescriptor() throws IOException {
        JarMapping jar = new JarMapping(mappings(), GAME, LocalClasses.NONE);
        assertThat(jar.mapDescriptor("(L" + WORLD + ";[L" + BLOCK + ";I)L" + WORLD_SERVER + ";"))
                .isEqualTo(
                        "(Lnet/minecraft/world/level/Level;[L"
                                + BLOCK
                                + ";I)Lnet/minecraft/server/level/ServerLevel;");
        // Two methods named "a" in World: the descriptor decides.
        assertThat(jar.mapMethod(WORLD, "a", "(I)L" + BLOCK + ";")).isEqualTo("getBlock");
        assertThat(jar.mapMethod(WORLD, "a", "(L" + BLOCK + ";)V")).isEqualTo("setBlock");
        assertThat(jar.mapMethod(WORLD, "a", "()V")).isEqualTo("a");
    }

    @Test
    void mapsFieldsByNameAndDescriptor() throws IOException {
        JarMapping jar = new JarMapping(mappings(), GAME, LocalClasses.NONE);
        assertThat(jar.mapField(WORLD, "b", "I")).isEqualTo("seaLevel");
        assertThat(jar.mapField(WORLD, "b", "Ljava/lang/String;")).isEqualTo("name");
        assertThat(jar.mapField(WORLD, "b", "J")).isEqualTo("b");
    }

    @Test
    void resolvesInheritedMembersThroughTheGameHierarchy() throws IOException {
        JarMapping jar = new JarMapping(mappings(), GAME, LocalClasses.NONE);
        // getBlock is declared on Level but called through WorldServer.
        assertThat(jar.mapMethod(WORLD_SERVER, "a", "(I)L" + BLOCK + ";")).isEqualTo("getBlock");
        assertThat(jar.mapField(WORLD_SERVER, "b", "I")).isEqualTo("seaLevel");
        assertThat(jar.mapMethod(WORLD_SERVER, "n", "()V")).isEqualTo("tickServer");
    }

    @Test
    void resolvesThroughThePluginsOwnClasses() throws IOException {
        // com/x/MyWorld extends WorldServer, overrides n() and shadows the field "b" (I).
        LocalClasses local =
                name ->
                        name.equals("com/x/MyWorld")
                                ? new LocalClasses.Shape(List.of(WORLD_SERVER), Set.of("b:I"))
                                : null;
        JarMapping jar = new JarMapping(mappings(), GAME, local);
        assertThat(jar.mapMethod("com/x/MyWorld", "n", "()V")).isEqualTo("tickServer");
        assertThat(jar.mapMethod("com/x/MyWorld", "a", "(I)L" + BLOCK + ";")).isEqualTo("getBlock");
        assertThat(jar.mapField("com/x/MyWorld", "b", "I")).isEqualTo("b");
        assertThat(jar.mapField("com/x/MyWorld", "b", "Ljava/lang/String;")).isEqualTo("name");
    }

    @Test
    void leavesUnknownOwnersAndJdkAlone() throws IOException {
        JarMapping jar = new JarMapping(mappings(), GAME, LocalClasses.NONE);
        assertThat(jar.mapMethod("java/util/List", "a", "()V")).isEqualTo("a");
        assertThat(jar.mapMethod("org/bukkit/entity/Player", "a", "()V")).isEqualTo("a");
        assertThat(jar.mapMethod("[I", "clone", "()Ljava/lang/Object;")).isEqualTo("clone");
        assertThat(jar.mapMethod(WORLD, "<init>", "()V")).isEqualTo("<init>");
    }

    @Test
    void reflectiveLookupsByNameAndParameters() throws IOException {
        JarMapping jar = new JarMapping(mappings(), GAME, LocalClasses.NONE);
        // "b" is ambiguous by name alone (two fields with different types): left alone.
        assertThat(jar.mapFieldByName(WORLD, "b", true)).isEqualTo("b");
        assertThat(jar.mapMethodByParameters(WORLD, "a", "(I)", true)).isEqualTo("getBlock");
        assertThat(jar.mapMethodByParameters(WORLD_SERVER, "a", "(I)", true)).isEqualTo("a");
        assertThat(jar.mapMethodByParameters(WORLD_SERVER, "a", "(I)", false))
                .isEqualTo("getBlock");
    }
}
