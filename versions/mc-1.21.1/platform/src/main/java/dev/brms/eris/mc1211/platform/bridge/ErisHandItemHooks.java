// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.ArmorChange;
import dev.brms.eris.bridge.ArmorStandManipulate;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.BookEdit;
import dev.brms.eris.bridge.EquipmentSlotKind;
import dev.brms.eris.bridge.FlowerPot;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.ItemFrameChange;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.ItemUseHooks;
import dev.brms.eris.bridge.LecternInsert;
import dev.brms.eris.bridge.LecternPage;
import dev.brms.eris.bridge.PickItem;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.SwapHands;
import dev.brms.eris.mc1211.platform.HandItemMixinSupport;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.LecternMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.entity.LecternBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.living.LivingEquipmentChangeEvent;
import net.neoforged.neoforge.event.entity.living.LivingSwapItemsEvent;

/**
 * The hooks of ADR-071 track I1: hands, armour, block picking, armour stands, item frames, flower
 * pots, lecterns and books. Every exchange is asked before it happens, and afterwards what was
 * asked about is looked at again: a handler that removed the stand, broke the block, kicked the
 * player or moved the stack counts as a refusal. An unchanged stack stays the game's own object; an
 * edited one is a copy. A hook that fails answers as if no plugin listened.
 */
class ErisHandItemHooks implements ItemUseHooks, HandItemMixinSupport.Handler {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<SwapHands> swapHook;
    private final SimpleHookPoint<PickItem> pickHook;
    private final SimpleHookPoint<ArmorChange> armorHook;
    private final SimpleHookPoint<ArmorStandManipulate> standHook;
    private final SimpleHookPoint<ItemFrameChange> frameHook;
    private final SimpleHookPoint<FlowerPot> potHook;
    private final SimpleHookPoint<LecternInsert> insertHook;
    private final SimpleHookPoint<LecternPage> pageHook;
    private final SimpleHookPoint<BookEdit> bookHook;
    private final ActivatingHookPoint<SwapHands> swapActive;
    private final ActivatingHookPoint<PickItem> pickActive;
    private final ActivatingHookPoint<ArmorChange> armorActive;
    private final ActivatingHookPoint<ArmorStandManipulate> standActive;
    private final ActivatingHookPoint<ItemFrameChange> frameActive;
    private final ActivatingHookPoint<FlowerPot> potActive;
    private final ActivatingHookPoint<LecternInsert> insertActive;
    private final ActivatingHookPoint<LecternPage> pageActive;
    private final ActivatingHookPoint<BookEdit> bookActive;
    private final Consumer<LivingEquipmentChangeEvent> armorListener = this::onEquipment;
    private final Set<String> failures = ConcurrentHashMap.newKeySet();
    // Server thread only: what is being asked about (ADR-070 rule 6).
    private final Set<Object> asking = new HashSet<>();
    // Guarded by this.
    private boolean listening;
    private boolean handsClosed;

    ErisHandItemHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.swapHook = new SimpleHookPoint<>("player.swapHands", logger);
        this.pickHook = new SimpleHookPoint<>("player.pickItem", logger);
        this.armorHook = new SimpleHookPoint<>("player.armorChange", logger);
        this.standHook = new SimpleHookPoint<>("player.armorStand", logger);
        this.frameHook = new SimpleHookPoint<>("player.frame", logger);
        this.potHook = new SimpleHookPoint<>("player.flowerPot", logger);
        this.insertHook = new SimpleHookPoint<>("player.lecternInsert", logger);
        this.pageHook = new SimpleHookPoint<>("player.lecternPage", logger);
        this.bookHook = new SimpleHookPoint<>("player.editBook", logger);
        this.swapActive = new ActivatingHookPoint<>(swapHook, this::syncHands);
        this.pickActive = new ActivatingHookPoint<>(pickHook, this::syncHands);
        this.armorActive = new ActivatingHookPoint<>(armorHook, this::syncHands);
        this.standActive = new ActivatingHookPoint<>(standHook, this::syncHands);
        this.frameActive = new ActivatingHookPoint<>(frameHook, this::syncHands);
        this.potActive = new ActivatingHookPoint<>(potHook, this::syncHands);
        this.insertActive = new ActivatingHookPoint<>(insertHook, this::syncHands);
        this.pageActive = new ActivatingHookPoint<>(pageHook, this::syncHands);
        this.bookActive = new ActivatingHookPoint<>(bookHook, this::syncHands);
    }

    @Override
    public HookPoint<SwapHands> swapHands() {
        return swapActive;
    }

    @Override
    public HookPoint<PickItem> pickItem() {
        return pickActive;
    }

    @Override
    public HookPoint<ArmorChange> armorChange() {
        return armorActive;
    }

    @Override
    public HookPoint<ArmorStandManipulate> armorStand() {
        return standActive;
    }

    @Override
    public HookPoint<ItemFrameChange> frame() {
        return frameActive;
    }

    @Override
    public HookPoint<FlowerPot> flowerPot() {
        return potActive;
    }

    @Override
    public HookPoint<LecternInsert> lecternInsert() {
        return insertActive;
    }

    @Override
    public HookPoint<LecternPage> lecternPage() {
        return pageActive;
    }

    @Override
    public HookPoint<BookEdit> editBook() {
        return bookActive;
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.BucketEntity> bucketEntity() {
        return bridge.itemUse().bucketEntity();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.BlockHarvest> harvest() {
        return bridge.itemUse().harvest();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.BlockShear> shearBlock() {
        return bridge.itemUse().shearBlock();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.EntityNaming> nameEntity() {
        return bridge.itemUse().nameEntity();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.EntityPlacement> placeEntity() {
        return bridge.itemUse().placeEntity();
    }

    private synchronized void syncHands() {
        if (handsClosed) {
            return;
        }
        HandItemMixinSupport.set(
                swapHook.hasSubscribers() ? this : null,
                pickHook.hasSubscribers() ? this : null,
                standHook.hasSubscribers() ? this : null,
                frameHook.hasSubscribers() ? this : null,
                potHook.hasSubscribers() ? this : null,
                insertHook.hasSubscribers() ? this : null,
                pageHook.hasSubscribers() ? this : null,
                bookHook.hasSubscribers() ? this : null);
        boolean wanted = armorHook.hasSubscribers();
        if (wanted != listening) {
            listening = wanted;
            if (wanted) {
                NeoForge.EVENT_BUS.addListener(
                        EventPriority.NORMAL,
                        false,
                        LivingEquipmentChangeEvent.class,
                        armorListener);
            } else {
                NeoForge.EVENT_BUS.unregister(armorListener);
            }
        }
    }

    synchronized void closeHands() {
        handsClosed = true;
        HandItemMixinSupport.clear(this);
        if (listening) {
            listening = false;
            NeoForge.EVENT_BUS.unregister(armorListener);
        }
    }

    // ---- armour

    private void onEquipment(LivingEquipmentChangeEvent event) {
        try {
            if (!(event.getEntity() instanceof ServerPlayer player)
                    || player instanceof FakePlayer
                    || event.getSlot().getType() != EquipmentSlot.Type.HUMANOID_ARMOR
                    || !armorHook.hasSubscribers()
                    || !player.getServer().isSameThread()
                    || PromotionGuard.active()) {
                return;
            }
            armorHook.fire(
                    new ArmorChange(
                            player(player),
                            kind(event.getSlot()),
                            snapshot(event.getFrom()),
                            snapshot(event.getTo())));
        } catch (Throwable t) {
            failed("armorChange", t);
        }
    }

    // ---- hands and picking

    @Override
    public void swapHands(ServerPlayer player, LivingSwapItemsEvent.Hands event) {
        ask(
                "swapHands",
                swapHook,
                player,
                () -> {
                    Held main = Held.of(player.getMainHandItem());
                    Held off = Held.of(player.getOffhandItem());
                    ItemStack toMain = event.getItemSwappedToMainHand();
                    ItemStack toOff = event.getItemSwappedToOffHand();
                    ItemSnapshot mainGiven = snapshot(toMain);
                    ItemSnapshot offGiven = snapshot(toOff);
                    SwapHands payload = new SwapHands(player(player), mainGiven, offGiven);
                    swapHook.fire(payload);
                    if (payload.cancelled()
                            || HandItemMixinSupport.gone(player)
                            || !main.is(player.getMainHandItem())
                            || !off.is(player.getOffhandItem())) {
                        event.setCanceled(true);
                        resend(player);
                        return null;
                    }
                    if (!payload.mainHand().equals(mainGiven)) {
                        event.setItemSwappedToMainHand(stack(payload.mainHand(), toMain));
                    }
                    if (!payload.offHand().equals(offGiven)) {
                        event.setItemSwappedToOffHand(stack(payload.offHand(), toOff));
                    }
                    return null;
                },
                null);
    }

    @Override
    public HandItemMixinSupport.Pick pickItem(ServerPlayer player, int source) {
        Inventory inventory = player.getInventory();
        int target = inventory.getSuitableHotbarSlot();
        HandItemMixinSupport.Pick game = new HandItemMixinSupport.Pick(target, source);
        return ask(
                "pickItem",
                pickHook,
                player,
                () -> {
                    int selected = inventory.selected;
                    List<ItemStack> items = inventory.items;
                    Held from = Held.of(items.get(source));
                    Held to = Held.of(items.get(target));
                    PickItem payload = new PickItem(player(player), target, source);
                    pickHook.fire(payload);
                    if (payload.cancelled()
                            || HandItemMixinSupport.gone(player)
                            || inventory.selected != selected
                            || !from.is(items.get(source))
                            || !to.is(items.get(target))) {
                        return null;
                    }
                    return new HandItemMixinSupport.Pick(
                            payload.targetSlot(), payload.sourceSlot());
                },
                game);
    }

    // ---- stands and frames

    @Override
    public boolean standRefused(
            ServerPlayer player,
            ArmorStand stand,
            EquipmentSlot slot,
            ItemStack held,
            InteractionHand hand) {
        return ask(
                "armorStand",
                standHook,
                player,
                () -> {
                    ItemStack standing = stand.getItemBySlot(slot);
                    Held own = Held.of(held);
                    Held other = Held.of(standing);
                    ArmorStandManipulate payload =
                            new ArmorStandManipulate(
                                    player(player),
                                    bridge.entity(stand),
                                    snapshot(held),
                                    snapshot(standing),
                                    kind(slot),
                                    hand == InteractionHand.OFF_HAND);
                    standHook.fire(payload);
                    boolean refused =
                            payload.cancelled()
                                    || HandItemMixinSupport.gone(player)
                                    || stand.isRemoved()
                                    || !own.is(player.getItemInHand(hand))
                                    || !other.is(stand.getItemBySlot(slot));
                    if (refused) {
                        resend(player);
                    }
                    return refused;
                },
                false);
    }

    @Override
    public ItemStack framePlace(
            ServerPlayer player, ItemFrame frame, ItemStack held, InteractionHand hand) {
        return frameChange(player, frame, ItemFrameChange.Action.PLACE, held, hand);
    }

    @Override
    public ItemStack frameRotate(ServerPlayer player, ItemFrame frame) {
        return frameChange(player, frame, ItemFrameChange.Action.ROTATE, frame.getItem(), null);
    }

    @Override
    public ItemStack frameRemove(ServerPlayer player, ItemFrame frame) {
        return frameChange(player, frame, ItemFrameChange.Action.REMOVE, frame.getItem(), null);
    }

    /** {@code hand} is set for a placement only: {@code item} is then the stack in it. */
    private ItemStack frameChange(
            ServerPlayer player,
            ItemFrame frame,
            ItemFrameChange.Action action,
            ItemStack item,
            InteractionHand hand) {
        return ask(
                "frame",
                frameHook,
                player,
                () -> {
                    Held asked = Held.of(item);
                    Held framed = Held.of(frame.getItem());
                    ItemSnapshot given = snapshot(item);
                    ItemFrameChange payload =
                            new ItemFrameChange(
                                    player(player), bridge.entity(frame), action, given);
                    frameHook.fire(payload);
                    if (payload.cancelled()
                            || HandItemMixinSupport.gone(player)
                            || frame.isRemoved()
                            || !framed.is(frame.getItem())
                            || hand != null && !asked.is(player.getItemInHand(hand))) {
                        resend(player);
                        return null;
                    }
                    if (payload.item().equals(given)) {
                        return item;
                    }
                    ItemStack chosen = stack(payload.item(), item);
                    if (action != ItemFrameChange.Action.PLACE) {
                        forgetMap(frame, chosen);
                    }
                    return chosen;
                },
                item);
    }

    /**
     * Takes the framed map's marker off its map before another item replaces it: the game does so
     * only when a frame drops its item.
     */
    private void forgetMap(ItemFrame frame, ItemStack next) {
        ItemStack framed = frame.getItem();
        MapId map = framed.get(DataComponents.MAP_ID);
        if (map == null || map.equals(next.get(DataComponents.MAP_ID))) {
            return;
        }
        MapItemSavedData data = MapItem.getSavedData(framed, frame.level());
        if (data != null) {
            data.removedFromFrame(frame.getPos(), frame.getId());
            data.setDirty();
        }
    }

    // ---- pots, lecterns and books

    @Override
    public boolean potRefused(
            ServerPlayer player,
            Level level,
            BlockPos pos,
            BlockState state,
            ItemStack item,
            boolean placing) {
        return ask(
                "flowerPot",
                potHook,
                player,
                () -> {
                    Held main = Held.of(player.getMainHandItem());
                    Held off = Held.of(player.getOffhandItem());
                    FlowerPot payload =
                            new FlowerPot(player(player), ref(level, pos), snapshot(item), placing);
                    potHook.fire(payload);
                    boolean refused =
                            payload.cancelled()
                                    || HandItemMixinSupport.gone(player)
                                    || level.getBlockState(pos) != state
                                    || placing
                                            && (!main.is(player.getMainHandItem())
                                                    || !off.is(player.getOffhandItem()));
                    if (refused) {
                        resend(player);
                        resendBlock(player, level, pos);
                    }
                    return refused;
                },
                false);
    }

    @Override
    public ItemStack lecternInsert(ServerPlayer player, Level level, BlockPos pos, ItemStack book) {
        return ask(
                "lecternInsert",
                insertHook,
                player,
                () -> {
                    Held held = Held.of(book);
                    Held main = Held.of(player.getMainHandItem());
                    Held off = Held.of(player.getOffhandItem());
                    BlockState state = level.getBlockState(pos);
                    ItemSnapshot given = snapshot(book.copyWithCount(1));
                    LecternInsert payload =
                            new LecternInsert(player(player), ref(level, pos), given);
                    insertHook.fire(payload);
                    if (payload.cancelled()
                            || HandItemMixinSupport.gone(player)
                            || level.getBlockState(pos) != state
                            || state.getOptionalValue(LecternBlock.HAS_BOOK).orElse(true)
                            || !held.is(book)
                            || !main.is(player.getMainHandItem())
                            || !off.is(player.getOffhandItem())) {
                        resend(player);
                        resendBlock(player, level, pos);
                        return null;
                    }
                    return payload.book().equals(given) ? book : stack(payload.book(), book);
                },
                book);
    }

    @Override
    public int lecternPage(
            ServerPlayer player,
            LecternMenu menu,
            LecternBlockEntity lectern,
            int oldPage,
            int newPage) {
        return ask(
                "lecternPage",
                pageHook,
                player,
                () -> {
                    ItemStack book = lectern.getBook();
                    Held held = Held.of(book);
                    LecternPage payload =
                            new LecternPage(
                                    player(player),
                                    ref(lectern.getLevel(), lectern.getBlockPos()),
                                    snapshot(book),
                                    oldPage,
                                    newPage);
                    pageHook.fire(payload);
                    if (payload.cancelled()
                            || HandItemMixinSupport.gone(player)
                            || player.containerMenu != menu
                            || lectern.isRemoved()
                            || !held.is(lectern.getBook())) {
                        if (player.containerMenu == menu) {
                            send(
                                    player,
                                    () ->
                                            player.connection.send(
                                                    new ClientboundContainerSetDataPacket(
                                                            menu.containerId, 0, menu.getPage())));
                        }
                        return -1;
                    }
                    return payload.newPage();
                },
                newPage);
    }

    @Override
    public ItemStack editBook(
            ServerPlayer player, int slot, ItemStack book, ItemStack proposed, boolean signing) {
        return ask(
                "editBook",
                bookHook,
                player,
                () -> {
                    Inventory inventory = player.getInventory();
                    Held held = Held.of(book);
                    ItemSnapshot given = snapshot(proposed);
                    BookEdit payload =
                            new BookEdit(
                                    player(player),
                                    // Paper names a hotbar slot only; the off hand is -1.
                                    Inventory.isHotbarSlot(slot) ? slot : -1,
                                    snapshot(book),
                                    given,
                                    signing);
                    bookHook.fire(payload);
                    if (payload.cancelled()
                            || HandItemMixinSupport.gone(player)
                            || !held.is(inventory.getItem(slot))) {
                        resend(player);
                        return null;
                    }
                    if (payload.signing() == signing && payload.current().equals(given)) {
                        return proposed;
                    }
                    return edited(payload, book, proposed);
                },
                proposed);
    }

    /** The book a handler's data and choice to sign make, with the count the slot had. */
    private ItemStack edited(BookEdit payload, ItemStack book, ItemStack proposed) {
        ItemStack data = stack(payload.current(), proposed);
        if (data.isEmpty()) {
            return book;
        }
        return data.transmuteCopy(
                payload.signing() ? Items.WRITTEN_BOOK : Items.WRITABLE_BOOK, book.getCount());
    }

    // ---- shared

    private interface Question<T> {
        T ask();
    }

    /**
     * Runs {@code question} unless nobody listens, a chunk is being promoted, the same thing is
     * already being asked about for this player, or it fails: each then answers {@code otherwise},
     * which is the game's own way.
     */
    private <T> T ask(
            String what,
            SimpleHookPoint<?> hook,
            ServerPlayer player,
            Question<T> question,
            T otherwise) {
        Object key = List.of(what, player.getUUID());
        try {
            if (!hook.hasSubscribers() || PromotionGuard.active() || !asking.add(key)) {
                return otherwise;
            }
            try {
                return question.ask();
            } finally {
                asking.remove(key);
            }
        } catch (Throwable t) {
            failed(what, t);
            return otherwise;
        }
    }

    /** A stack as it was: the same object with the same count and components. */
    private record Held(ItemStack stack, ItemStack copy) {

        static Held of(ItemStack stack) {
            return new Held(stack, stack.copy());
        }

        boolean is(ItemStack now) {
            // Empty slots hand out different empty objects.
            return copy.isEmpty() ? now.isEmpty() : now == stack && ItemStack.matches(now, copy);
        }
    }

    // A refusal stands whether or not the client can be told: each send is guarded on its own, so
    // that a failure never reaches the catch of ask, which answers the game's own way.
    private void resend(ServerPlayer player) {
        send(
                player,
                () -> {
                    player.containerMenu.sendAllDataToRemote();
                    player.connection.send(
                            new ClientboundSetCarriedItemPacket(player.getInventory().selected));
                });
    }

    private void resendBlock(ServerPlayer player, Level level, BlockPos pos) {
        if (level instanceof ServerLevel) {
            send(
                    player,
                    () -> player.connection.send(new ClientboundBlockUpdatePacket(level, pos)));
        }
    }

    private void send(ServerPlayer player, Runnable packets) {
        try {
            if (player.connection != null) {
                packets.run();
            }
        } catch (Throwable t) {
            failed("resend", t);
        }
    }

    private PlayerBridge player(ServerPlayer player) {
        return (PlayerBridge) bridge.entity(player);
    }

    private ItemSnapshot snapshot(ItemStack stack) {
        return bridge.itemCodec().snapshot(stack.copy());
    }

    /** A new stack, never {@code live} itself. */
    private ItemStack stack(ItemSnapshot snapshot, ItemStack live) {
        return snapshot.isEmpty()
                ? ItemStack.EMPTY
                : bridge.itemCodec().toStackOnto(snapshot, live).copy();
    }

    private static BlockRef ref(Level level, BlockPos pos) {
        return new BlockRef(
                level.dimension().location().toString(),
                new BlockCoord(pos.getX(), pos.getY(), pos.getZ()));
    }

    private static EquipmentSlotKind kind(EquipmentSlot slot) {
        return switch (slot) {
            case MAINHAND -> EquipmentSlotKind.MAIN_HAND;
            case OFFHAND -> EquipmentSlotKind.OFF_HAND;
            case FEET -> EquipmentSlotKind.FEET;
            case LEGS -> EquipmentSlotKind.LEGS;
            case CHEST, BODY -> EquipmentSlotKind.CHEST;
            case HEAD -> EquipmentSlotKind.HEAD;
        };
    }

    private void failed(String what, Throwable t) {
        if (failures.add(what)) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris item hook '"
                            + what
                            + "' failed and was skipped (the game goes on): "
                            + t);
        }
    }
}
