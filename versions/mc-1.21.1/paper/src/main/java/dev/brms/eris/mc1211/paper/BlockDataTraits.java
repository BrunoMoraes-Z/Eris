// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.bukkit.Axis;
import org.bukkit.Instrument;
import org.bukkit.Note;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Ageable;
import org.bukkit.block.data.AnaloguePowerable;
import org.bukkit.block.data.Attachable;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.Brushable;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.FaceAttachable;
import org.bukkit.block.data.Hangable;
import org.bukkit.block.data.Hatchable;
import org.bukkit.block.data.Levelled;
import org.bukkit.block.data.Lightable;
import org.bukkit.block.data.MultipleFacing;
import org.bukkit.block.data.Openable;
import org.bukkit.block.data.Orientable;
import org.bukkit.block.data.Powerable;
import org.bukkit.block.data.Rail;
import org.bukkit.block.data.Rotatable;
import org.bukkit.block.data.Snowable;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.block.data.type.AmethystCluster;
import org.bukkit.block.data.type.Bamboo;
import org.bukkit.block.data.type.Barrel;
import org.bukkit.block.data.type.Bed;
import org.bukkit.block.data.type.Beehive;
import org.bukkit.block.data.type.Bell;
import org.bukkit.block.data.type.BigDripleaf;
import org.bukkit.block.data.type.BrewingStand;
import org.bukkit.block.data.type.BubbleColumn;
import org.bukkit.block.data.type.Cake;
import org.bukkit.block.data.type.CalibratedSculkSensor;
import org.bukkit.block.data.type.Campfire;
import org.bukkit.block.data.type.Candle;
import org.bukkit.block.data.type.CaveVines;
import org.bukkit.block.data.type.CaveVinesPlant;
import org.bukkit.block.data.type.Chain;
import org.bukkit.block.data.type.Chest;
import org.bukkit.block.data.type.ChiseledBookshelf;
import org.bukkit.block.data.type.Cocoa;
import org.bukkit.block.data.type.CommandBlock;
import org.bukkit.block.data.type.Comparator;
import org.bukkit.block.data.type.CopperBulb;
import org.bukkit.block.data.type.CoralWallFan;
import org.bukkit.block.data.type.Crafter;
import org.bukkit.block.data.type.DaylightDetector;
import org.bukkit.block.data.type.DecoratedPot;
import org.bukkit.block.data.type.Dispenser;
import org.bukkit.block.data.type.Door;
import org.bukkit.block.data.type.Dripleaf;
import org.bukkit.block.data.type.EndPortalFrame;
import org.bukkit.block.data.type.EnderChest;
import org.bukkit.block.data.type.Farmland;
import org.bukkit.block.data.type.Fence;
import org.bukkit.block.data.type.Fire;
import org.bukkit.block.data.type.Furnace;
import org.bukkit.block.data.type.Gate;
import org.bukkit.block.data.type.GlassPane;
import org.bukkit.block.data.type.GlowLichen;
import org.bukkit.block.data.type.Grindstone;
import org.bukkit.block.data.type.HangingSign;
import org.bukkit.block.data.type.Hopper;
import org.bukkit.block.data.type.Jigsaw;
import org.bukkit.block.data.type.Jukebox;
import org.bukkit.block.data.type.Ladder;
import org.bukkit.block.data.type.Lantern;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.block.data.type.Lectern;
import org.bukkit.block.data.type.Light;
import org.bukkit.block.data.type.LightningRod;
import org.bukkit.block.data.type.MangrovePropagule;
import org.bukkit.block.data.type.NoteBlock;
import org.bukkit.block.data.type.Observer;
import org.bukkit.block.data.type.PinkPetals;
import org.bukkit.block.data.type.Piston;
import org.bukkit.block.data.type.PistonHead;
import org.bukkit.block.data.type.PitcherCrop;
import org.bukkit.block.data.type.PointedDripstone;
import org.bukkit.block.data.type.RedstoneRail;
import org.bukkit.block.data.type.RedstoneWallTorch;
import org.bukkit.block.data.type.RedstoneWire;
import org.bukkit.block.data.type.Repeater;
import org.bukkit.block.data.type.RespawnAnchor;
import org.bukkit.block.data.type.Sapling;
import org.bukkit.block.data.type.Scaffolding;
import org.bukkit.block.data.type.SculkCatalyst;
import org.bukkit.block.data.type.SculkSensor;
import org.bukkit.block.data.type.SculkShrieker;
import org.bukkit.block.data.type.SculkVein;
import org.bukkit.block.data.type.SeaPickle;
import org.bukkit.block.data.type.Sign;
import org.bukkit.block.data.type.Skull;
import org.bukkit.block.data.type.Slab;
import org.bukkit.block.data.type.SmallDripleaf;
import org.bukkit.block.data.type.Snow;
import org.bukkit.block.data.type.Stairs;
import org.bukkit.block.data.type.StructureBlock;
import org.bukkit.block.data.type.Switch;
import org.bukkit.block.data.type.TNT;
import org.bukkit.block.data.type.TechnicalPiston;
import org.bukkit.block.data.type.TrapDoor;
import org.bukkit.block.data.type.TrialSpawner;
import org.bukkit.block.data.type.Tripwire;
import org.bukkit.block.data.type.TripwireHook;
import org.bukkit.block.data.type.TurtleEgg;
import org.bukkit.block.data.type.Vault;
import org.bukkit.block.data.type.Wall;
import org.bukkit.block.data.type.WallHangingSign;
import org.bukkit.block.data.type.WallSign;
import org.bukkit.block.data.type.WallSkull;

