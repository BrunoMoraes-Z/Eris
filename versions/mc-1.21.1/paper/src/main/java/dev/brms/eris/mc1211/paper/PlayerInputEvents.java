// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.ClientOption;
import com.destroystokyo.paper.SkinParts;
import com.destroystokyo.paper.event.player.PlayerClientOptionsChangeEvent;
import com.destroystokyo.paper.event.player.PlayerUseUnknownEntityEvent;
import dev.brms.eris.bridge.ArmSwing;
import dev.brms.eris.bridge.BlockDamageAbort;
import dev.brms.eris.bridge.ClientOptions;
import dev.brms.eris.bridge.ClientOptionsChange;
import dev.brms.eris.bridge.InputToggle;
import dev.brms.eris.bridge.RecipeBookSettings;
import dev.brms.eris.bridge.ResourcePackStatus;
import dev.brms.eris.bridge.UnknownEntityUse;
import io.papermc.paper.event.player.PlayerArmSwingEvent;
import java.util.Map;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.block.BlockDamageAbortEvent;
import org.bukkit.event.player.PlayerChangedMainHandEvent;
import org.bukkit.event.player.PlayerRecipeBookSettingsChangeEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.event.player.PlayerToggleSprintEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.MainHand;
import org.bukkit.util.Vector;

/**
 * What a player's client does (ADR-071 track A1): toggles, arm swings, settings, resource pack and
 * recipe book answers, unknown entities and the abort of mining. Each handler checks for a listener
 * before it builds anything.
 */
