// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockTypeInfo;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Picks and builds the {@code BlockData} class of a block: the base class plus the {@link
 * BlockDataTraits} interfaces the block has. A vanilla block has what {@code block-data.tsv} (taken
 * from Paper) lists. A mod's block has no Paper counterpart, so it gets only the general interfaces
 * whose property has exactly the value set Bukkit can express, plus the two sign types by name.
 * Either way a trait is dropped when the block lacks its property, so no getter can answer from a
 * property that is not there, and {@code waterlogged} always makes a block {@code Waterlogged}.
 *
 * <p>Each combination is one hidden class with a constructor only, defined on first use through the
 * given lookup, so that the facade's classes extend its {@code CraftBlockData}.
 */
public final class BlockDataClasses {

    private static final Set<String> BOOLEANS = Set.of("true", "false");
    private static final Set<String> HORIZONTAL = Set.of("north", "east", "south", "west");
    private static final Set<String> CUBE = Set.of("north", "east", "south", "west", "up", "down");

    private static final Set<String> RAIL_SHAPES =
            java.util.Arrays.stream(org.bukkit.block.data.Rail.Shape.values())
                    .map(shape -> shape.name().toLowerCase(java.util.Locale.ROOT))
                    .collect(java.util.stream.Collectors.toUnmodifiableSet());