/**
 * The typed {@code BlockData} sub-interfaces, each as default methods over the state string
 * (ADR-022). {@link BlockDataClasses} combines the ones a block has into one class. Behaviour,
 * including which exception an impossible argument raises, is Paper 1.21.1's {@code CraftBlockData}
 * (probed against the server jar). Public because the CraftBukkit facade's loader defines classes
 * that implement them.
 */
public final class BlockDataTraits {

    private BlockDataTraits() {}

    /** The rotation values 0 to 15: 0 is south, increasing clockwise. */
    private static final BlockFace[] ROTATIONS = {
        BlockFace.SOUTH,
        BlockFace.SOUTH_SOUTH_WEST,
        BlockFace.SOUTH_WEST,
        BlockFace.WEST_SOUTH_WEST,
        BlockFace.WEST,
        BlockFace.WEST_NORTH_WEST,
        BlockFace.NORTH_WEST,
        BlockFace.NORTH_NORTH_WEST,
        BlockFace.NORTH,
        BlockFace.NORTH_NORTH_EAST,
        BlockFace.NORTH_EAST,
        BlockFace.EAST_NORTH_EAST,
        BlockFace.EAST,
        BlockFace.EAST_SOUTH_EAST,
        BlockFace.SOUTH_EAST,
        BlockFace.SOUTH_SOUTH_EAST
    };

    /** The six faces of a cube, the first six constants of {@link BlockFace}. */
    static final List<BlockFace> CUBE_FACES =
            List.of(
                    BlockFace.NORTH,
                    BlockFace.EAST,
                    BlockFace.SOUTH,
                    BlockFace.WEST,
                    BlockFace.UP,
                    BlockFace.DOWN);

    /** The properties of the state a trait reads and writes. */
    public interface State {

        /** The value of a property of the state, or {@code null} when the block has none. */
        String erisValue(String name);

        /**
         * Sets a property the way the typed setters of Paper's {@code BlockData} do.
         *
         * @throws IllegalArgumentException when the block has no such property or value
         */
        void erisSet(String name, String value);

        /** The values the block allows for a property; empty when it has no such property. */
        List<String> erisValues(String name);
    }

    private static String lower(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }

    private static <E extends Enum<E>> E read(State data, String name, Class<E> type) {
        return Enum.valueOf(type, data.erisValue(name).toUpperCase(Locale.ROOT));
    }

    private static boolean flag(State data, String name) {
        return Boolean.parseBoolean(data.erisValue(name));
    }

    private static int number(State data, String name) {
        return Integer.parseInt(data.erisValue(name));
    }

    private static int lowest(State data, String name) {
        return data.erisValues(name).stream().mapToInt(Integer::parseInt).min().orElseThrow();
    }

    private static int highest(State data, String name) {
        return data.erisValues(name).stream().mapToInt(Integer::parseInt).max().orElseThrow();
    }

    /** The value of a direction property: null for a face with no game direction, as Paper. */
    private static String direction(BlockFace face) {
        if (!CUBE_FACES.contains(Objects.requireNonNull(face))) {
            throw new NullPointerException(face + " is not a direction");
        }
        return lower(face);
    }

    private static String slot(String property, int index, int slots) {
        // Paper indexes an array of the slot properties.
        if (index < 0 || index >= slots) {
            throw new ArrayIndexOutOfBoundsException(
                    "Index " + index + " out of bounds for length " + slots);
        }
        return property;
    }

    private static String bookSlot(int index, int slots) {
        return slot("slot_" + index + "_occupied", index, slots);
    }

    /** The side of a redstone wire: horizontal faces only. */
    private static String wireSide(BlockFace face) {
        return switch (face) {
            case NORTH, EAST, SOUTH, WEST -> lower(face);
            default -> throw new IllegalArgumentException("Non-allowed face " + face);
        };
    }

    /** The game's instrument names, in the order of {@link Instrument}. */
    private static final List<String> INSTRUMENTS =
            List.of(
                    ("harp basedrum snare hat bass flute bell guitar chime xylophone"
                                    + " iron_xylophone cow_bell didgeridoo bit banjo pling zombie"
                                    + " skeleton creeper dragon wither_skeleton piglin custom_head")
                            .split(" "));

    /** A face property name, or Paper's array-index failure for a face that is not of a cube. */
    private static String cubeFace(BlockFace face, int faces) {
        Objects.requireNonNull(face);
        if (face.ordinal() >= faces) {
            throw new ArrayIndexOutOfBoundsException(
                    "Index " + face.ordinal() + " out of bounds for length " + faces);
        }
        return lower(face);
    }

    /** The values a block allows for an enum property. */
    private static <E extends Enum<E>> Set<E> allowed(State data, String name, Class<E> type) {
        EnumSet<E> values = EnumSet.noneOf(type);
        for (String value : data.erisValues(name)) {
            values.add(Enum.valueOf(type, value.toUpperCase(Locale.ROOT)));
        }
        return Collections.unmodifiableSet(values);
    }

    public interface DirectionalData extends State, Directional {
        @Override
        default BlockFace getFacing() {
            return read(this, "facing", BlockFace.class);
        }

