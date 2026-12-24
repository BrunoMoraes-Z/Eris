// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import org.bukkit.Axis;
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
import org.bukkit.block.data.type.Bamboo;
import org.bukkit.block.data.type.Bed;
import org.bukkit.block.data.type.Chest;
import org.bukkit.block.data.type.Door;
import org.bukkit.block.data.type.Fence;
import org.bukkit.block.data.type.Gate;
import org.bukkit.block.data.type.GlassPane;
import org.bukkit.block.data.type.HangingSign;
import org.bukkit.block.data.type.Lantern;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.block.data.type.MangrovePropagule;
import org.bukkit.block.data.type.RedstoneRail;
import org.bukkit.block.data.type.Sapling;
import org.bukkit.block.data.type.Sign;
import org.bukkit.block.data.type.Slab;
import org.bukkit.block.data.type.Snow;
import org.bukkit.block.data.type.Stairs;
import org.bukkit.block.data.type.Switch;
import org.bukkit.block.data.type.TrapDoor;
import org.bukkit.block.data.type.TurtleEgg;
import org.bukkit.block.data.type.Wall;
import org.bukkit.block.data.type.WallHangingSign;
import org.bukkit.block.data.type.WallSign;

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
            // Paper converts to a game direction first: null for a face that has none.
            if (!CUBE_FACES.contains(Objects.requireNonNull(face))) {
                throw new NullPointerException(face + " is not a direction");
            }
            erisSet("facing", lower(face));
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
}
