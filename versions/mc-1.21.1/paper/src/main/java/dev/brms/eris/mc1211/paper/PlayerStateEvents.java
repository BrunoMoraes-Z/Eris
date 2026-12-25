// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.FoodChange;
import dev.brms.eris.bridge.GameModeChange;
import dev.brms.eris.bridge.HealthRegain;
import net.kyori.adventure.text.Component;
import org.bukkit.GameMode;
import org.bukkit.entity.HumanEntity;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.inventory.ItemStack;

/**
 * The Bukkit events behind the game mode, food and health hooks (ADR-043 sections 2 and 3). Each
 * handler checks for a listener before it builds anything, and writes back only what a plugin
 * changed. The constructor arguments are those of Paper build 133 (verified with {@code javap}):
 * {@code FoodLevelChangeEvent(HumanEntity, int, ItemStack)} with a null stack when nothing is
 * eaten, {@code EntityRegainHealthEvent(Entity, double, RegainReason, boolean)}, and {@code
 * PlayerGameModeChangeEvent(Player, GameMode, Cause, Component)} whose message is empty for the two
 * commands and null otherwise.
 */
final class PlayerStateEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    PlayerStateEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    void onGameMode(GameModeChange hook) {
        if (!manager.hasListeners(PlayerGameModeChangeEvent.class)) {
            return;
        }
        PlayerGameModeChangeEvent.Cause cause =
                PlayerGameModeChangeEvent.Cause.valueOf(hook.cause().name());
        Component message =
                cause == PlayerGameModeChangeEvent.Cause.COMMAND
                                || cause == PlayerGameModeChangeEvent.Cause.DEFAULT_GAMEMODE
                        ? Component.empty()
                        : null;
        PlayerGameModeChangeEvent event =
                new PlayerGameModeChangeEvent(
                        server.objects().player(hook.player()),
                        GameMode.valueOf(hook.newMode().name()),
                        cause,
                        message);
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
        }
    }

    void onFood(FoodChange hook) {
        if (!manager.hasListeners(FoodLevelChangeEvent.class)) {
            return;
        }
        int level = hook.foodLevel();
        FoodEvent event = new FoodEvent(server.objects().player(hook.player()), level, hook);
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
        } else if (event.getFoodLevel() != level) {
            hook.foodLevel(event.getFoodLevel());
        }
    }

    void onRegainHealth(HealthRegain hook) {
        if (!manager.hasListeners(EntityRegainHealthEvent.class)) {
            return;
        }
        double amount = hook.amount();
        EntityRegainHealthEvent event =
                new EntityRegainHealthEvent(
                        server.objects().entity(hook.entity()),
                        amount,
                        EntityRegainHealthEvent.RegainReason.valueOf(hook.cause().name()),
                        hook.fast());
        manager.callEvent(event);
        if (event.isCancelled()) {
            hook.cancelled(true);
        } else if (event.getAmount() != amount) {
            hook.amount(event.getAmount());
        }
    }

    /**
     * {@code FoodLevelChangeEvent} whose eaten stack is copied on the first {@code getItem} only:
     * the platform reads the game's stack when asked (ADR-043 section 10). The event name and the
     * handler list stay those of the API class. A {@code getItem} first called after the handlers
     * returned answers the stack as it is by then.
     */
    private final class FoodEvent extends FoodLevelChangeEvent {

        private final FoodChange hook;
        private ItemStack item;
        private boolean read;

        FoodEvent(HumanEntity entity, int level, FoodChange hook) {
            super(entity, level, null);
            this.hook = hook;
        }

        @Override
        public ItemStack getItem() {
            if (!read) {
                item = hook.item().map(server.items()::stack).orElse(null);
                read = true;
            }
            return item;
        }

        @Override
        public String getEventName() {
            return "FoodLevelChangeEvent";
        }
    }
}
