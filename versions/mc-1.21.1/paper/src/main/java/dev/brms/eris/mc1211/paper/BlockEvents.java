// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.event.block.BlockDestroyEvent;
import dev.brms.eris.bridge.BlockBreak;
import dev.brms.eris.bridge.BlockBurn;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockDamage;
import dev.brms.eris.bridge.BlockDestroy;
import dev.brms.eris.bridge.BlockDispense;
import dev.brms.eris.bridge.BlockDropItems;
import dev.brms.eris.bridge.BlockFlow;
import dev.brms.eris.bridge.BlockForm;
import dev.brms.eris.bridge.BlockIgnite;
import dev.brms.eris.bridge.BlockPlace;
import dev.brms.eris.bridge.BlockSide;
import dev.brms.eris.bridge.BlockSpread;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.PlayerBucket;
import dev.brms.eris.bridge.Vec3d;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockMultiPlaceEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/**
 * The Bukkit events behind the block hooks (ADR-022). Each handler checks for a listener before it
 * builds anything.
 *
 * <p>Known differences from Paper: events fire for real players only (fake players and machines
 * wait for ADR-016's policy API); {@code BlockPlaceEvent} fires after the game placed the block and
 * a cancel restores it, where Paper fires before; {@code getBlockAgainst} of a placement that a mod
 * posts on its own is found among the six neighbours by state; {@code BlockDropItemEvent} lists
 * drops that are not entities yet (see {@link ErisDropItem}), fires for a creative or wrong-tool
 * break after the block is gone with an empty list, and a plugin adds an item to its list only
 * through {@code World#dropItem}, which is already in the world: an item that is not one of the
 * listed drops is left alone.
 *
 * <p>Fire (ADR-039): the three events fire for every source, with the causes, order and constructor
 * arguments of Paper 1.21.1 build 133. {@code BlockSpreadEvent} fires for spreading fire only, and
 * the entity of a fireball is a {@code Projectile} that is not a {@code Fireball}.
 *
 * <p>Fluids and buckets (ADR-039): {@code BlockFromToEvent}, the {@code BlockFormEvent} of two
 * fluids meeting and the two bucket events, with the constructor arguments of the same build. The
 * item of a bucket event cannot be replaced ({@code setItemStack} or an edit is ignored with one
 * WARN per plugin). Cauldrons, milking and the dragon egg's {@code BlockFromToEvent} are not fired.
 *
 * <p>Destroying and mining (ADR-067): {@code BlockDestroyEvent} reads the experience only when a
 * plugin asks for it.
 */
final class BlockEvents {

    private static final BlockIgniteEvent.IgniteCause[] CAUSES = causes();

    private static BlockIgniteEvent.IgniteCause[] causes() {
        BlockIgnite.Cause[] ours = BlockIgnite.Cause.values();
        BlockIgniteEvent.IgniteCause[] theirs = new BlockIgniteEvent.IgniteCause[ours.length];
        for (int i = 0; i < ours.length; i++) {
            theirs[i] = BlockIgniteEvent.IgniteCause.valueOf(ours[i].name());
        }
        return theirs;
    }

    /**
     * Paper 1.21.1 build 133 ({@code BlockItem#place}) asks about a powder snow bucket and the
     * place-on-water items with the placed position as the clicked one, so {@code getBlockAgainst}
     * is the placed block itself. Mod items of those two kinds are not known here.
     */
    private static final Set<String> PLACED_AGAINST_ITSELF =
            Set.of("minecraft:powder_snow_bucket", "minecraft:lily_pad", "minecraft:frogspawn");

    private static final BlockFace[] FACES = faces();

    private static BlockFace[] faces() {
        BlockSide[] ours = BlockSide.values();
        BlockFace[] theirs = new BlockFace[ours.length];
        for (int i = 0; i < ours.length; i++) {
            theirs[i] = BlockFace.valueOf(ours[i].name());
        }
        return theirs;
    }

    private final ErisServer server;
    private final ErisPluginManager manager;
    private final Set<String> replacedBucketItems = ConcurrentHashMap.newKeySet();

    BlockEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    private Block block(String worldKey, int x, int y, int z) {
        ErisWorld world = server.objects().worldByKey(worldKey);
        return world == null ? null : world.getBlockAt(x, y, z);
    }

    void onBreak(BlockBreak hook) {
        if (!manager.wants(BlockBreakEvent.class, hook.vetoed())) {
            return;
        }
        Block block = block(hook.worldKey(), hook.x(), hook.y(), hook.z());
        Player player = server.objects().player(hook.player());
        if (block == null) {
            return;
        }
        BlockBreakEvent event = new BlockBreakEvent(block, player);
        event.setExpToDrop(hook.exp());
        event.setDropItems(hook.dropItems());
        manager.dispatch(event, hook.vetoed());
        if (hook.vetoed()) {
            return; // ADR-028: nothing a plugin writes is applied to a mod-vetoed event
        }
        hook.cancelled(event.isCancelled());
        hook.exp(event.getExpToDrop());
        hook.dropItems(event.isDropItems());
    }

    void onPlace(BlockPlace hook) {
        if (!manager.wants(BlockPlaceEvent.class, hook.vetoed())) {
            return;
        }
        Block block = block(hook.worldKey(), hook.x(), hook.y(), hook.z());
        Block against =
                PLACED_AGAINST_ITSELF.contains(hook.item().typeKey())
                        ? block
                        : block(hook.worldKey(), hook.againstX(), hook.againstY(), hook.againstZ());
        Player player = server.objects().player(hook.player());
        if (block == null || against == null) {
            return;
        }
        ErisBlockState replaced =
                server.objects()
                        .blockState((ErisBlock) block, server.blocks().data(hook.replaced()), true);
        ErisItemStack live = placedFrom(hook);
        org.bukkit.inventory.ItemStack item =
                live != null ? live : server.items().stack(hook.item());
        org.bukkit.Material used = item.getType();
        EquipmentSlot hand = hook.offHand() ? EquipmentSlot.OFF_HAND : EquipmentSlot.HAND;
        BlockPlaceEvent event =
                hook.replacedBlocks().isEmpty()
                        ? new BlockPlaceEvent(block, replaced, against, item, player, true, hand)
                        : new BlockMultiPlaceEvent(
                                replacedStates(hook, replaced), against, item, player, true, hand);
        manager.dispatch(event, hook.vetoed());
        if (hook.vetoed()) {
            return; // ADR-028: nothing a plugin writes is applied to a mod-vetoed event
        }
        // The game places and consumes the object the player held before the event. A plugin that
        // changed its type through the event's stack put a new object in the slot, which nothing
        // would consume: a block would appear for free, so the placement is refused.
        boolean retyped =
                live != null && live.getType() != used && live.getType() != org.bukkit.Material.AIR;
        hook.cancelled(event.isCancelled() || !event.canBuild() || retyped);
    }

    /** The states of a multiple placement, {@code first} being that of its first position. */
    private List<BlockState> replacedStates(BlockPlace hook, BlockState first) {
        List<BlockPlace.ReplacedBlock> replaced = hook.replacedBlocks();
        List<BlockState> states = new ArrayList<>(replaced.size());
        states.add(first);
        for (int i = 1; i < replaced.size(); i++) {
            BlockPlace.ReplacedBlock entry = replaced.get(i);
            Block at = block(hook.worldKey(), entry.pos().x(), entry.pos().y(), entry.pos().z());
            states.add(
                    server.objects()
                            .blockState((ErisBlock) at, server.blocks().data(entry.state()), true));
        }
        return states;
    }

    /**
     * The live stack of the placing hand (ADR-049), or {@code null} when the hand does not hold
     * what the game placed from (a mod's own stack) or a mod vetoed the placement (ADR-028).
     */
    private ErisItemStack placedFrom(BlockPlace hook) {
        if (hook.vetoed()) {
            return null;
        }
        ErisItemStack held = server.objects().heldView(hook.player(), hook.offHand());
        return held != null
                        && held.snapshot().typeKey().equals(hook.item().typeKey())
                        && held.getAmount() == hook.item().count()
                ? held
                : null;
    }