final class PlayerInputEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    PlayerInputEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    void onToggle(InputToggle toggle) {
        Class<? extends Event> type =
                switch (toggle.kind()) {
                    case SNEAK -> PlayerToggleSneakEvent.class;
                    case SPRINT -> PlayerToggleSprintEvent.class;
                    case FLIGHT -> PlayerToggleFlightEvent.class;
                };
        if (!manager.hasListeners(type)) {
            return;
        }
        Player player = server.objects().player(toggle.player());
        Event event =
                switch (toggle.kind()) {
                    case SNEAK -> new PlayerToggleSneakEvent(player, toggle.on());
                    case SPRINT -> new PlayerToggleSprintEvent(player, toggle.on());
                    case FLIGHT -> new PlayerToggleFlightEvent(player, toggle.on());
                };
        manager.callEvent(event);
        toggle.cancelled(((Cancellable) event).isCancelled());
    }

    /** {@code PlayerArmSwingEvent}, which {@code PlayerAnimationEvent} listeners hear too. */
    void onSwing(ArmSwing swing) {
        if (!manager.hasListeners(PlayerArmSwingEvent.class)) {
            return;
        }
        PlayerArmSwingEvent event =
                new PlayerArmSwingEvent(
                        server.objects().player(swing.player()),
                        swing.offHand() ? EquipmentSlot.OFF_HAND : EquipmentSlot.HAND);
        manager.callEvent(event);
        swing.cancelled(event.isCancelled());
    }

    /**
     * Paper's order: the settings event, always, then the main hand event when the hand changed.
     * Both come before the settings are applied, and while they run the player answers the old
     * ones, which the event's {@code has...Changed} methods compare against.
     */
    void onOptions(ClientOptionsChange change) {
        boolean settings = manager.hasListeners(PlayerClientOptionsChangeEvent.class);
        ClientOptions previous = change.previous();
        ClientOptions current = change.current();
        boolean hand =
                previous.leftHanded() != current.leftHanded()
                        && manager.hasListeners(PlayerChangedMainHandEvent.class);
        if (!settings && !hand) {
            return;
        }
        Player player = server.objects().player(change.player());
        ClientOptions outer = null;
        ErisPlayer eris = player instanceof ErisPlayer found ? found : null;
        if (eris != null) {
            outer = eris.changingOptions(previous);
        }
        try {
            if (settings) {
                manager.callEvent(new PlayerClientOptionsChangeEvent(player, options(current)));
            }
            if (hand) {
                // Paper builds it from the hand the player still has: the old one.
                manager.callEvent(
                        new PlayerChangedMainHandEvent(player, mainHand(previous.leftHanded())));
            }
        } finally {
            if (eris != null) {
                eris.changingOptions(outer);
            }
        }
    }

    private static Map<ClientOption<?>, Object> options(ClientOptions options) {
        return Map.of(
                ClientOption.LOCALE, options.locale(),
                ClientOption.VIEW_DISTANCE, options.viewDistance(),
                ClientOption.CHAT_VISIBILITY, chat(options.chat()),
                ClientOption.CHAT_COLORS_ENABLED, options.chatColors(),
                ClientOption.SKIN_PARTS, skinParts(options.skinParts()),
                ClientOption.MAIN_HAND, mainHand(options.leftHanded()),
                ClientOption.ALLOW_SERVER_LISTINGS, options.listed(),
                ClientOption.TEXT_FILTERING_ENABLED, options.textFiltering());
    }

    static ClientOption.ChatVisibility chat(ClientOptions.ChatMode mode) {
        return switch (mode) {
            case FULL -> ClientOption.ChatVisibility.FULL;
            case SYSTEM -> ClientOption.ChatVisibility.SYSTEM;
            case HIDDEN -> ClientOption.ChatVisibility.HIDDEN;
        };
    }

    static MainHand mainHand(boolean left) {
        return left ? MainHand.LEFT : MainHand.RIGHT;
    }

    /** The seven bits of the client's skin settings, as Paper's {@code PaperSkinParts}. */
    static SkinParts skinParts(int raw) {
        return new Parts(raw);
    }

    private record Parts(int getRaw) implements SkinParts {
        @Override
        public boolean hasCapeEnabled() {
            return has(0);
        }

        @Override
        public boolean hasJacketEnabled() {
            return has(1);
        }

        @Override
        public boolean hasLeftSleeveEnabled() {
            return has(2);
        }

        @Override
        public boolean hasRightSleeveEnabled() {
            return has(3);
        }

        @Override
        public boolean hasLeftPantsEnabled() {
            return has(4);
        }

        @Override
        public boolean hasRightPantsEnabled() {
            return has(5);
        }

        @Override
        public boolean hasHatsEnabled() {
            return has(6);
        }

        private boolean has(int bit) {
            return (getRaw >> bit & 1) == 1;
        }
    }

    void onPackStatus(ResourcePackStatus answer) {
        if (!manager.hasListeners(PlayerResourcePackStatusEvent.class)) {
            return;
        }
        manager.callEvent(
                new PlayerResourcePackStatusEvent(
                        server.objects().player(answer.player()),
                        answer.packId(),
                        PlayerResourcePackStatusEvent.Status.valueOf(answer.status().name())));
    }

    void onRecipeBook(RecipeBookSettings settings) {
        if (!manager.hasListeners(PlayerRecipeBookSettingsChangeEvent.class)) {
            return;
        }
        manager.callEvent(
                new PlayerRecipeBookSettingsChangeEvent(
                        server.objects().player(settings.player()),
                        PlayerRecipeBookSettingsChangeEvent.RecipeBookType.valueOf(
                                settings.book().name()),
                        settings.open(),
                        settings.filtering()));
    }

    void onUnknownEntity(UnknownEntityUse use) {
        if (!manager.hasListeners(PlayerUseUnknownEntityEvent.class)) {
            return;
        }
        manager.callEvent(
                new PlayerUseUnknownEntityEvent(
                        server.objects().player(use.player()),
                        use.entityId(),
                        use.attack(),
                        use.offHand() ? EquipmentSlot.OFF_HAND : EquipmentSlot.HAND,
                        use.point().map(at -> new Vector(at.x(), at.y(), at.z())).orElse(null)));
    }

    void onDamageAbort(BlockDamageAbort abort) {
        if (!manager.hasListeners(BlockDamageAbortEvent.class)) {
            return;
        }
        ErisWorld world = server.objects().worldByKey(abort.block().worldKey());
        if (world == null) {
            return;
        }
        var at = abort.block().pos();
        manager.callEvent(
                new BlockDamageAbortEvent(
                        server.objects().player(abort.player()),
                        world.getBlockAt(at.x(), at.y(), at.z()),
                        server.objects().mirror(abort.item())));
    }
}