        @Override
        default void setFacing(BlockFace face) {
            erisSet("facing", direction(face));
        }

        @Override
        default Set<BlockFace> getFaces() {
            EnumSet<BlockFace> faces = EnumSet.noneOf(BlockFace.class);
            for (String value : erisValues("facing")) {
                faces.add(BlockFace.valueOf(value.toUpperCase(Locale.ROOT)));
            }
            return Collections.unmodifiableSet(faces);
        }
    }

    public interface WaterloggedData extends State, Waterlogged {
        @Override
        default boolean isWaterlogged() {
            return flag(this, "waterlogged");
        }

        @Override
        default void setWaterlogged(boolean waterlogged) {
            erisSet("waterlogged", Boolean.toString(waterlogged));
        }
    }

    public interface AgeableData extends State, Ageable {
        @Override
        default int getAge() {
            return number(this, "age");
        }

        @Override
        default void setAge(int age) {
            erisSet("age", Integer.toString(age));
        }

        @Override
        default int getMaximumAge() {
            return highest(this, "age");
        }
    }

    public interface OpenableData extends State, Openable {
        @Override
        default boolean isOpen() {
            return flag(this, "open");
        }

        @Override
        default void setOpen(boolean open) {
            erisSet("open", Boolean.toString(open));
        }
    }

    public interface PowerableData extends State, Powerable {
        @Override
        default boolean isPowered() {
            return flag(this, "powered");
        }

        @Override
        default void setPowered(boolean powered) {
            erisSet("powered", Boolean.toString(powered));
        }
    }

    /**
     * {@code half} is {@code top/bottom} for stairs and trapdoors, {@code upper/lower} for doors.
     */
    public interface BisectedData extends State, Bisected {
        @Override
        default Bisected.Half getHalf() {
            String half = erisValue("half");
            return half.equals("top") || half.equals("upper")
                    ? Bisected.Half.TOP
                    : Bisected.Half.BOTTOM;
        }

        @Override
        default void setHalf(Bisected.Half half) {
            boolean top = Objects.requireNonNull(half) == Bisected.Half.TOP;
            boolean upper = erisValues("half").contains("upper");
            erisSet("half", top ? (upper ? "upper" : "top") : (upper ? "lower" : "bottom"));
        }
    }

    public interface OrientableData extends State, Orientable {
        @Override
        default Axis getAxis() {
            return read(this, "axis", Axis.class);
        }

        @Override
        default void setAxis(Axis axis) {
            erisSet("axis", lower(axis));
        }

        @Override
        default Set<Axis> getAxes() {
            return allowed(this, "axis", Axis.class);
        }
    }

    public interface LevelledData extends State, Levelled {
        @Override
        default int getLevel() {
            return number(this, "level");
        }

        @Override
        default void setLevel(int level) {
            erisSet("level", Integer.toString(level));
        }

        @Override
        default int getMinimumLevel() {
            return lowest(this, "level");
        }

        @Override
        default int getMaximumLevel() {
            return highest(this, "level");
        }
    }

    public interface LightableData extends State, Lightable {
        @Override
        default boolean isLit() {
            return flag(this, "lit");
        }

        @Override
        default void setLit(boolean lit) {
            erisSet("lit", Boolean.toString(lit));
        }
    }

    public interface RotatableData extends State, Rotatable {
        @Override
        default BlockFace getRotation() {
            return ROTATIONS[number(this, "rotation")];
        }

        @Override
        default void setRotation(BlockFace face) {
            Objects.requireNonNull(face);
            for (int i = 0; i < ROTATIONS.length; i++) {
                if (ROTATIONS[i] == face) {
                    erisSet("rotation", Integer.toString(i));
                    return;
                }
            }
            throw new IllegalArgumentException("Illegal rotation " + face);
        }
    }

    public interface AttachableData extends State, Attachable {
        @Override
        default boolean isAttached() {
            return flag(this, "attached");
        }

        @Override
        default void setAttached(boolean attached) {
            erisSet("attached", Boolean.toString(attached));
        }
    }

    public interface MultipleFacingData extends State, MultipleFacing {
        private String allowedFace(BlockFace face) {
            String name = cubeFace(face, CUBE_FACES.size());
            if (erisValue(name) == null) {
                throw new IllegalArgumentException(
                        "Non-allowed face " + face + ". Check MultipleFacing.getAllowedFaces.");
            }
            return name;
        }

        @Override
        default boolean hasFace(BlockFace face) {
            return flag(this, allowedFace(face));
        }

        @Override
        default void setFace(BlockFace face, boolean has) {
            erisSet(allowedFace(face), Boolean.toString(has));
        }

        @Override
        default Set<BlockFace> getFaces() {
            EnumSet<BlockFace> faces = EnumSet.noneOf(BlockFace.class);
            for (BlockFace face : CUBE_FACES) {
                if (flag(this, lower(face))) {
                    faces.add(face);
                }
            }
            return Collections.unmodifiableSet(faces);
        }

        @Override
        default Set<BlockFace> getAllowedFaces() {
            EnumSet<BlockFace> faces = EnumSet.noneOf(BlockFace.class);
            for (BlockFace face : CUBE_FACES) {
                if (erisValue(lower(face)) != null) {
                    faces.add(face);
                }
            }
            return Collections.unmodifiableSet(faces);
        }
    }