    private enum Trait {
        DIRECTIONAL("Directional", BlockDataTraits.DirectionalData.class, "facing"),
        WATERLOGGED("Waterlogged", BlockDataTraits.WaterloggedData.class, "waterlogged"),
        AGEABLE("Ageable", BlockDataTraits.AgeableData.class, "age"),
        OPENABLE("Openable", BlockDataTraits.OpenableData.class, "open"),
        POWERABLE("Powerable", BlockDataTraits.PowerableData.class, "powered"),
        BISECTED("Bisected", BlockDataTraits.BisectedData.class, "half"),
        ORIENTABLE("Orientable", BlockDataTraits.OrientableData.class, "axis"),
        LEVELLED("Levelled", BlockDataTraits.LevelledData.class, "level"),
        LIGHTABLE("Lightable", BlockDataTraits.LightableData.class, "lit"),
        ROTATABLE("Rotatable", BlockDataTraits.RotatableData.class, "rotation"),
        ATTACHABLE("Attachable", BlockDataTraits.AttachableData.class, "attached"),
        MULTIPLE_FACING("MultipleFacing", BlockDataTraits.MultipleFacingData.class),
        FACE_ATTACHABLE("FaceAttachable", BlockDataTraits.FaceAttachableData.class, "face"),
        ANALOGUE_POWERABLE(
                "AnaloguePowerable", BlockDataTraits.AnaloguePowerableData.class, "power"),
        SNOWABLE("Snowable", BlockDataTraits.SnowableData.class, "snowy"),
        SLAB("Slab", BlockDataTraits.SlabData.class, "type", "waterlogged"),
        STAIRS("Stairs", BlockDataTraits.StairsData.class, "shape", "half", "facing"),
        DOOR("Door", BlockDataTraits.DoorData.class, "hinge", "half", "facing", "open"),
        TRAP_DOOR("TrapDoor", BlockDataTraits.TrapDoorData.class, "half", "facing", "open"),
        GATE("Gate", BlockDataTraits.GateData.class, "in_wall", "facing", "open"),
        BED("Bed", BlockDataTraits.BedData.class, "part", "occupied", "facing"),
        CHEST("Chest", BlockDataTraits.ChestData.class, "type", "facing", "waterlogged"),
        SNOW("Snow", BlockDataTraits.SnowData.class, "layers"),
        LEAVES("Leaves", BlockDataTraits.LeavesData.class, "distance", "persistent"),
        SIGN("Sign", BlockDataTraits.SignData.class, "rotation", "waterlogged"),
        WALL_SIGN("WallSign", BlockDataTraits.WallSignData.class, "facing", "waterlogged"),
        HANGING_SIGN(
                "HangingSign",
                BlockDataTraits.HangingSignData.class,
                "rotation",
                "attached",
                "waterlogged"),
        WALL_HANGING_SIGN(
                "WallHangingSign",
                BlockDataTraits.WallHangingSignData.class,
                "facing",
                "waterlogged"),
        FENCE("Fence", BlockDataTraits.FenceData.class, "waterlogged"),
        GLASS_PANE("GlassPane", BlockDataTraits.GlassPaneData.class, "waterlogged"),
        WALL("Wall", BlockDataTraits.WallData.class, "up", "north", "waterlogged"),
        SWITCH("Switch", BlockDataTraits.SwitchData.class, "face", "facing", "powered"),
        HANGABLE("Hangable", BlockDataTraits.HangableData.class, "hanging"),
        HATCHABLE("Hatchable", BlockDataTraits.HatchableData.class, "hatch"),
        BRUSHABLE("Brushable", BlockDataTraits.BrushableData.class, "dusted"),
        RAIL("Rail", BlockDataTraits.RailData.class, "shape"),
        REDSTONE_RAIL("RedstoneRail", BlockDataTraits.RedstoneRailData.class),
        LANTERN("Lantern", BlockDataTraits.LanternData.class),
        SAPLING("Sapling", BlockDataTraits.SaplingData.class, "stage"),
        BAMBOO("Bamboo", BlockDataTraits.BambooData.class, "leaves"),
        MANGROVE_PROPAGULE("MangrovePropagule", BlockDataTraits.MangrovePropaguleData.class),
        TURTLE_EGG("TurtleEgg", BlockDataTraits.TurtleEggData.class, "eggs"),
        AMETHYST_CLUSTER("AmethystCluster", BlockDataTraits.AmethystClusterData.class),
        BARREL("Barrel", BlockDataTraits.BarrelData.class),
        BEEHIVE("Beehive", BlockDataTraits.BeehiveData.class, "honey_level"),
        BELL("Bell", BlockDataTraits.BellData.class, "attachment"),
        DRIPLEAF("Dripleaf", BlockDataTraits.DripleafData.class),
        BIG_DRIPLEAF("BigDripleaf", BlockDataTraits.BigDripleafData.class, "tilt"),
        SMALL_DRIPLEAF("SmallDripleaf", BlockDataTraits.SmallDripleafData.class),
        BUBBLE_COLUMN("BubbleColumn", BlockDataTraits.BubbleColumnData.class, "drag"),
        CAKE("Cake", BlockDataTraits.CakeData.class, "bites"),
        SCULK_SENSOR("SculkSensor", BlockDataTraits.SculkSensorData.class, "sculk_sensor_phase"),
        CALIBRATED_SCULK_SENSOR(
                "CalibratedSculkSensor", BlockDataTraits.CalibratedSculkSensorData.class),
        CAMPFIRE("Campfire", BlockDataTraits.CampfireData.class, "signal_fire"),
        CANDLE("Candle", BlockDataTraits.CandleData.class, "candles"),
        CAVE_VINES_PLANT("CaveVinesPlant", BlockDataTraits.CaveVinesPlantData.class, "berries"),
        CAVE_VINES("CaveVines", BlockDataTraits.CaveVinesData.class),
        CHAIN("Chain", BlockDataTraits.ChainData.class),
        COCOA("Cocoa", BlockDataTraits.CocoaData.class),
        COMMAND_BLOCK("CommandBlock", BlockDataTraits.CommandBlockData.class, "conditional"),
        COMPARATOR("Comparator", BlockDataTraits.ComparatorData.class, "mode"),
        COPPER_BULB("CopperBulb", BlockDataTraits.CopperBulbData.class),
        CORAL_WALL_FAN("CoralWallFan", BlockDataTraits.CoralWallFanData.class),
        DAYLIGHT_DETECTOR(
                "DaylightDetector", BlockDataTraits.DaylightDetectorData.class, "inverted"),
        DECORATED_POT("DecoratedPot", BlockDataTraits.DecoratedPotData.class, "cracked"),
        DISPENSER("Dispenser", BlockDataTraits.DispenserData.class, "triggered"),
        END_PORTAL_FRAME("EndPortalFrame", BlockDataTraits.EndPortalFrameData.class, "eye"),
        ENDER_CHEST("EnderChest", BlockDataTraits.EnderChestData.class),
        FARMLAND("Farmland", BlockDataTraits.FarmlandData.class, "moisture"),
        FIRE("Fire", BlockDataTraits.FireData.class),
        FURNACE("Furnace", BlockDataTraits.FurnaceData.class),
        GLOW_LICHEN("GlowLichen", BlockDataTraits.GlowLichenData.class),
        GRINDSTONE("Grindstone", BlockDataTraits.GrindstoneData.class),
        HOPPER("Hopper", BlockDataTraits.HopperData.class, "enabled"),
        JIGSAW("Jigsaw", BlockDataTraits.JigsawData.class, "orientation"),
        JUKEBOX("Jukebox", BlockDataTraits.JukeboxData.class, "has_record"),
        LADDER("Ladder", BlockDataTraits.LadderData.class),
        LECTERN("Lectern", BlockDataTraits.LecternData.class, "has_book"),
        LIGHT("Light", BlockDataTraits.LightData.class),
        LIGHTNING_ROD("LightningRod", BlockDataTraits.LightningRodData.class),
        OBSERVER("Observer", BlockDataTraits.ObserverData.class),
        PINK_PETALS("PinkPetals", BlockDataTraits.PinkPetalsData.class, "flower_amount"),
        PISTON("Piston", BlockDataTraits.PistonData.class, "extended"),
        TECHNICAL_PISTON("TechnicalPiston", BlockDataTraits.TechnicalPistonData.class, "type"),
        PISTON_HEAD("PistonHead", BlockDataTraits.PistonHeadData.class, "short"),
        PITCHER_CROP("PitcherCrop", BlockDataTraits.PitcherCropData.class),
        REDSTONE_WALL_TORCH("RedstoneWallTorch", BlockDataTraits.RedstoneWallTorchData.class),
        REPEATER("Repeater", BlockDataTraits.RepeaterData.class, "delay", "locked"),
        RESPAWN_ANCHOR("RespawnAnchor", BlockDataTraits.RespawnAnchorData.class, "charges"),
        SCAFFOLDING("Scaffolding", BlockDataTraits.ScaffoldingData.class, "bottom", "distance"),
        SCULK_CATALYST("SculkCatalyst", BlockDataTraits.SculkCatalystData.class, "bloom"),
        SCULK_SHRIEKER(
                "SculkShrieker",
                BlockDataTraits.SculkShriekerData.class,
                "can_summon",
                "shrieking"),
        SCULK_VEIN("SculkVein", BlockDataTraits.SculkVeinData.class),
        SEA_PICKLE("SeaPickle", BlockDataTraits.SeaPickleData.class, "pickles"),
        SKULL("Skull", BlockDataTraits.SkullData.class),
        STRUCTURE_BLOCK("StructureBlock", BlockDataTraits.StructureBlockData.class, "mode"),
        TNT("TNT", BlockDataTraits.TNTData.class, "unstable"),
        TRIAL_SPAWNER(
                "TrialSpawner",
                BlockDataTraits.TrialSpawnerData.class,
                "trial_spawner_state",
                "ominous"),
        TRIPWIRE("Tripwire", BlockDataTraits.TripwireData.class, "disarmed"),
        TRIPWIRE_HOOK("TripwireHook", BlockDataTraits.TripwireHookData.class),
        VAULT("Vault", BlockDataTraits.VaultData.class, "vault_state", "ominous"),
        WALL_SKULL("WallSkull", BlockDataTraits.WallSkullData.class),
        CRAFTER(
                "Crafter",
                BlockDataTraits.CrafterData.class,
                "crafting",
                "triggered",
                "orientation"),
        POINTED_DRIPSTONE(
                "PointedDripstone",
                BlockDataTraits.PointedDripstoneData.class,
                "vertical_direction",
                "thickness"),
        BREWING_STAND(
                "BrewingStand",
                BlockDataTraits.BrewingStandData.class,
                "has_bottle_0",
                "has_bottle_1",
                "has_bottle_2"),
        CHISELED_BOOKSHELF(
                "ChiseledBookshelf",
                BlockDataTraits.ChiseledBookshelfData.class,
                "slot_0_occupied",
                "slot_1_occupied",
                "slot_2_occupied",
                "slot_3_occupied",
                "slot_4_occupied",
                "slot_5_occupied"),
        NOTE_BLOCK("NoteBlock", BlockDataTraits.NoteBlockData.class, "instrument", "note"),
        REDSTONE_WIRE(
                "RedstoneWire",
                BlockDataTraits.RedstoneWireData.class,
                "north",
                "east",
                "south",
                "west");

