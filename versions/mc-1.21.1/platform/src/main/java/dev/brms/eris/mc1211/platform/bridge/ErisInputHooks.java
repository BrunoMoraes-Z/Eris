// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.ArmSwing;
import dev.brms.eris.bridge.ClientOptions;
import dev.brms.eris.bridge.ClientOptionsChange;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.InputToggle;
import dev.brms.eris.bridge.PlayerInputHooks;
import dev.brms.eris.bridge.RecipeBookSettings;
import dev.brms.eris.bridge.ResourcePackStatus;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.UnknownEntityUse;
import dev.brms.eris.bridge.Vec3d;
import dev.brms.eris.mc1211.platform.InputMixinSupport;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.network.protocol.common.ServerboundResourcePackPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.inventory.RecipeBookType;
import net.minecraft.world.phys.Vec3;

/** The hooks fed by a client's input packets (ADR-071 track A1). */
final class ErisInputHooks
        implements PlayerInputHooks,
                InputMixinSupport.Toggles,
                InputMixinSupport.Swings,
                InputMixinSupport.Options,
                InputMixinSupport.PackStatuses,
                InputMixinSupport.RecipeBooks,
                InputMixinSupport.UnknownEntities {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<InputToggle> toggleHook;
    private final SimpleHookPoint<ArmSwing> swingHook;
    private final SimpleHookPoint<ClientOptionsChange> optionsHook;
    private final SimpleHookPoint<ResourcePackStatus> packHook;
    private final SimpleHookPoint<RecipeBookSettings> recipeHook;
    private final SimpleHookPoint<UnknownEntityUse> unknownHook;
    private final ActivatingHookPoint<InputToggle> toggleActive;
    private final ActivatingHookPoint<ArmSwing> swingActive;
    private final ActivatingHookPoint<ClientOptionsChange> optionsActive;
    private final ActivatingHookPoint<ResourcePackStatus> packActive;
    private final ActivatingHookPoint<RecipeBookSettings> recipeActive;
    private final ActivatingHookPoint<UnknownEntityUse> unknownActive;
    private final Set<String> failures = ConcurrentHashMap.newKeySet();
    // Guarded by this.
    private boolean closed;

    ErisInputHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.toggleHook = new SimpleHookPoint<>("player.toggle", logger);
        this.swingHook = new SimpleHookPoint<>("player.swing", logger);
        this.optionsHook = new SimpleHookPoint<>("player.options", logger);
        this.packHook = new SimpleHookPoint<>("player.packStatus", logger);
        this.recipeHook = new SimpleHookPoint<>("player.recipeBook", logger);
        this.unknownHook = new SimpleHookPoint<>("player.unknownEntity", logger);
        this.toggleActive = new ActivatingHookPoint<>(toggleHook, this::sync);
        this.swingActive = new ActivatingHookPoint<>(swingHook, this::sync);
        this.optionsActive = new ActivatingHookPoint<>(optionsHook, this::sync);
        this.packActive = new ActivatingHookPoint<>(packHook, this::sync);
        this.recipeActive = new ActivatingHookPoint<>(recipeHook, this::sync);
        this.unknownActive = new ActivatingHookPoint<>(unknownHook, this::sync);
    }

    @Override
    public HookPoint<InputToggle> toggle() {
        return toggleActive;
    }

    @Override
    public HookPoint<ArmSwing> swing() {
        return swingActive;
    }

    @Override
    public HookPoint<ClientOptionsChange> options() {
        return optionsActive;
    }

    @Override
    public HookPoint<ResourcePackStatus> packStatus() {
        return packActive;
    }

    @Override
    public HookPoint<RecipeBookSettings> recipeBook() {
        return recipeActive;
    }

    @Override
    public HookPoint<UnknownEntityUse> unknownEntity() {
        return unknownActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        // Server thread and plugin loading only: a handler is never read in between.
        InputMixinSupport.release(this);
        if (toggleHook.hasSubscribers()) {
            InputMixinSupport.toggles(this);
        }
        if (swingHook.hasSubscribers()) {
            InputMixinSupport.swings(this);
        }
        if (optionsHook.hasSubscribers()) {
            InputMixinSupport.options(this);
        }
        if (packHook.hasSubscribers()) {
            InputMixinSupport.packStatuses(this);
        }
        if (recipeHook.hasSubscribers()) {
            InputMixinSupport.recipeBooks(this);
        }
        if (unknownHook.hasSubscribers()) {
            InputMixinSupport.unknownEntities(this);
        }
    }

    synchronized void close() {
        closed = true;
        InputMixinSupport.release(this);
    }

    private void failed(String what, Throwable t) {
        if (failures.add(what)) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris player input hook '"
                            + what
                            + "' failed and was skipped (the game goes on): "
                            + t);
        }
    }

    private boolean toggled(ServerPlayer player, InputToggle.Kind kind, boolean on) {
        try {
            InputToggle payload = new InputToggle(bridge.wrap(player), kind, on);
            toggleHook.fire(payload);
            return payload.cancelled();
        } catch (Throwable t) {
            failed("toggle", t);
            return false;
        }
    }

    @Override
    public boolean command(ServerPlayer player, ServerboundPlayerCommandPacket.Action action) {
        // As Paper: asked for every packet, also when nothing would change.
        if (player.isRemoved()) {
            return false;
        }
        return switch (action) {
            case PRESS_SHIFT_KEY -> toggled(player, InputToggle.Kind.SNEAK, true);
            case RELEASE_SHIFT_KEY -> toggled(player, InputToggle.Kind.SNEAK, false);
            case START_SPRINTING -> toggled(player, InputToggle.Kind.SPRINT, true);
            case STOP_SPRINTING -> toggled(player, InputToggle.Kind.SPRINT, false);
            default -> false;
        };
    }

    @Override
    public boolean riderSneak(ServerPlayer player, boolean sneaking) {
        return toggled(player, InputToggle.Kind.SNEAK, sneaking);
    }

    @Override
    public boolean flight(ServerPlayer player, boolean flying) {
        return toggled(player, InputToggle.Kind.FLIGHT, flying);
    }

    @Override
    public boolean swing(ServerPlayer player, InteractionHand hand) {
        try {
            ArmSwing payload = new ArmSwing(bridge.wrap(player), hand == InteractionHand.OFF_HAND);
            swingHook.fire(payload);
            return payload.cancelled();
        } catch (Throwable t) {
            failed("swing", t);
            return false;
        }
    }

    @Override
    public void changing(ServerPlayer player, ClientInformation next) {
        try {
            optionsHook.fire(
                    new ClientOptionsChange(
                            bridge.wrap(player),
                            options(player.clientInformation()),
                            options(next)));
        } catch (Throwable t) {
            failed("options", t);
        }
    }

    @Override
    public void login(ServerPlayer player, ClientInformation next) {
        try {
            // Not wrap: the player is not in the world yet. Before the login a player has the
            // game's default settings, as Paper's event sees them.
            optionsHook.fire(
                    new ClientOptionsChange(
                            bridge.ownerPlayer(player),
                            options(ClientInformation.createDefault()),
                            options(next)));
        } catch (Throwable t) {
            failed("options", t);
        }
    }

    private static ClientOptions options(ClientInformation information) {
        return new ClientOptions(
                information.language(),
                information.viewDistance(),
                switch (information.chatVisibility()) {
                    case FULL -> ClientOptions.ChatMode.FULL;
                    case SYSTEM -> ClientOptions.ChatMode.SYSTEM;
                    case HIDDEN -> ClientOptions.ChatMode.HIDDEN;
                },
                information.chatColors(),
                information.modelCustomisation(),
                information.mainHand() == HumanoidArm.LEFT,
                information.allowsListing(),
                information.textFilteringEnabled());
    }

    @Override
    public void answered(ServerPlayer player, ServerboundResourcePackPacket packet) {
        try {
            // Never wrap a player who left (a required pack just kicked them): the wrapper would
            // list them as online again.
            var wrapped =
                    player.hasDisconnected() ? bridge.ownerPlayer(player) : bridge.wrap(player);
            packHook.fire(
                    new ResourcePackStatus(
                            wrapped,
                            packet.id(),
                            ResourcePackStatus.Status.valueOf(packet.action().name())));
        } catch (Throwable t) {
            failed("packStatus", t);
        }
    }

    @Override
    public void changing(
            ServerPlayer player, RecipeBookType book, boolean open, boolean filtering) {
        try {
            RecipeBookSettings.Book known = book(book);
            if (known != null) {
                recipeHook.fire(
                        new RecipeBookSettings(bridge.wrap(player), known, open, filtering));
            }
        } catch (Throwable t) {
            failed("recipeBook", t);
        }
    }

    /** Null for a book a mod added: Bukkit has no constant for it. */
    private static RecipeBookSettings.Book book(RecipeBookType book) {
        if (book == RecipeBookType.CRAFTING) {
            return RecipeBookSettings.Book.CRAFTING;
        }
        if (book == RecipeBookType.FURNACE) {
            return RecipeBookSettings.Book.FURNACE;
        }
        if (book == RecipeBookType.BLAST_FURNACE) {
            return RecipeBookSettings.Book.BLAST_FURNACE;
        }
        return book == RecipeBookType.SMOKER ? RecipeBookSettings.Book.SMOKER : null;
    }

    @Override
    public void used(ServerPlayer player, int entityId, ServerboundInteractPacket packet) {
        try {
            var wrapped = bridge.wrap(player);
            packet.dispatch(
                    new ServerboundInteractPacket.Handler() {
                        @Override
                        public void onInteraction(InteractionHand hand) {
                            fire(false, hand, null);
                        }

                        @Override
                        public void onInteraction(InteractionHand hand, Vec3 point) {
                            fire(false, hand, point);
                        }

                        @Override
                        public void onAttack() {
                            fire(true, InteractionHand.MAIN_HAND, null);
                        }

                        private void fire(boolean attack, InteractionHand hand, Vec3 point) {
                            unknownHook.fire(
                                    new UnknownEntityUse(
                                            wrapped,
                                            entityId,
                                            attack,
                                            hand == InteractionHand.OFF_HAND,
                                            Optional.ofNullable(point)
                                                    .map(at -> new Vec3d(at.x, at.y, at.z))));
                        }
                    });
        } catch (Throwable t) {
            failed("unknownEntity", t);
        }
    }
}