    public interface FaceAttachableData extends State, FaceAttachable {
        @Override
        default FaceAttachable.AttachedFace getAttachedFace() {
            return read(this, "face", FaceAttachable.AttachedFace.class);
        }

        @Override
        default void setAttachedFace(FaceAttachable.AttachedFace face) {
            erisSet("face", lower(face));
        }
    }

    public interface AnaloguePowerableData extends State, AnaloguePowerable {
        @Override
        default int getPower() {
            return number(this, "power");
        }

        @Override
        default void setPower(int power) {
            erisSet("power", Integer.toString(power));
        }

        @Override
        default int getMaximumPower() {
            return highest(this, "power");
        }
    }

    public interface SnowableData extends State, Snowable {
        @Override
        default boolean isSnowy() {
            return flag(this, "snowy");
        }

        @Override
        default void setSnowy(boolean snowy) {
            erisSet("snowy", Boolean.toString(snowy));
        }
    }

    public interface SlabData extends WaterloggedData, Slab {
        @Override
        default Slab.Type getType() {
            return read(this, "type", Slab.Type.class);
        }

        @Override
        default void setType(Slab.Type type) {
            erisSet("type", lower(type));
        }
    }

    public interface StairsData extends BisectedData, DirectionalData, WaterloggedData, Stairs {
        @Override
        default Stairs.Shape getShape() {
            return read(this, "shape", Stairs.Shape.class);
        }

        @Override
        default void setShape(Stairs.Shape shape) {
            erisSet("shape", lower(shape));
        }
    }

    public interface DoorData
            extends BisectedData, DirectionalData, OpenableData, PowerableData, Door {
        @Override
        default Door.Hinge getHinge() {
            return read(this, "hinge", Door.Hinge.class);
        }

        @Override
        default void setHinge(Door.Hinge hinge) {
            erisSet("hinge", lower(hinge));
        }
    }

    public interface TrapDoorData
            extends BisectedData,
                    DirectionalData,
                    OpenableData,
                    PowerableData,
                    WaterloggedData,
                    TrapDoor {}

    public interface GateData extends DirectionalData, OpenableData, PowerableData, Gate {
        @Override
        default boolean isInWall() {
            return flag(this, "in_wall");
        }

        @Override
        default void setInWall(boolean inWall) {
            erisSet("in_wall", Boolean.toString(inWall));
        }
    }

    public interface BedData extends DirectionalData, Bed {
        @Override
        default Bed.Part getPart() {
            return read(this, "part", Bed.Part.class);
        }

        @Override
        default void setPart(Bed.Part part) {
            erisSet("part", lower(part));
        }

        @Override
        default boolean isOccupied() {
            return flag(this, "occupied");
        }

        @Override
        default void setOccupied(boolean occupied) {
            erisSet("occupied", Boolean.toString(occupied));
        }
    }

    public interface ChestData extends DirectionalData, WaterloggedData, Chest {
        @Override
        default Chest.Type getType() {
            return read(this, "type", Chest.Type.class);
        }

        @Override
        default void setType(Chest.Type type) {
            erisSet("type", lower(type));
        }
    }

    public interface SnowData extends State, Snow {
        @Override
        default int getLayers() {
            return number(this, "layers");
        }

        @Override
        default void setLayers(int layers) {
            erisSet("layers", Integer.toString(layers));
        }

        @Override
        default int getMinimumLayers() {
            return lowest(this, "layers");
        }

        @Override
        default int getMaximumLayers() {
            return highest(this, "layers");
        }
    }

    public interface LeavesData extends WaterloggedData, Leaves {
        @Override
        default boolean isPersistent() {
            return flag(this, "persistent");
        }

        @Override
        default void setPersistent(boolean persistent) {
            erisSet("persistent", Boolean.toString(persistent));
        }

        @Override
        default int getDistance() {
            return number(this, "distance");
        }

        @Override
        default void setDistance(int distance) {
            erisSet("distance", Integer.toString(distance));
        }

        @Override
        default int getMinimumDistance() {
            return lowest(this, "distance");
        }

        @Override
        default int getMaximumDistance() {
            return highest(this, "distance");
        }
    }

    public interface SignData extends RotatableData, WaterloggedData, Sign {}

    public interface WallSignData extends DirectionalData, WaterloggedData, WallSign {}

    public interface HangingSignData
            extends AttachableData, RotatableData, WaterloggedData, HangingSign {}

    public interface WallHangingSignData
            extends DirectionalData, WaterloggedData, WallHangingSign {}

    public interface FenceData extends MultipleFacingData, WaterloggedData, Fence {}

    public interface GlassPaneData extends MultipleFacingData, WaterloggedData, GlassPane {}

    public interface WallData extends WaterloggedData, Wall {
        @Override
        default boolean isUp() {
            return flag(this, "up");
        }

        @Override
        default void setUp(boolean up) {
            erisSet("up", Boolean.toString(up));
        }

        @Override
        default Wall.Height getHeight(BlockFace face) {
            return read(this, cubeFace(face, 4), Wall.Height.class);
        }

        @Override
        default void setHeight(BlockFace face, Wall.Height height) {
            erisSet(cubeFace(face, 4), lower(height));
        }
    }