        final String apiName;
        final Class<?> type;
        final List<String> properties;

        Trait(String apiName, Class<?> type, String... properties) {
            this.apiName = apiName;
            this.type = type;
            this.properties = List.of(properties);
        }
    }

    private static final Map<String, Set<Trait>> VANILLA = table();

    private final MethodHandles.Lookup lookup;
    private final Class<? extends ErisBlockData> base;
    private final ConcurrentHashMap<String, MethodHandle> byKey = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Set<Trait>, MethodHandle> bySet = new ConcurrentHashMap<>();

    /**
     * @param lookup a full-privilege lookup of a class in the package the classes are defined in
     * @param base the class they extend; its {@code (ErisServer, String, Set)} constructor must be
     *     accessible to them
     */
    public BlockDataClasses(MethodHandles.Lookup lookup, Class<? extends ErisBlockData> base) {
        this.lookup = lookup;
        this.base = base;
    }

    /** New block data of the class of this block. */
    ErisBlockData create(ErisServer server, String state, Set<String> explicit) {
        String key = Blocks.keyOf(state);
        MethodHandle constructor = byKey.get(key);
        if (constructor == null) {
            // An unknown key stays uncached: it has no traits and costs no class.
            BlockTypeInfo info = server.blocks().info(key).orElse(null);
            constructor =
                    bySet.computeIfAbsent(
                            info == null ? Set.of() : traits(key, info.properties()), this::define);
            if (info != null) {
                byKey.put(key, constructor);
            }
        }
        try {
            return (ErisBlockData) constructor.invokeExact(server, state, explicit);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException(e);
        }
    }

