// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.ItemEndpoint;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.DoubleChest;
import org.bukkit.entity.Entity;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

/**
 * The Bukkit inventories and holders of the containers that automatic transfers reach (ADR-039): a
 * hopper's {@code Hopper}, a chest's {@code Chest} or {@code DoubleChest}, the state of any other
 * block (a mod's machine included) and the hopper and chest minecarts. {@code getHolder()} and
 * {@code getHolder(false)} answer the same object, built when first asked, so an event nobody asks
 * costs no block state.
 *
 * <p>Known differences from Paper: {@code getSource()} of a double chest is not itself a {@code
 * DoubleChestInventory} (its holder is a {@code DoubleChest}); a container entity other than a
 * hopper or chest minecart (a chest boat, a mod's vehicle) has no holder.
 */
final class Containers {

    private Containers() {}

    /**
     * The entity id of an entity end, to be read while the transfer is asked about: later the
     * bridge answers for whatever entity has the UUID by then. Zero for a block end.
     */
    static int entityId(ItemEndpoint endpoint) {
        return endpoint instanceof ItemEndpoint.Entity end ? end.entity().entityId() : 0;
    }

    /** One end of an item transfer. Not cached: the holder belongs to this end. */
    static ErisInventory endpoint(ErisServer server, ItemEndpoint endpoint, int entityId) {
        InventoryBridge found = endpoint.container().orElse(null);
        InventoryBridge bridge = found != null ? found : NoSlotInventory.of(endpoint);
        ContainerHolder holder =
                endpoint instanceof ItemEndpoint.Block block
                        ? new BlockEnd(server, block.at())
                        : new EntityEnd(server, (ItemEndpoint.Entity) endpoint, entityId);
        return server.objects().newInventory(bridge, holder);
    }

    /** The inventory a container block's state hands out; {@code state} is its holder. */
    static Inventory of(ErisBlockState state, InventoryHolder holder, InventoryType type) {
        ErisBlock block = (ErisBlock) state.getBlock();
        InventoryBridge bridge =
                block.bridge()
                        .blockInventory(block.getX(), block.getY(), block.getZ(), true)
                        .orElseGet(() ->
                                new NoSlotInventory(
                                        block.getWorld().getUID()
                                                + " "
                                                + block.getLocation().toVector()));
        return block.erisServer()
                .objects()
                .newInventory(bridge, new StateHolder(holder, type, block.getLocation()));
    }

    /** {@code getInventory} of a hopper or chest minecart: what the last transfer showed. */
    static Inventory of(
            ErisServer server, InventoryBridge bridge, Entity cart, InventoryType type) {
        return server.objects()
                .newInventory(
                        bridge, new StateHolder((InventoryHolder) cart, type, cart.getLocation()));
    }

    static InventoryType typeOf(Material material) {
        return switch (material) {
            case HOPPER -> InventoryType.HOPPER;
            case DROPPER -> InventoryType.DROPPER;
            case DISPENSER -> InventoryType.DISPENSER;
            case CRAFTER -> InventoryType.CRAFTER;
            case FURNACE -> InventoryType.FURNACE;
            case BLAST_FURNACE -> InventoryType.BLAST_FURNACE;
            case SMOKER -> InventoryType.SMOKER;
            case BREWING_STAND -> InventoryType.BREWING;
            case BARREL -> InventoryType.BARREL;
            case COMPOSTER -> InventoryType.COMPOSTER;
            case JUKEBOX -> InventoryType.JUKEBOX;
            case DECORATED_POT -> InventoryType.DECORATED_POT;
            case CHISELED_BOOKSHELF -> InventoryType.CHISELED_BOOKSHELF;
            case LECTERN -> InventoryType.LECTERN;
            default ->
                    !ModdedMaterials.isAdded(material) && material.name().endsWith("SHULKER_BOX")
                            ? InventoryType.SHULKER_BOX
                            : InventoryType.CHEST;
        };
    }

    private record StateHolder(InventoryHolder resolve, InventoryType type, Location at)
            implements ContainerHolder {
        /** A copy: Bukkit locations are mutable and callers do arithmetic on them. */
        @Override
        public Location location() {
            return at.clone();
        }

        @Override
        public Inventory getInventory() {
            return resolve.getInventory();
        }
    }

    private static final class BlockEnd implements ContainerHolder {
        private final ErisServer server;
        private final BlockRef at;
        private InventoryHolder holder;

        BlockEnd(ErisServer server, BlockRef at) {
            this.server = server;
            this.at = at;
        }