    @SuppressWarnings("deprecation") // Switch.Face, which plugins still call
    public interface SwitchData extends DirectionalData, FaceAttachableData, PowerableData, Switch {
        @Override
        default Switch.Face getFace() {
            return read(this, "face", Switch.Face.class);
        }

        @Override
        default void setFace(Switch.Face face) {
            erisSet("face", lower(face));
        }
    }

    public interface HangableData extends State, Hangable {
        @Override
        default boolean isHanging() {
            return flag(this, "hanging");
        }

        @Override
        default void setHanging(boolean hanging) {
            erisSet("hanging", Boolean.toString(hanging));
        }
    }

    public interface HatchableData extends State, Hatchable {
        @Override
        default int getHatch() {
            return number(this, "hatch");
        }

        @Override
        default void setHatch(int hatch) {
            erisSet("hatch", Integer.toString(hatch));
        }

        @Override
        default int getMaximumHatch() {
            return highest(this, "hatch");
        }
    }

    public interface BrushableData extends State, Brushable {
        @Override
        default int getDusted() {
            return number(this, "dusted");
        }

        @Override
        default void setDusted(int dusted) {
            erisSet("dusted", Integer.toString(dusted));
        }

        @Override
        default int getMaximumDusted() {
            return highest(this, "dusted");
        }
    }

    public interface RailData extends WaterloggedData, Rail {
        @Override
        default Rail.Shape getShape() {
            return read(this, "shape", Rail.Shape.class);
        }

        @Override
        default void setShape(Rail.Shape shape) {
            erisSet("shape", lower(shape));
        }

        @Override
        default Set<Rail.Shape> getShapes() {
            return allowed(this, "shape", Rail.Shape.class);
        }
    }

    public interface RedstoneRailData extends PowerableData, RailData, RedstoneRail {}

    public interface LanternData extends HangableData, WaterloggedData, Lantern {}

    public interface SaplingData extends State, Sapling {
        @Override
        default int getStage() {
            return number(this, "stage");
        }

        @Override
        default void setStage(int stage) {
            erisSet("stage", Integer.toString(stage));
        }

        @Override
        default int getMaximumStage() {
            return highest(this, "stage");
        }
    }

    public interface BambooData extends AgeableData, SaplingData, Bamboo {
        @Override
        default Bamboo.Leaves getLeaves() {
            return read(this, "leaves", Bamboo.Leaves.class);
        }

        @Override
        default void setLeaves(Bamboo.Leaves leaves) {
            erisSet("leaves", lower(leaves));
        }
    }

    public interface MangrovePropaguleData
            extends AgeableData, HangableData, SaplingData, WaterloggedData, MangrovePropagule {}

    public interface TurtleEggData extends HatchableData, TurtleEgg {
        @Override
        default int getEggs() {
            return number(this, "eggs");
        }

        @Override
        default void setEggs(int eggs) {
            erisSet("eggs", Integer.toString(eggs));
        }

        @Override
        default int getMinimumEggs() {
            return lowest(this, "eggs");
        }

        @Override
        default int getMaximumEggs() {
            return highest(this, "eggs");
        }
    }

    public interface AmethystClusterData
            extends DirectionalData, WaterloggedData, AmethystCluster {}

    public interface BarrelData extends DirectionalData, OpenableData, Barrel {}

    public interface BeehiveData extends DirectionalData, Beehive {
        @Override
        default int getHoneyLevel() {
            return number(this, "honey_level");
        }

        @Override
        default void setHoneyLevel(int value) {
            erisSet("honey_level", Integer.toString(value));
        }

        @Override
        default int getMaximumHoneyLevel() {
            return highest(this, "honey_level");
        }
    }

    public interface BellData extends DirectionalData, PowerableData, Bell {
        @Override
        default Bell.Attachment getAttachment() {
            return read(this, "attachment", Bell.Attachment.class);
        }

        @Override
        default void setAttachment(Bell.Attachment value) {
            erisSet("attachment", lower(value));
        }
    }

    public interface DripleafData extends DirectionalData, WaterloggedData, Dripleaf {}

    public interface BigDripleafData extends DripleafData, BigDripleaf {
        @Override
        default BigDripleaf.Tilt getTilt() {
            return read(this, "tilt", BigDripleaf.Tilt.class);
        }

        @Override
        default void setTilt(BigDripleaf.Tilt value) {
            erisSet("tilt", lower(value));
        }
    }

    public interface SmallDripleafData extends DripleafData, BisectedData, SmallDripleaf {}

    public interface BubbleColumnData extends State, BubbleColumn {
        @Override
        default boolean isDrag() {
            return flag(this, "drag");
        }

        @Override
        default void setDrag(boolean value) {
            erisSet("drag", Boolean.toString(value));
        }
    }

    public interface CakeData extends State, Cake {
        @Override
        default int getBites() {
            return number(this, "bites");
        }

        @Override
        default void setBites(int value) {
            erisSet("bites", Integer.toString(value));
        }

        @Override
        default int getMaximumBites() {
            return highest(this, "bites");
        }
    }

    public interface SculkSensorData extends AnaloguePowerableData, WaterloggedData, SculkSensor {
        @Override
        default SculkSensor.Phase getPhase() {
            return read(this, "sculk_sensor_phase", SculkSensor.Phase.class);
        }

        @Override
        default void setPhase(SculkSensor.Phase value) {
            erisSet("sculk_sensor_phase", lower(value));
        }
    }