    private static Set<Trait> traits(String key, Map<String, List<String>> properties) {
        EnumSet<Trait> traits = EnumSet.noneOf(Trait.class);
        if (key.startsWith("minecraft:")) {
            traits.addAll(VANILLA.getOrDefault(key, Set.of()));
        } else {
            modded(key, properties, traits);
        }
        if (only(properties, "waterlogged", BOOLEANS)) {
            traits.add(Trait.WATERLOGGED);
        }
        traits.removeIf(trait -> !hasProperties(trait, properties.keySet()));
        return traits;
    }

    /** Whether the block has the properties of the trait and of every trait it extends. */
    private static boolean hasProperties(Trait trait, Set<String> names) {
        for (Trait part : Trait.values()) {
            if (part.type.isAssignableFrom(trait.type) && !names.containsAll(part.properties)) {
                return false;
            }
        }
        return true;
    }

    /** Whether the block has the property and every value of it is one of {@code allowed}. */
    private static boolean only(
            Map<String, List<String>> properties, String name, Collection<String> allowed) {
        List<String> values = properties.get(name);
        return values != null && allowed.containsAll(values);
    }

    private static boolean integers(Map<String, List<String>> properties, String name) {
        List<String> values = properties.get(name);
        return values != null && values.stream().allMatch(v -> v.matches("\\d{1,9}"));
    }

