// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.world;

import java.util.function.Supplier;
import net.minecraft.world.level.GameRules;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The game rules of a plugin world: its own, except {@code keepInventory}, which is always the
 * server's (ADR-068 section 5). The game reads the rule in the world of the death and again in the
 * world of the respawn; two values would destroy items.
 */
final class SharedKeepInventoryRules extends GameRules {

    private static final Logger LOGGER = LoggerFactory.getLogger("eris");

    private final String world;
    private final Supplier<GameRules> server;
    private boolean mirrored;
    private boolean warned;

    SharedKeepInventoryRules(String world, GameRules initial, Supplier<GameRules> server) {
        super();
        this.world = world;
        // While the field is still null, the rules are copied as they are.
        assignFrom(initial, null);
        BooleanValue own = super.getRule(GameRules.RULE_KEEPINVENTORY);
        this.mirrored = server.get().getBoolean(GameRules.RULE_KEEPINVENTORY);
        own.set(mirrored, null);
        this.server = server;
    }

    @Override
    public <T extends GameRules.Value<T>> T getRule(GameRules.Key<T> key) {
        T value = super.getRule(key);
        if (server != null && GameRules.RULE_KEEPINVENTORY.equals(key)) {
            BooleanValue own = (BooleanValue) value;
            if (own.get() != mirrored && !warned) {
                warned = true;
                LOGGER.warn(
                        "A change of the game rule keepInventory in the world {} is ignored: the"
                                + " rule is the same in every world",
                        world);
            }
            mirrored = server.get().getBoolean(GameRules.RULE_KEEPINVENTORY);
            own.set(mirrored, null);
        }
        return value;
    }

    /** Whether a write was ignored and reported. */
    boolean warned() {
        return warned;
    }
}