    public interface CalibratedSculkSensorData
            extends DirectionalData, SculkSensorData, CalibratedSculkSensor {}

    public interface CampfireData
            extends DirectionalData, LightableData, WaterloggedData, Campfire {
        @Override
        default boolean isSignalFire() {
            return flag(this, "signal_fire");
        }

        @Override
        default void setSignalFire(boolean value) {
            erisSet("signal_fire", Boolean.toString(value));
        }
    }

    public interface CandleData extends LightableData, WaterloggedData, Candle {
        @Override
        default int getCandles() {
            return number(this, "candles");
        }

        @Override
        default void setCandles(int value) {
            erisSet("candles", Integer.toString(value));
        }

        @Override
        default int getMaximumCandles() {
            return highest(this, "candles");
        }

        @Override
        default int getMinimumCandles() {
            return lowest(this, "candles");
        }
    }

    public interface CaveVinesPlantData extends State, CaveVinesPlant {
        @Override
        default boolean isBerries() {
            return flag(this, "berries");
        }

        @Override
        default void setBerries(boolean value) {
            erisSet("berries", Boolean.toString(value));
        }
    }

    public interface CaveVinesData extends AgeableData, CaveVinesPlantData, CaveVines {}

    public interface ChainData extends OrientableData, WaterloggedData, Chain {}

    public interface CocoaData extends AgeableData, DirectionalData, Cocoa {}

    public interface CommandBlockData extends DirectionalData, CommandBlock {
        @Override
        default boolean isConditional() {
            return flag(this, "conditional");
        }

        @Override
        default void setConditional(boolean value) {
            erisSet("conditional", Boolean.toString(value));
        }
    }

    public interface ComparatorData extends DirectionalData, PowerableData, Comparator {
        @Override
        default Comparator.Mode getMode() {
            return read(this, "mode", Comparator.Mode.class);
        }

        @Override
        default void setMode(Comparator.Mode value) {
            erisSet("mode", lower(value));
        }
    }

    public interface CopperBulbData extends LightableData, PowerableData, CopperBulb {}

    public interface CoralWallFanData extends DirectionalData, WaterloggedData, CoralWallFan {}

    public interface DaylightDetectorData extends AnaloguePowerableData, DaylightDetector {
        @Override
        default boolean isInverted() {
            return flag(this, "inverted");
        }

        @Override
        default void setInverted(boolean value) {
            erisSet("inverted", Boolean.toString(value));
        }
    }

    public interface DecoratedPotData extends DirectionalData, WaterloggedData, DecoratedPot {
        @Override
        default boolean isCracked() {
            return flag(this, "cracked");
        }

        @Override
        default void setCracked(boolean value) {
            erisSet("cracked", Boolean.toString(value));
        }
    }

    public interface DispenserData extends DirectionalData, Dispenser {
        @Override
        default boolean isTriggered() {
            return flag(this, "triggered");
        }

        @Override
        default void setTriggered(boolean value) {
            erisSet("triggered", Boolean.toString(value));
        }
    }

    public interface EndPortalFrameData extends DirectionalData, EndPortalFrame {
        @Override
        default boolean hasEye() {
            return flag(this, "eye");
        }

        @Override
        default void setEye(boolean value) {
            erisSet("eye", Boolean.toString(value));
        }
    }

    public interface EnderChestData extends DirectionalData, WaterloggedData, EnderChest {}

    public interface FarmlandData extends State, Farmland {
        @Override
        default int getMoisture() {
            return number(this, "moisture");
        }

        @Override
        default void setMoisture(int value) {
            erisSet("moisture", Integer.toString(value));
        }

        @Override
        default int getMaximumMoisture() {
            return highest(this, "moisture");
        }
    }

    public interface FireData extends AgeableData, MultipleFacingData, Fire {}

    public interface FurnaceData extends DirectionalData, LightableData, Furnace {}

    public interface GlowLichenData extends MultipleFacingData, WaterloggedData, GlowLichen {}

    public interface GrindstoneData extends DirectionalData, FaceAttachableData, Grindstone {}

    public interface HopperData extends DirectionalData, Hopper {
        @Override
        default boolean isEnabled() {
            return flag(this, "enabled");
        }

        @Override
        default void setEnabled(boolean value) {
            erisSet("enabled", Boolean.toString(value));
        }
    }

    public interface JigsawData extends State, Jigsaw {
        @Override
        default Jigsaw.Orientation getOrientation() {
            return read(this, "orientation", Jigsaw.Orientation.class);
        }

        @Override
        default void setOrientation(Jigsaw.Orientation value) {
            erisSet("orientation", lower(value));
        }
    }

    public interface JukeboxData extends State, Jukebox {
        @Override
        default boolean hasRecord() {
            return flag(this, "has_record");
        }
    }

    public interface LadderData extends DirectionalData, WaterloggedData, Ladder {}

    public interface LecternData extends DirectionalData, PowerableData, Lectern {
        @Override
        default boolean hasBook() {
            return flag(this, "has_book");
        }
    }

    public interface LightData extends LevelledData, WaterloggedData, Light {}

    public interface LightningRodData
            extends DirectionalData, PowerableData, WaterloggedData, LightningRod {}

    public interface ObserverData extends DirectionalData, PowerableData, Observer {}

