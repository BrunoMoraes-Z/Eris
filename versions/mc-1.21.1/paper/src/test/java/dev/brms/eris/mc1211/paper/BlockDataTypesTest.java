// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.Axis;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Ageable;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.FaceAttachable;
import org.bukkit.block.data.Levelled;
import org.bukkit.block.data.MultipleFacing;
import org.bukkit.block.data.Orientable;
import org.bukkit.block.data.Rotatable;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.block.data.type.Door;
import org.bukkit.block.data.type.Sign;
import org.bukkit.block.data.type.Slab;
import org.bukkit.block.data.type.Snow;
import org.bukkit.block.data.type.Stairs;
import org.bukkit.block.data.type.Switch;
import org.bukkit.block.data.type.Wall;
import org.bukkit.block.data.type.WallSign;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** The typed block data of every vanilla block, against what Paper implements for it. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BlockDataTypesTest {

    private static final List<String> TYPED =
            List.of(
                    ("Directional Waterlogged Ageable Openable Powerable Bisected Orientable"
                                    + " Levelled Lightable Rotatable Attachable MultipleFacing"
                                    + " FaceAttachable AnaloguePowerable Snowable type.Slab"
                                    + " type.Stairs type.Door type.TrapDoor type.Gate type.Bed"
                                    + " type.Chest type.Snow type.Leaves type.Sign type.WallSign"
                                    + " type.HangingSign type.WallHangingSign type.Fence"
                                    + " type.GlassPane type.Wall type.Switch")
                            .split(" "));

    private final FakeBridge bridge = new FakeBridge();
    private final Map<String, List<String>> paper = new LinkedHashMap<>();
    private PaperBinding binding;

    @BeforeAll
    void start(@TempDir Path tmp) throws Exception {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
        register();
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private void register() throws Exception {
        try (var reader =
                new BufferedReader(
                        new InputStreamReader(
                                getClass().getResourceAsStream("paper-blocks.tsv"),
                                StandardCharsets.UTF_8))) {
            for (String line : reader.lines().filter(l -> !l.startsWith("#")).toList()) {
                String[] columns = line.split("\t", -1);
                Map<String, List<String>> properties = new LinkedHashMap<>();
                for (String property : columns[2].split(" ")) {
                    if (!property.isEmpty()) {
                        String[] pair = property.split(":");
                        properties.put(pair[0], List.of(pair[1].split(",")));
                    }
                }
                block(columns[0], properties);
                paper.put(columns[0], Arrays.asList(columns[1].split(",")));
            }
        }
        // Mods' blocks: the same property names, with and without Bukkit's value sets.
        block(
                "somemod:gadget",
                Map.of(
                        "facing", List.of("north", "south", "east", "west"),
                        "half", List.of("top", "bottom"),
                        "shape", List.of("straight"),
                        "open", List.of("false", "true")));
        block(
                "somemod:odd",
                Map.of(
                        "facing", List.of("forward", "back"),
                        "half", List.of("left", "right"),
                        "age", List.of("young", "old")));
        block(
                "somemod:maple_sign",
                Map.of(
                        "rotation",
                        java.util.stream.IntStream.range(0, 16)
                                .mapToObj(Integer::toString)
                                .toList(),
                        "waterlogged",
                        List.of("true", "false")));
        block("somemod:warning_sign", Map.of());
    }

    private void block(String key, Map<String, List<String>> properties) {
        ((FakeBlocks) bridge.blocks())
                .add(key, properties, false, true, true, false, "minecraft:stone");
    }

    private static BlockData data(String text) {
        return Bukkit.createBlockData(text);
    }

    private static BlockData defaultData(String key) {
        var server = (ErisServer) Bukkit.getServer();
        return server.blocks().defaultData(key);
    }

    private static Class<?> api(String name) throws ClassNotFoundException {
        return Class.forName("org.bukkit.block.data." + name);
    }

    @Test
    void everyVanillaBlockHasExactlyPapersTypedInterfaces() throws Exception {
        List<String> wrong = new ArrayList<>();
        for (var block : paper.entrySet()) {
            BlockData data = defaultData(block.getKey());
            for (String type : TYPED) {
                if (api(type).isInstance(data) != block.getValue().contains(type)) {
                    wrong.add(block.getKey() + " " + type);
                }
            }
        }
        assertThat(paper).hasSize(1060);
        assertThat(wrong).isEmpty();
    }

    @Test
    void everyGetterAnswersAndItsSetterTakesTheAnswerBack() throws Exception {
        int calls = 0;
        for (var block : paper.entrySet()) {
            BlockData data = defaultData(block.getKey());
            String before = data.getAsString();
            for (String type : TYPED) {
                Class<?> api = api(type);
                if (!api.isInstance(data)) {
                    continue;
                }
                for (Method method : api.getMethods()) {
                    if (method.getDeclaringClass() == BlockData.class
                            || java.lang.reflect.Modifier.isStatic(method.getModifiers())) {
                        continue;
                    }
                    String name = method.getName();
                    if (method.getParameterCount() == 0 && !name.equals("clone")) {
                        calls++;
                        Object value = invoke(method, data);
                        String setter = name.replaceFirst("^(get|is)", "set");
                        for (Method set : api.getMethods()) {
                            if (set.getName().equals(setter) && set.getParameterCount() == 1) {
                                invoke(set, data, value);
                                assertThat(data.getAsString()).as(block.getKey()).isEqualTo(before);
                            }
                        }
                    }
                }
            }
        }
        assertThat(calls).isGreaterThan(2000);
    }

    private static Object invoke(Method method, Object target, Object... args) {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException | IllegalAccessException e) {
            throw new AssertionError(method + " on " + target, e);
        }
    }

    @Test
    @SuppressWarnings("deprecation") // Switch.Face
    void settersWriteTheGamesValueNames() {
        Stairs stairs = (Stairs) defaultData("minecraft:oak_stairs");
        stairs.setShape(Stairs.Shape.INNER_LEFT);
        stairs.setHalf(Bisected.Half.TOP);
        stairs.setFacing(BlockFace.WEST);
        stairs.setWaterlogged(true);
        assertThat(stairs.getAsString())
                .isEqualTo(
                        "minecraft:oak_stairs[facing=west,half=top,shape=inner_left,waterlogged=true]");

        Door door = (Door) defaultData("minecraft:oak_door");
        door.setHalf(Bisected.Half.TOP);
        door.setHinge(Door.Hinge.RIGHT);
        door.setOpen(!door.isOpen());
        assertThat(door.getAsString()).contains("half=upper", "hinge=right");
        assertThat(door.getHalf()).isEqualTo(Bisected.Half.TOP);

        Slab slab = (Slab) data("oak_slab[type=double]");
        assertThat(slab.getType()).isEqualTo(Slab.Type.DOUBLE);

        Switch lever = (Switch) defaultData("minecraft:lever");
        lever.setFace(Switch.Face.CEILING);
        assertThat(lever.getAttachedFace()).isEqualTo(FaceAttachable.AttachedFace.CEILING);

        Wall wall = (Wall) defaultData("minecraft:cobblestone_wall");
        wall.setHeight(BlockFace.EAST, Wall.Height.TALL);
        assertThat(wall.getHeight(BlockFace.EAST)).isEqualTo(Wall.Height.TALL);
        assertThat(wall.getAsString()).contains("east=tall");

        MultipleFacing fence = (MultipleFacing) defaultData("minecraft:oak_fence");
        fence.setFace(BlockFace.NORTH, true);
        fence.setFace(BlockFace.SOUTH, false);
        fence.setFace(BlockFace.EAST, false);
        fence.setFace(BlockFace.WEST, false);
        assertThat(fence.getFaces()).containsExactly(BlockFace.NORTH);
        assertThat(fence.getAllowedFaces())
                .containsExactlyInAnyOrder(
                        BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST);

        Rotatable head = (Rotatable) defaultData("minecraft:player_head");
        head.setRotation(BlockFace.WEST_SOUTH_WEST);
        assertThat(head.getAsString()).contains("rotation=3");
    }

    @Test
    void limitsComeFromTheBlock() {
        assertThat(((Ageable) defaultData("minecraft:wheat")).getMaximumAge()).isEqualTo(7);
        Levelled cauldron = (Levelled) defaultData("minecraft:water_cauldron");
        assertThat(cauldron.getMinimumLevel()).isEqualTo(1);
        assertThat(cauldron.getMaximumLevel()).isEqualTo(3);
        Snow snow = (Snow) defaultData("minecraft:snow");
        assertThat(snow.getMinimumLayers()).isEqualTo(1);
        assertThat(snow.getMaximumLayers()).isEqualTo(8);
        assertThat(((Directional) defaultData("minecraft:chest")).getFaces())
                .containsExactlyInAnyOrder(
                        BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST);
        assertThat(((Orientable) defaultData("minecraft:nether_portal")).getAxes())
                .containsExactlyInAnyOrder(Axis.X, Axis.Z);
    }

    /** The exception types are Paper's, probed against the server jar. */
    @Test
    void impossibleValuesAreRefusedAndChangeNothing() {
        Directional stairs = (Directional) defaultData("minecraft:oak_stairs");
        String before = stairs.getAsString();
        assertThatThrownBy(() -> stairs.setFacing(BlockFace.UP))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> stairs.setFacing(BlockFace.NORTH_EAST))
                .isInstanceOf(NullPointerException.class);
        assertThat(stairs.getAsString()).isEqualTo(before);

        Ageable wheat = (Ageable) defaultData("minecraft:wheat");
        assertThatThrownBy(() -> wheat.setAge(8)).isInstanceOf(IllegalArgumentException.class);
        assertThat(wheat.getAge()).isZero();

        Rotatable sign = (Rotatable) defaultData("minecraft:oak_sign");
        assertThatThrownBy(() -> sign.setRotation(BlockFace.UP))
                .isInstanceOf(IllegalArgumentException.class);

        MultipleFacing fence = (MultipleFacing) defaultData("minecraft:oak_fence");
        assertThatThrownBy(() -> fence.hasFace(BlockFace.UP))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> fence.setFace(BlockFace.NORTH_EAST, true))
                .isInstanceOf(ArrayIndexOutOfBoundsException.class);

        Wall wall = (Wall) defaultData("minecraft:cobblestone_wall");
        assertThatThrownBy(() -> wall.getHeight(BlockFace.UP))
                .isInstanceOf(ArrayIndexOutOfBoundsException.class);

        Orientable portal = (Orientable) defaultData("minecraft:nether_portal");
        assertThatThrownBy(() -> portal.setAxis(Axis.Y))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void cloneKeepsTheTypeAndIsIndependent() {
        Stairs stairs = (Stairs) defaultData("minecraft:oak_stairs");
        Stairs copy = (Stairs) stairs.clone();
        copy.setShape(Stairs.Shape.OUTER_RIGHT);
        assertThat(stairs.getShape()).isEqualTo(Stairs.Shape.STRAIGHT);
        assertThat(copy.getClass()).isSameAs(stairs.getClass());
    }

    @Test
    void mergeTakesOnlyParsedDataAndItsResultNamesNothing() {
        BlockData base = data("oak_stairs[facing=east]");
        BlockData merged = base.merge(data("oak_stairs[half=top]"));
        assertThat(merged.getAsString()).contains("facing=east", "half=top");
        assertThat(merged.getAsString(true)).isEqualTo(merged.getAsString());
        assertThatThrownBy(() -> base.merge(merged))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Data not created via string parsing");

        Stairs changed = (Stairs) data("oak_stairs[half=top]");
        changed.setWaterlogged(true);
        assertThatThrownBy(() -> base.merge(changed)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> base.merge(data("oak_slab[type=top]")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("different types");
    }

    @Test
    void aModdedBlockGetsOnlyWhatItsPropertiesExpress() {
        BlockData gadget = defaultData("somemod:gadget");
        assertThat(gadget)
                .isInstanceOf(Directional.class)
                .isInstanceOf(Bisected.class)
                .isInstanceOf(org.bukkit.block.data.Openable.class)
                .isNotInstanceOf(Stairs.class)
                .isNotInstanceOf(Waterlogged.class);
        assertThat(defaultData("somemod:odd"))
                .isNotInstanceOf(Directional.class)
                .isNotInstanceOf(Bisected.class)
                .isNotInstanceOf(Ageable.class);
        assertThat(defaultData("somemod:maple_sign")).isInstanceOf(Sign.class);
        assertThat(defaultData("somemod:warning_sign"))
                .isNotInstanceOf(Sign.class)
                .isNotInstanceOf(WallSign.class);
        assertThat(Material.STONE.createBlockData()).isNotInstanceOf(Directional.class);
    }
}