    /**
     * ADR-027 section 6: cancel, item and velocity travel back to the platform, which honours the
     * velocity and same-type edits for projectile behaviours only.
     */
    void onDispense(BlockDispense hook) {
        if (!manager.wants(BlockDispenseEvent.class, hook.vetoed())) {
            return;
        }
        Block block = block(hook.worldKey(), hook.pos().x(), hook.pos().y(), hook.pos().z());
        if (block == null) {
            return;
        }
        Vec3d v = hook.velocity();
        BlockDispenseEvent event =
                new BlockDispenseEvent(
                        block,
                        server.items().stack(hook.item()),
                        new org.bukkit.util.Vector(v.x(), v.y(), v.z()));
        manager.dispatch(event, hook.vetoed());
        if (hook.vetoed()) {
            return; // ADR-028: nothing a plugin writes is applied to a mod-vetoed event
        }
        hook.setCancelled(event.isCancelled());
        hook.setItem(server.items().snapshotOf(event.getItem()));
        org.bukkit.util.Vector nv = event.getVelocity();
        hook.setVelocity(new Vec3d(nv.getX(), nv.getY(), nv.getZ()));
    }

    /**
     * ADR-031 Amendment B: {@code BlockDropItemEvent}. The listed items are index-bound {@link
     * ErisDropItem}s; after the dispatch the platform learns, per index, whether the plugins
     * removed the item (out of the list or {@code remove()}) or changed its stack, and whether they
     * cancelled the event.
     */
    void onDropItems(BlockDropItems hook) {
        if (!manager.wants(BlockDropItemEvent.class, hook.vetoed())) {
            return;
        }
        Block block = block(hook.worldKey(), hook.x(), hook.y(), hook.z());
        Player player = server.objects().player(hook.player());
        if (block == null) {
            return;
        }
        ErisBlockState state =
                server.objects()
                        .blockState((ErisBlock) block, server.blocks().data(hook.state()), true);
        int size = hook.size();
        ErisDropItem[] drops = new ErisDropItem[size];
        List<Item> items = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            drops[i] =
                    new ErisDropItem(
                            server,
                            block.getWorld(),
                            hook.x() + 0.5,
                            hook.y() + 0.375,
                            hook.z() + 0.5,
                            server.items().stack(hook.original(i)));
            items.add(drops[i]);
        }
        BlockDropItemEvent event = new BlockDropItemEvent(block, state, player, items);
        manager.dispatch(event, hook.vetoed());
        if (hook.vetoed()) {
            return; // ADR-028: nothing a plugin writes is applied to a mod-vetoed event
        }
        if (event.isCancelled()) {
            hook.cancelled(true);
            return;
        }
        for (int i = 0; i < size; i++) {
            ErisDropItem drop = drops[i];
            if (drop.removed() || !containsIdentity(items, drop)) {
                hook.remove(i);
                continue;
            }
            dev.brms.eris.bridge.ItemSnapshot now = server.items().snapshotOf(drop.stack());
            if (!now.equals(hook.original(i))) {
                hook.replace(i, now);
            }
        }
    }

    void onDestroy(BlockDestroy hook) {
        if (!manager.hasListeners(BlockDestroyEvent.class)) {
            return;
        }
        ErisWorld world = server.objects().worldByKey(hook.block().worldKey());
        if (world == null) {
            return;
        }
        LazyDestroyEvent event =
                new LazyDestroyEvent(
                        block(world, hook.block().pos()),
                        server.blocks().data(hook.newState()),
                        server.blocks().data(hook.state()),
                        hook);
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
            return;
        }
        String effect = ((ErisBlockData) event.getEffectBlock()).state();
        if (!effect.equals(hook.state())) {
            hook.effectState(effect);
        }
        hook.playEffect(event.playEffect());
        hook.dropItems(event.willDrop());
        if (event.setExperience != null) {
            hook.exp(event.setExperience);
        }
    }

    void onDamage(BlockDamage hook) {
        if (!manager.hasListeners(BlockDamageEvent.class)) {
            return;
        }
        ErisWorld world = server.objects().worldByKey(hook.block().worldKey());
        if (world == null) {
            return;
        }
        BlockDamageEvent event =
                new BlockDamageEvent(
                        server.objects().player(hook.player()),
                        block(world, hook.block().pos()),
                        FACES[hook.face().ordinal()],
                        server.objects().mirror(hook.item()),
                        hook.instaBreak());
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
        hook.instaBreak(event.getInstaBreak());
    }

    private static Block block(ErisWorld world, BlockCoord at) {
        return world.getBlockAt(at.x(), at.y(), at.z());
    }

    void onIgnite(BlockIgnite hook) {
        if (!manager.hasListeners(BlockIgniteEvent.class)) {
            return;
        }
        ErisWorld world = server.objects().worldByKey(hook.worldKey());
        if (world == null) {
            return;
        }
        Block source = null;
        if (hook.source().isPresent()) {
            source = block(world, hook.source().get());
        }
        Entity entity = null;
        if (hook.entity().isPresent()) {
            EntityBridge igniter = hook.entity().get();
            entity = server.objects().entity(igniter);
        }
        BlockIgniteEvent event =
                new BlockIgniteEvent(
                        block(world, hook.position()),
                        CAUSES[hook.cause().ordinal()],
                        entity,
                        source);
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
        }
    }

    void onBurn(BlockBurn hook) {
        if (!manager.hasListeners(BlockBurnEvent.class)) {
            return;
        }
        ErisWorld world = server.objects().worldByKey(hook.worldKey());
        if (world == null) {
            return;
        }
        BlockBurnEvent event =
                new BlockBurnEvent(block(world, hook.position()), block(world, hook.source()));
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
        }
    }

    /**
     * The new state is written back only when a plugin read it and left it different: the game then
     * sets its own state object and no text is parsed.
     */
    void onSpread(BlockSpread hook) {
        if (!manager.hasListeners(BlockSpreadEvent.class)) {
            return;
        }
        ErisWorld world = server.objects().worldByKey(hook.worldKey());
        if (world == null) {
            return;
        }
        LazySpreadEvent event =
                new LazySpreadEvent(
                        block(world, hook.position()), block(world, hook.source()), hook);
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
            return;
        }
        if (event.state != null) {
            String now = ((ErisBlockData) event.state.getBlockData()).state();
            if (!now.equals(hook.newState())) {
                hook.newState(now);
            }
        }
    }

    /** Hot path: the event builds its target block only when a plugin asks for it. */
    void onFlow(BlockFlow hook) {
        if (!manager.hasListeners(BlockFromToEvent.class)) {
            return;
        }
        ErisWorld world = server.objects().worldByKey(hook.worldKey());
        if (world == null) {
            return;
        }
        BlockFromToEvent event =
                new BlockFromToEvent(
                        block(world, hook.source()), FACES[hook.direction().ordinal()]);
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
        }
    }

    /** As {@link #onSpread}: the state is written back only when a plugin left it different. */
    void onForm(BlockForm hook) {
        if (!manager.hasListeners(BlockFormEvent.class)) {
            return;
        }
        ErisWorld world = server.objects().worldByKey(hook.worldKey());
        if (world == null) {
            return;
        }
        LazyFormEvent event = new LazyFormEvent(block(world, hook.position()), hook);
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
            return;
        }
        if (event.state != null) {
            String now = ((ErisBlockData) event.state.getBlockData()).state();
            if (!now.equals(hook.newState())) {
                hook.newState(now);
            }
        }
    }

    /**
     * {@code PlayerBucketFillEvent} and {@code PlayerBucketEmptyEvent} as Paper builds them: the
     * material is the item in the hand, the item is the bucket that results, a fresh stack of one.
     * Powder snow in or out of a cauldron fires them too, which Paper does not do (ADR-071).
     */
    void onBucket(PlayerBucket hook) {
        boolean fill = hook.kind() == PlayerBucket.Kind.FILL;
        if (!manager.hasListeners(
                fill ? PlayerBucketFillEvent.class : PlayerBucketEmptyEvent.class)) {
            return;
        }
        ErisWorld world = server.objects().worldByKey(hook.worldKey());
        if (world == null) {
            return;
        }
        Player player = server.objects().player(hook.player());
        Block block = block(world, hook.position());
        Block clicked = block(world, hook.clicked());
        BlockFace face =
                !fill && pouredIntoProtectedCauldron(hook, clicked)
                        ? BlockFace.SELF
                        : FACES[hook.face().ordinal()];
        Material bucket = server.items().materialOf(hook.bucketKey());
        boolean nothing = ItemSnapshot.EMPTY_KEY.equals(hook.resultKey());
        ItemSnapshot result = ItemSnapshot.of(hook.resultKey(), nothing ? 0 : 1);
        ItemStack item = server.items().stack(result);
        EquipmentSlot hand = hook.offHand() ? EquipmentSlot.OFF_HAND : EquipmentSlot.HAND;
        PlayerBucketEvent event =
                fill
                        ? new FillEvent(player, block, clicked, face, bucket, item, hand)
                        : new EmptyEvent(player, block, clicked, face, bucket, item, hand);
        ErisBlock reporting = fill ? reportScoopedSnow(clicked, hook.resultKey()) : null;
        try {
            manager.callEvent(event);
        } finally {
            if (reporting != null) {
                reporting.reportType(null);
            }
        }
        if (event.isCancelled()) {
            hook.cancelled(true);
        } else if (changed(event.getItemStack(), result)) {
            warnReplacedBucketItem(null);
        }
    }

    /**
     * ADR-071: a claim plugin judges a pour at {@code getBlockClicked().getRelative(face)}, so a
     * pour that changes a cauldron with powder snow, or brings powder snow into one, names no side.
     * The pour must go into the clicked block: a bucket that pours beside a cauldron is judged
     * where it pours.
     */
    private static boolean pouredIntoProtectedCauldron(PlayerBucket hook, Block clicked) {
        // Powder snow is only poured into a cauldron; placing it is a block placement.
        return hook.bucketKey().equals("minecraft:powder_snow_bucket")
                || (hook.position().equals(hook.clicked())
                        && clicked.getType() == Material.POWDER_SNOW_CAULDRON);
    }

    /**
     * ADR-071: at a powder snow cauldron, {@code getBlockClicked} answers {@code getType} with the
     * contents while the event is being handled. GriefPrevention 16.18.5 does not refuse a fill
     * whose clicked block is solid ({@code PlayerEventHandler#onPlayerBucketFill}), and no other
     * event of a cauldron click reaches it for powder snow. {@code getBlock} stays the cauldron.
     *
     * @return the block that now reports the contents, to be reset after the event, or null
     */
    private static ErisBlock reportScoopedSnow(Block clicked, String resultKey) {
        if (!resultKey.equals("minecraft:powder_snow_bucket")
                || clicked.getType() != Material.POWDER_SNOW_CAULDRON) {
            return null;
        }
        ErisBlock block = (ErisBlock) clicked;
        block.reportType(Material.POWDER_SNOW);
        return block;
    }

    private boolean changed(ItemStack now, ItemSnapshot result) {
        ItemSnapshot snapshot = server.items().snapshotOf(now);
        return snapshot.isEmpty() ? !result.isEmpty() : !snapshot.equals(result);
    }

    /**
     * ADR-039 section 3: once per plugin. An edit made in place is noticed only after the dispatch,
     * when no plugin can be named; it is not warned about again when a named one already was.
     */
    private void warnReplacedBucketItem(String plugin) {
        if (plugin == null && !replacedBucketItems.isEmpty()) {
            return;
        }
        String name = plugin == null ? "A plugin" : plugin;
        if (replacedBucketItems.add(name)) {
            server.getLogger()
                    .warning(
                            name
                                    + " changed the item of a bucket event, which Eris does not"
                                    + " support: the game's own bucket is used (ADR-039).");
        }
    }

    private void itemSet(PlayerBucketEvent event, ItemStack item) {
        ItemSnapshot before = server.items().snapshotOf(event.getItemStack());
        if (changed(item, before)) {
            warnReplacedBucketItem(CallerPlugin.name());
        }
    }

    private final class FillEvent extends PlayerBucketFillEvent {

        FillEvent(
                Player player,
                Block block,
                Block clicked,
                BlockFace face,
                Material bucket,
                ItemStack item,
                EquipmentSlot hand) {
            super(player, block, clicked, face, bucket, item, hand);
        }

        @Override
        public void setItemStack(ItemStack item) {
            itemSet(this, item);
            super.setItemStack(item);
        }

        @Override
        public String getEventName() {
            return "PlayerBucketFillEvent";
        }
    }

    private final class EmptyEvent extends PlayerBucketEmptyEvent {

        EmptyEvent(
                Player player,
                Block block,
                Block clicked,
                BlockFace face,
                Material bucket,
                ItemStack item,
                EquipmentSlot hand) {
            super(player, block, clicked, face, bucket, item, hand);
        }

        @Override
        public void setItemStack(ItemStack item) {
            itemSet(this, item);
            super.setItemStack(item);
        }

        @Override
        public String getEventName() {
            return "PlayerBucketEmptyEvent";
        }
    }

    /** {@code BlockFormEvent} whose new state is built on the first read (ADR-039 section 9). */
    private final class LazyFormEvent extends BlockFormEvent {

        private final BlockForm hook;
        private ErisBlockState state;

        LazyFormEvent(Block block, BlockForm hook) {
            super(block, null);
            this.hook = hook;
        }

        @Override
        public BlockState getNewState() {
            if (state == null) {
                state =
                        server.objects()
                                .blockState(
                                        (ErisBlock) getBlock(),
                                        server.blocks().data(hook.newState()),
                                        true);
            }
            return state;
        }

        @Override
        public String getEventName() {
            return "BlockFormEvent";
        }
    }

    /**
     * {@code BlockSpreadEvent} whose new state is built on the first read (ADR-039 section 9): a
     * listener that only looks at positions costs no state text and no snapshot. The event name and
     * the handler list stay those of {@code BlockSpreadEvent}.
     */
    private final class LazySpreadEvent extends BlockSpreadEvent {

        private final BlockSpread hook;
        private ErisBlockState state;

        LazySpreadEvent(Block block, Block source, BlockSpread hook) {
            super(block, source, null);
            this.hook = hook;
        }

        @Override
        public BlockState getNewState() {
            if (state == null) {
                state =
                        server.objects()
                                .blockState(
                                        (ErisBlock) getBlock(),
                                        server.blocks().data(hook.newState()),
                                        true);
            }
            return state;
        }

        @Override
        public String getEventName() {
            return "BlockSpreadEvent";
        }
    }

    /** Paper's event takes the experience as a number; here it is read when first asked for. */
    private static final class LazyDestroyEvent extends BlockDestroyEvent {

        private final BlockDestroy hook;
        private Integer setExperience;

        LazyDestroyEvent(
                Block block,
                org.bukkit.block.data.BlockData newState,
                org.bukkit.block.data.BlockData effect,
                BlockDestroy hook) {
            super(block, newState, effect, 0, hook.dropItems());
            this.hook = hook;
        }

        @Override
        public int getExpToDrop() {
            return setExperience != null ? setExperience : hook.exp();
        }

        @Override
        public void setExpToDrop(int exp) {
            setExperience = exp;
        }

        @Override
        public String getEventName() {
            return "BlockDestroyEvent";
        }
    }

    private static boolean containsIdentity(List<Item> items, Item item) {
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i) == item) {
                return true;
            }
        }
        return false;
    }
}