        private ErisBlock block() {
            ErisWorld world = server.objects().worldByKey(at.worldKey());
            return world == null
                    ? null
                    : (ErisBlock) world.getBlockAt(at.pos().x(), at.pos().y(), at.pos().z());
        }

        @Override
        public InventoryHolder resolve() {
            if (holder == null) {
                ErisBlock block = block();
                if (block != null) {
                    holder = holderOf(server, block);
                }
            }
            return holder;
        }

        @Override
        public InventoryType type() {
            ErisBlock block = block();
            return block == null ? InventoryType.CHEST : typeOf(block.getType());
        }

        @Override
        public Location location() {
            ErisBlock block = block();
            return block == null ? null : block.getLocation();
        }

        @Override
        public Inventory getInventory() {
            InventoryHolder resolved = resolve();
            return resolved == null ? null : resolved.getInventory();
        }
    }

    private static InventoryHolder holderOf(ErisServer server, ErisBlock block) {
        var state = block.getState();
        if (state instanceof org.bukkit.block.Chest chest) {
            InventoryHolder both = doubleChest(server, block, chest);
            return both != null ? both : chest;
        }
        if (state instanceof InventoryHolder holder) {
            return holder;
        }
        return (InventoryHolder) server.objects().containerState((ErisBlockState) state);
    }

    /**
     * Paper's holder of a double chest, so a protection plugin judges both halves: a chest outside
     * a region joined to one inside shares its items. The left side is the {@code type=right}
     * block, the first of the game's compound container. Null for a single chest.
     */
    private static DoubleChest doubleChest(
            ErisServer server, ErisBlock block, org.bukkit.block.Chest state) {
        // The canonical state text: chest data has no typed class in this binding.
        String data = state.getBlockData().getAsString();
        boolean reachedLeft = data.contains("type=left");
        if (!reachedLeft && !data.contains("type=right")) {
            return null;
        }
        org.bukkit.block.BlockFace side = clockwise(data);
        ErisBlock other =
                (ErisBlock) block.getRelative(reachedLeft ? side : side.getOppositeFace());
        if (!(other.getState() instanceof org.bukkit.block.Chest)) {
            return null;
        }
        ErisBlock first = reachedLeft ? other : block;
        ErisBlock second = reachedLeft ? block : other;
        var combined =
                block.bridge().blockInventory(block.getX(), block.getY(), block.getZ(), true);
        if (combined.isEmpty()) {
            return null;
        }
        ErisInventory left = half(server, first);
        ErisInventory right = half(server, second);
        if (left == null || right == null) {
            return null;
        }
        return server.objects().doubleChestInventory(combined.get(), left, right).getHolder();
    }

    private static ErisInventory half(ErisServer server, ErisBlock block) {
        var found = block.bridge().blockInventory(block.getX(), block.getY(), block.getZ(), false);
        return found.map(bridge ->
                        server.objects()
                                .newInventory(
                                        bridge,
                                        new StateHolder(
                                                (InventoryHolder) block.getState(),
                                                InventoryType.CHEST,
                                                block.getLocation())))
                .orElse(null);
    }

    /** The side a quarter turn clockwise of the chest's {@code facing}. */
    private static org.bukkit.block.BlockFace clockwise(String chest) {
        if (chest.contains("facing=north")) {
            return org.bukkit.block.BlockFace.EAST;
        }
        if (chest.contains("facing=east")) {
            return org.bukkit.block.BlockFace.SOUTH;
        }
        if (chest.contains("facing=south")) {
            return org.bukkit.block.BlockFace.WEST;
        }
        return org.bukkit.block.BlockFace.NORTH;
    }

    private static final class EntityEnd implements ContainerHolder {
        private final ErisServer server;
        private final ItemEndpoint.Entity end;

        private final int entityId;

        EntityEnd(ErisServer server, ItemEndpoint.Entity end, int entityId) {
            this.entityId = entityId;
            this.server = server;
            this.end = end;
        }

        @Override
        public InventoryHolder resolve() {
            Entity entity = server.objects().entity(end.entity());
            if (entity instanceof ErisContainerCart cart) {
                end.container().ifPresent(found -> cart.container(found, entityId));
            }
            return entity instanceof InventoryHolder holder ? holder : null;
        }

        @Override
        public InventoryType type() {
            return "minecraft:hopper_minecart".equals(end.entity().typeKey())
                    ? InventoryType.HOPPER
                    : InventoryType.CHEST;
        }

        @Override
        public Location location() {
            return server.objects().location(end.entity().location());
        }

        @Override
        public Inventory getInventory() {
            InventoryHolder resolved = resolve();
            return resolved == null ? null : resolved.getInventory();
        }
    }
}