    public interface PinkPetalsData extends DirectionalData, PinkPetals {
        @Override
        default int getFlowerAmount() {
            return number(this, "flower_amount");
        }

        @Override
        default void setFlowerAmount(int value) {
            erisSet("flower_amount", Integer.toString(value));
        }

        @Override
        default int getMaximumFlowerAmount() {
            return highest(this, "flower_amount");
        }

        @Override
        default int getMinimumFlowerAmount() {
            return lowest(this, "flower_amount");
        }
    }

    public interface PistonData extends DirectionalData, Piston {
        @Override
        default boolean isExtended() {
            return flag(this, "extended");
        }

        @Override
        default void setExtended(boolean value) {
            erisSet("extended", Boolean.toString(value));
        }
    }

    public interface TechnicalPistonData extends DirectionalData, TechnicalPiston {
        @Override
        default TechnicalPiston.Type getType() {
            return read(this, "type", TechnicalPiston.Type.class);
        }

        @Override
        default void setType(TechnicalPiston.Type value) {
            erisSet("type", lower(value));
        }
    }

    public interface PistonHeadData extends TechnicalPistonData, PistonHead {
        @Override
        default boolean isShort() {
            return flag(this, "short");
        }

        @Override
        default void setShort(boolean value) {
            erisSet("short", Boolean.toString(value));
        }
    }

    public interface PitcherCropData extends AgeableData, BisectedData, PitcherCrop {}

    public interface RedstoneWallTorchData
            extends DirectionalData, LightableData, RedstoneWallTorch {}

    public interface RepeaterData extends DirectionalData, PowerableData, Repeater {
        @Override
        default int getDelay() {
            return number(this, "delay");
        }

        @Override
        default void setDelay(int value) {
            erisSet("delay", Integer.toString(value));
        }

        @Override
        default int getMaximumDelay() {
            return highest(this, "delay");
        }

        @Override
        default int getMinimumDelay() {
            return lowest(this, "delay");
        }

        @Override
        default boolean isLocked() {
            return flag(this, "locked");
        }

        @Override
        default void setLocked(boolean value) {
            erisSet("locked", Boolean.toString(value));
        }
    }

    public interface RespawnAnchorData extends State, RespawnAnchor {
        @Override
        default int getCharges() {
            return number(this, "charges");
        }

        @Override
        default void setCharges(int value) {
            erisSet("charges", Integer.toString(value));
        }

        @Override
        default int getMaximumCharges() {
            return highest(this, "charges");
        }
    }

    public interface ScaffoldingData extends WaterloggedData, Scaffolding {
        @Override
        default boolean isBottom() {
            return flag(this, "bottom");
        }

        @Override
        default void setBottom(boolean value) {
            erisSet("bottom", Boolean.toString(value));
        }

        @Override
        default int getDistance() {
            return number(this, "distance");
        }

        @Override
        default void setDistance(int value) {
            erisSet("distance", Integer.toString(value));
        }

        @Override
        default int getMaximumDistance() {
            return highest(this, "distance");
        }
    }

    public interface SculkCatalystData extends State, SculkCatalyst {
        @Override
        default boolean isBloom() {
            return flag(this, "bloom");
        }

        @Override
        default void setBloom(boolean value) {
            erisSet("bloom", Boolean.toString(value));
        }
    }

    public interface SculkShriekerData extends WaterloggedData, SculkShrieker {
        @Override
        default boolean isCanSummon() {
            return flag(this, "can_summon");
        }

        @Override
        default void setCanSummon(boolean value) {
            erisSet("can_summon", Boolean.toString(value));
        }

        @Override
        default boolean isShrieking() {
            return flag(this, "shrieking");
        }

        @Override
        default void setShrieking(boolean value) {
            erisSet("shrieking", Boolean.toString(value));
        }
    }

    public interface SculkVeinData extends MultipleFacingData, WaterloggedData, SculkVein {}

    public interface SeaPickleData extends WaterloggedData, SeaPickle {
        @Override
        default int getPickles() {
            return number(this, "pickles");
        }

        @Override
        default void setPickles(int value) {
            erisSet("pickles", Integer.toString(value));
        }

        @Override
        default int getMaximumPickles() {
            return highest(this, "pickles");
        }

        @Override
        default int getMinimumPickles() {
            return lowest(this, "pickles");
        }
    }

    public interface SkullData extends PowerableData, RotatableData, Skull {}

    public interface StructureBlockData extends State, StructureBlock {
        @Override
        default StructureBlock.Mode getMode() {
            return read(this, "mode", StructureBlock.Mode.class);
        }

        @Override
        default void setMode(StructureBlock.Mode value) {
            erisSet("mode", lower(value));
        }
    }

    public interface TNTData extends State, TNT {
        @Override
        default boolean isUnstable() {
            return flag(this, "unstable");
        }

        @Override
        default void setUnstable(boolean value) {
            erisSet("unstable", Boolean.toString(value));
        }
    }

    public interface TrialSpawnerData extends State, TrialSpawner {
        @Override
        default TrialSpawner.State getTrialSpawnerState() {
            return read(this, "trial_spawner_state", TrialSpawner.State.class);
        }

        @Override
        default void setTrialSpawnerState(TrialSpawner.State value) {
            erisSet("trial_spawner_state", lower(value));
        }

        @Override
        default boolean isOminous() {
            return flag(this, "ominous");
        }

