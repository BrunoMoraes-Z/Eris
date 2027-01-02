// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockSide;
import dev.brms.eris.bridge.BlockTypeInfo;
import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedBlock;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.PistonMoveReaction;
import org.bukkit.block.data.BlockData;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.plugin.Plugin;

/**
 * A block position of a world (ADR-022): every read goes through the bridge on the server thread
 * and loads the chunk like Paper's {@code getBlockAt}; writes use the game's own set-block with the
 * block-entity guard of {@code CraftBlock.setTypeAndData}. Lightweight and compared by world and
 * position, as {@code CraftBlock}.
 *
 * <p>Public and non-final only so the CraftBukkit facade can extend it.
 */
@SuppressWarnings({"unchecked", "this-escape", "removal", "deprecation"})
public class ErisBlock extends UnsupportedBlock {

    private final ErisServer server;
    private final ErisWorld world;
    private final int x;
    private final int y;
    private final int z;
    private Material reportedType;

    protected ErisBlock(ErisServer server, ErisWorld world, int x, int y, int z) {
        this.server = server;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    /** The server (facade use). */
    protected final ErisServer erisServer() {
        return server;
    }

    /** The Eris world of this block (facade use). */
    protected final ErisWorld erisWorld() {
        return world;
    }

    WorldBridge bridge() {
        return world.bridge();
    }

    /** The state string now at this position. */
    public final String stateString() {
        return bridge().blockState(x, y, z);
    }

    private BlockTypeInfo info() {
        return server.blocks().info(Blocks.keyOf(stateString())).orElseThrow();
    }

    @Override
    public World getWorld() {
        return world;
    }

    @Override
    public int getX() {
        return x;
    }

    @Override
    public int getY() {
        return y;
    }

    @Override
    public int getZ() {
        return z;
    }

    @Override
    public Location getLocation() {
        return new Location(world, x, y, z);
    }

    @Override
    public Location getLocation(Location loc) {
        if (loc != null) {
            loc.setWorld(world);
            loc.setX(x);
            loc.setY(y);
            loc.setZ(z);
            loc.setYaw(0);
            loc.setPitch(0);
        }
        return loc;
    }

    @Override
    public org.bukkit.Chunk getChunk() {
        return world.getChunkAt(x >> 4, z >> 4);
    }

    @Override
    public Material getType() {
        Material there = server.blocks().material(stateString());
        // Only while it is what was reported on: a handler that changed it reads its own change.
        return reportedType != null && there == Material.POWDER_SNOW_CAULDRON
                ? reportedType
                : there;
    }

    /**
     * Makes {@link #getType()}, and nothing else, answer {@code type} while this is a powder snow
     * cauldron: every other read, Eris's own included, and every write is of the block that is
     * there. Only while one event is being handled, then reset with null (ADR-071, {@code
     * getBlockClicked} of a powder snow scoop).
     */
    final void reportType(Material type) {
        reportedType = type;
    }

    @Override
    public PistonMoveReaction getPistonMoveReaction() {
        return server.blocks().pistonReaction(stateString());
    }

    @Override
    public BlockData getBlockData() {
        return server.blocks().data(stateString());
    }

    @Override
    public void setType(Material type) {
        setType(type, true);
    }

    @Override
    public void setType(Material type, boolean applyPhysics) {
        if (type == null) {
            throw new IllegalArgumentException("Material cannot be null");
        }
        setBlockData(type.createBlockData(), applyPhysics);
    }

    @Override
    public void setBlockData(BlockData data) {
        setBlockData(data, true);
    }

    @Override
    public void setBlockData(BlockData data, boolean applyPhysics) {
        if (data == null) {
            throw new IllegalArgumentException("BlockData cannot be null");
        }
        bridge().setBlockState(x, y, z, ErisBlockData.asErisData(data).state(), applyPhysics);
    }

    /**
     * Breaks the block as if a player had dug it, regardless of the tool (Paper: a null tool). The
     * block's own drop logic runs once, a mod's machine included; see {@link
     * WorldBridge#breakNaturally}.
     */
    @Override
    public boolean breakNaturally() {
        return breakNaturally(null, true, true);
    }

    @Override
    public boolean breakNaturally(org.bukkit.inventory.ItemStack tool) {
        return breakNaturally(tool, true, true);
    }

    @Override
    public boolean breakNaturally(boolean triggerEffect, boolean dropExperience) {
        return breakNaturally(null, triggerEffect, dropExperience);
    }

    @Override
    public boolean breakNaturally(
            org.bukkit.inventory.ItemStack tool, boolean triggerEffect, boolean dropExperience) {
        return bridge().breakNaturally(
                        x,
                        y,
                        z,
                        tool == null ? null : server.items().snapshotOf(tool),
                        triggerEffect,
                        dropExperience);
    }

    @Override
    public byte getLightLevel() {
        return (byte) bridge().light(x, y, z, dev.brms.eris.bridge.LightKind.COMBINED);
    }

    @Override
    public byte getLightFromSky() {
        return (byte) bridge().light(x, y, z, dev.brms.eris.bridge.LightKind.SKY);
    }

    @Override
    public byte getLightFromBlocks() {
        return (byte) bridge().light(x, y, z, dev.brms.eris.bridge.LightKind.BLOCK);
    }

    @Override
    public org.bukkit.block.Biome getBiome() {
        return world.getBiome(x, y, z);
    }

    @Override
    public void setBiome(org.bukkit.block.Biome biome) {
        world.setBiome(x, y, z, biome);
    }

    // --- Redstone power (ADR-055), composed as Paper's CraftBlock does ----------------------

    @Override
    public boolean isBlockPowered() {
        return onMain(() -> bridge().directSignalTo(x, y, z) > 0);
    }

    @Override
    public boolean isBlockIndirectlyPowered() {
        return onMain(() -> bridge().hasNeighborSignal(x, y, z));
    }

    /** As Paper: the signal the block at this position gives in the direction, not a neighbour. */
    @Override
    public boolean isBlockFacePowered(BlockFace face) {
        BlockSide side = side(face);
        return side != null && onMain(() -> bridge().signal(x, y, z, side) > 0);
    }

    @Override
    public boolean isBlockFaceIndirectlyPowered(BlockFace face) {
        BlockSide side = side(face);
        return side != null && onMain(() -> faceIndirectlyPowered(face, side));
    }

    @Override
    public int getBlockPower(BlockFace face) {
        BlockSide asked = side(face);
        if (face != BlockFace.SELF && asked == null) {
            return 0;
        }
        return onMain(() -> {
            int power = 0;
            for (BlockFace near : CARDINAL_FACES) {
                if (face != BlockFace.SELF && face != near) {
                    continue;
                }
                int nx = x + near.getModX();
                int ny = y + near.getModY();
                int nz = z + near.getModZ();
                if (bridge().signal(nx, ny, nz, side(near)) > 0) {
                    power = Math.max(power, wirePower(bridge().blockState(nx, ny, nz)));
                }
            }
            if (power > 0) {
                return power;
            }
            boolean indirect =
                    asked == null
                            ? bridge().hasNeighborSignal(x, y, z)
                            : faceIndirectlyPowered(face, asked);
            return indirect ? 15 : 0;
        });
    }

    @Override
    public int getBlockPower() {
        return getBlockPower(BlockFace.SELF);
    }

    private boolean faceIndirectlyPowered(BlockFace face, BlockSide side) {
        int power = bridge().signal(x, y, z, side);
        String neighbour =
                bridge().blockState(x + face.getModX(), y + face.getModY(), z + face.getModZ());
        return Math.max(power, wirePower(neighbour)) > 0;
    }

    private <T> T onMain(java.util.function.Supplier<T> read) {
        return server.readOnMainThread("redstone read", read);
    }

    private static final BlockFace[] CARDINAL_FACES = {
        BlockFace.DOWN,
        BlockFace.UP,
        BlockFace.NORTH,
        BlockFace.SOUTH,
        BlockFace.WEST,
        BlockFace.EAST
    };

    /** The game's side of a cardinal face; {@code null} for SELF and the diagonals. */
    private static BlockSide side(BlockFace face) {
        return switch (face) {
            case DOWN -> BlockSide.DOWN;
            case UP -> BlockSide.UP;
            case NORTH -> BlockSide.NORTH;
            case SOUTH -> BlockSide.SOUTH;
            case WEST -> BlockSide.WEST;
            case EAST -> BlockSide.EAST;
            default -> null;
        };
    }

    /** The {@code power} of a redstone wire state, 0 for any other block. */
    private static int wirePower(String state) {
        if (!state.startsWith("minecraft:redstone_wire[")) {
            return 0;
        }
        int start = state.indexOf("power=") + "power=".length();
        int end = start;
        while (end < state.length() && Character.isDigit(state.charAt(end))) {
            end++;
        }
        return Integer.parseInt(state.substring(start, end));
    }

    @Override
    public BlockState getState() {
        return server.objects().blockState(this, server.blocks().data(stateString()), true);
    }

    @Override
    public BlockState getState(boolean useSnapshot) {
        return useSnapshot
                ? getState()
                : server.objects().liveBlockState(this, server.blocks().data(stateString()));
    }

    /** {@code getState} without taking the items, for the holders of transfer events. */
    BlockState holderState() {
        return server.objects().holderState(this, server.blocks().data(stateString()));
    }

    @Override
    public org.bukkit.block.Block getRelative(int dx, int dy, int dz) {
        return world.getBlockAt(x + dx, y + dy, z + dz);
    }

    @Override
    public org.bukkit.block.Block getRelative(BlockFace face) {
        return getRelative(face, 1);
    }

    @Override
    public org.bukkit.block.Block getRelative(BlockFace face, int distance) {
        return getRelative(
                face.getModX() * distance, face.getModY() * distance, face.getModZ() * distance);
    }

    @Override
    public BlockFace getFace(org.bukkit.block.Block block) {
        for (BlockFace face : BlockFace.values()) {
            if (block.getX() == x + face.getModX()
                    && block.getY() == y + face.getModY()
                    && block.getZ() == z + face.getModZ()
                    && block.getWorld().equals(world)) {
                return face;
            }
        }
        return null;
    }

    @Override
    public boolean isEmpty() {
        return info().air();
    }

    @Override
    public boolean isSolid() {
        return info().solid();
    }

    @Override
    public boolean isLiquid() {
        String key = Blocks.keyOf(stateString());
        return key.equals("minecraft:water") || key.equals("minecraft:lava");
    }

    @Override
    public boolean isPassable() {
        return !info().solid();
    }

    @Override
    public String getTranslationKey() {
        return info().translationKey();
    }

    @Override
    public byte getData() {
        return 0;
    }

    @Override
    public List<MetadataValue> getMetadata(String key) {
        return world.blockMetadata().getMetadata(this, key);
    }

    @Override
    public void setMetadata(String key, MetadataValue value) {
        world.blockMetadata().setMetadata(this, key, value);
    }

    @Override
    public boolean hasMetadata(String key) {
        return world.blockMetadata().hasMetadata(this, key);
    }

    @Override
    public void removeMetadata(String key, Plugin plugin) {
        world.blockMetadata().removeMetadata(this, key, plugin);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ErisBlock block
                && block.x == x
                && block.y == y
                && block.z == z
                && block.world.equals(world);
    }

    @Override
    public int hashCode() {
        return (y << 24) ^ x ^ z ^ world.hashCode();
    }

    @Override
    public String toString() {
        return "CraftBlock{pos=BlockPos{x="
                + x
                + ", y="
                + y
                + ", z="
                + z
                + "},type="
                + getType()
                + ",data="
                + stateString()
                + ",fluid=}";
    }
}