    private static void modded(
            String key, Map<String, List<String>> properties, Set<Trait> traits) {
        if (only(properties, "facing", CUBE)) {
            traits.add(Trait.DIRECTIONAL);
        }
        if (integers(properties, "age")) {
            traits.add(Trait.AGEABLE);
        }
        if (only(properties, "open", BOOLEANS)) {
            traits.add(Trait.OPENABLE);
        }
        if (only(properties, "powered", BOOLEANS)) {
            traits.add(Trait.POWERABLE);
        }
        if (only(properties, "half", Set.of("top", "bottom"))
                || only(properties, "half", Set.of("upper", "lower"))) {
            traits.add(Trait.BISECTED);
        }
        if (only(properties, "axis", Set.of("x", "y", "z"))) {
            traits.add(Trait.ORIENTABLE);
        }
        if (only(properties, "lit", BOOLEANS)) {
            traits.add(Trait.LIGHTABLE);
        }
        if (only(properties, "hanging", BOOLEANS)) {
            traits.add(Trait.HANGABLE);
        }
        if (integers(properties, "hatch")) {
            traits.add(Trait.HATCHABLE);
        }
        if (integers(properties, "dusted")) {
            traits.add(Trait.BRUSHABLE);
        }
        if (only(properties, "shape", RAIL_SHAPES)) {
            traits.add(Trait.RAIL);
        }
        // Protection and shop plugins branch on the sign types; a mod's signs follow the names.
        if (key.endsWith("_hanging_sign") || !only(properties, "waterlogged", BOOLEANS)) {
            return;
        }
        if (key.endsWith("_wall_sign")) {
            if (only(properties, "facing", HORIZONTAL)) {
                traits.add(Trait.WALL_SIGN);
            }
        } else if (key.endsWith("_sign")
                && integers(properties, "rotation")
                && properties.get("rotation").size() == 16) {
            traits.add(Trait.SIGN);
        }
    }

    private MethodHandle define(Set<Trait> traits) {
        MethodType shape =
                MethodType.methodType(void.class, ErisServer.class, String.class, Set.class);
        MethodType erased =
                MethodType.methodType(
                        ErisBlockData.class, ErisServer.class, String.class, Set.class);
        try {
            if (traits.isEmpty()) {
                return lookup.findConstructor(base, shape).asType(erased);
            }
            MethodHandles.Lookup made = lookup.defineHiddenClass(generate(traits), true);
            return made.findConstructor(made.lookupClass(), shape).asType(erased);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot build a BlockData class of " + traits, e);
        }
    }

    private byte[] generate(Set<Trait> traits) {
        String name = lookup.lookupClass().getPackageName().replace('.', '/') + "/TypedBlockData";
        String parent = Type.getInternalName(base);
        String descriptor =
                Type.getMethodDescriptor(
                        Type.VOID_TYPE,
                        Type.getType(ErisServer.class),
                        Type.getType(String.class),
                        Type.getType(Set.class));
        List<String> interfaces = new ArrayList<>();
        for (Trait trait : traits) {
            interfaces.add(Type.getInternalName(trait.type));
        }
        ClassWriter writer = new ClassWriter(0);
        writer.visit(
                Opcodes.V21,
                Opcodes.ACC_FINAL | Opcodes.ACC_SUPER,
                name,
                null,
                parent,
                interfaces.toArray(String[]::new));
        MethodVisitor init = writer.visitMethod(0, "<init>", descriptor, null, null);
        init.visitCode();
        for (int slot = 0; slot < 4; slot++) {
            init.visitVarInsn(Opcodes.ALOAD, slot);
        }
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, parent, "<init>", descriptor, false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(4, 4);
        init.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static Map<String, Set<Trait>> table() {
        Map<String, Trait> byName = new HashMap<>();
        for (Trait trait : Trait.values()) {
            byName.put(trait.apiName, trait);
        }
        Map<String, Set<Trait>> table = new HashMap<>();
        try (InputStream in = BlockDataClasses.class.getResourceAsStream("block-data.tsv")) {
            if (in == null) {
                throw new IllegalStateException("block-data.tsv is missing from the binding jar");
            }
            BufferedReader reader =
                    new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                if (line.startsWith("#")) {
                    continue;
                }
                int tab = line.indexOf('\t');
                EnumSet<Trait> traits = EnumSet.noneOf(Trait.class);
                for (String name : line.substring(tab + 1).split(",")) {
                    traits.add(java.util.Objects.requireNonNull(byName.get(name), name));
                }
                table.put(line.substring(0, tab), traits);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return Map.copyOf(table);
    }
}