        @Override
        default void setOminous(boolean value) {
            erisSet("ominous", Boolean.toString(value));
        }
    }

    public interface TripwireData
            extends AttachableData, MultipleFacingData, PowerableData, Tripwire {
        @Override
        default boolean isDisarmed() {
            return flag(this, "disarmed");
        }

        @Override
        default void setDisarmed(boolean value) {
            erisSet("disarmed", Boolean.toString(value));
        }
    }

    public interface TripwireHookData
            extends AttachableData, DirectionalData, PowerableData, TripwireHook {}

    public interface VaultData extends DirectionalData, Vault {
        @Override
        default Vault.State getTrialSpawnerState() {
            return read(this, "vault_state", Vault.State.class);
        }

        @Override
        default void setTrialSpawnerState(Vault.State value) {
            erisSet("vault_state", lower(value));
        }

        @Override
        default boolean isOminous() {
            return flag(this, "ominous");
        }

        @Override
        default void setOminous(boolean value) {
            erisSet("ominous", Boolean.toString(value));
        }
    }

    public interface WallSkullData extends DirectionalData, PowerableData, WallSkull {}

    /** A crafter has no {@code facing}: its direction is in the orientation. */
    public interface CrafterData extends State, Crafter {
        @Override
        default boolean isCrafting() {
            return flag(this, "crafting");
        }

        @Override
        default void setCrafting(boolean value) {
            erisSet("crafting", Boolean.toString(value));
        }

        @Override
        default boolean isTriggered() {
            return flag(this, "triggered");
        }

        @Override
        default void setTriggered(boolean value) {
            erisSet("triggered", Boolean.toString(value));
        }

        @Override
        default Crafter.Orientation getOrientation() {
            return read(this, "orientation", Crafter.Orientation.class);
        }

        @Override
        default void setOrientation(Crafter.Orientation value) {
            erisSet("orientation", lower(value));
        }
    }

    public interface PointedDripstoneData extends WaterloggedData, PointedDripstone {
        @Override
        default BlockFace getVerticalDirection() {
            return read(this, "vertical_direction", BlockFace.class);
        }

        @Override
        default void setVerticalDirection(BlockFace face) {
            erisSet("vertical_direction", direction(face));
        }

        @Override
        default Set<BlockFace> getVerticalDirections() {
            return allowed(this, "vertical_direction", BlockFace.class);
        }

        @Override
        default PointedDripstone.Thickness getThickness() {
            return read(this, "thickness", PointedDripstone.Thickness.class);
        }

        @Override
        default void setThickness(PointedDripstone.Thickness value) {
            erisSet("thickness", lower(value));
        }
    }

    /** The bottle slots are three boolean properties; another index fails as Paper's array does. */
    public interface BrewingStandData extends State, BrewingStand {
        @Override
        default boolean hasBottle(int bottle) {
            return flag(this, slot("has_bottle_" + bottle, bottle, getMaximumBottles()));
        }

        @Override
        default void setBottle(int bottle, boolean has) {
            erisSet(
                    slot("has_bottle_" + bottle, bottle, getMaximumBottles()),
                    Boolean.toString(has));
        }

        @Override
        default Set<Integer> getBottles() {
            return IntStream.range(0, getMaximumBottles())
                    .filter(this::hasBottle)
                    .boxed()
                    .collect(Collectors.toUnmodifiableSet());
        }

        @Override
        default int getMaximumBottles() {
            return 3;
        }
    }

    public interface ChiseledBookshelfData extends DirectionalData, ChiseledBookshelf {
        @Override
        default boolean isSlotOccupied(int index) {
            return flag(this, bookSlot(index, getMaximumOccupiedSlots()));
        }

        @Override
        default void setSlotOccupied(int index, boolean has) {
            erisSet(bookSlot(index, getMaximumOccupiedSlots()), Boolean.toString(has));
        }

        @Override
        default Set<Integer> getOccupiedSlots() {
            return IntStream.range(0, getMaximumOccupiedSlots())
                    .filter(this::isSlotOccupied)
                    .boxed()
                    .collect(Collectors.toUnmodifiableSet());
        }

        @Override
        default int getMaximumOccupiedSlots() {
            return 6;
        }
    }

    public interface NoteBlockData extends PowerableData, NoteBlock {
        @Override
        default Instrument getInstrument() {
            // Paper converts by position: the game and Bukkit list the instruments in one order.
            return Instrument.values()[INSTRUMENTS.indexOf(erisValue("instrument"))];
        }

        @Override
        default void setInstrument(Instrument instrument) {
            erisSet("instrument", INSTRUMENTS.get(instrument.ordinal()));
        }

        @Override
        default Note getNote() {
            return new Note(number(this, "note"));
        }

        @Override
        default void setNote(Note note) {
            erisSet("note", Integer.toString(note.getId()));
        }
    }

    public interface RedstoneWireData extends AnaloguePowerableData, RedstoneWire {
        @Override
        default RedstoneWire.Connection getFace(BlockFace face) {
            return read(this, wireSide(face), RedstoneWire.Connection.class);
        }

        @Override
        default void setFace(BlockFace face, RedstoneWire.Connection connection) {
            erisSet(wireSide(face), lower(connection));
        }

        @Override
        default Set<BlockFace> getAllowedFaces() {
            return Collections.unmodifiableSet(
                    EnumSet.of(BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST));
        }
    }
}
