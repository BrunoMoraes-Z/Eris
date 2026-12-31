// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import dev.brms.eris.mc1211.platform.mixin.DefaultDispenseItemBehaviorAccess;
import net.minecraft.core.Direction;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DefaultDispenseItemBehavior;
import net.minecraft.core.dispenser.DispenseItemBehavior;
import net.minecraft.core.dispenser.ProjectileDispenseBehavior;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.phys.Vec3;

/**
 * Entry of the dispenser Mixins into the bridge (ADR-027 sections 5 and 6). The handler is null
 * until a plugin runtime opens, so a server without plugins pays one volatile read per dispense and
 * per dispensed projectile and the Mixins call the original unchanged. While a handler is
 * installed, a dispensed projectile is recorded in {@link DispenserSources}; the event itself is
 * posted only when {@link Handler#fire} finds a subscriber. The handler never throws: it fails open
 * (the dispense goes on as if nobody listened).
 */
public final class DispenserMixinSupport {

    /** What the Mixins call; implemented by the bridge's block hooks. */
    public interface Handler {
        /**
         * Posts {@code BlockDispenseEvent} for the stack about to be dispensed, or returns null
         * when nobody listens (no allocation then) or the call is off the server thread.
         */
        Verdict fire(BlockSource source, ItemStack stack);

        /** Records the dispenser of a projectile about to join the world. */
        void projectileSource(BlockSource source, net.minecraft.world.entity.Entity projectile);
    }

    /**
     * What the plugins decided.
     *
     * @param cancelled the behaviour must not run
     * @param item the edited stack when the plugin changed the item, else null
     * @param velocity the edited velocity when the plugin changed it, else null
     */
    public record Verdict(boolean cancelled, ItemStack item, Vec3 velocity) {}

    private static volatile Handler handler;

    private DispenserMixinSupport() {}

    /** The current handler, or null when no plugin runtime is open. */
    public static Handler handler() {
        return handler;
    }

    /** Installs or clears the handler. */
    public static void handler(Handler value) {
        handler = value;
    }

    /** Clears the handler only if it is still {@code expected} (a closing bridge's own). */
    public static synchronized void clear(Handler expected) {
        if (handler == expected) {
            handler = null;
        }
    }

    /** Holder so the sentinel is built on first use, after the item registry exists. */
    private static final class Sentinel {
        static final ItemStack RUN_SCOPED = new ItemStack(net.minecraft.world.item.Items.AIR);
    }

    /**
     * The answer of {@link #dispense} that means "run the original behaviour now, with the scope
     * entered; the caller leaves it with {@link #exitScope()} afterwards". Compare by identity.
     */
    public static ItemStack runScoped() {
        return Sentinel.RUN_SCOPED;
    }

    /** Leaves the scope entered by a {@link #runScoped()} answer. */
    public static void exitScope() {
        DispenseScope.exit();
    }

    /**
     * The decision for a wrapped {@code DispenseItemBehavior#dispense} of a dispenser or dropper:
     * posts the event, then skips or redirects the behaviour as ADR-027 section 6 says. It does not
     * take the {@code Operation} (that would make it escape: this method is never inlined), so it
     * answers with the stack to return, {@code null} when the caller must run the original as it
     * is, or {@link #runScoped()} when the caller must run it inside the entered scope.
     */
    public static ItemStack dispense(
            Handler handler, DispenseItemBehavior behavior, BlockSource source, ItemStack stack) {
        if (DispenseScope.active()) {
            return null;
        }
        // A dressing behaviour with someone to dress raises BlockDispenseArmorEvent instead, which
        // listeners of BlockDispenseEvent receive too (ADR-071 I5): one dispense, one event.
        if (behavior instanceof DressingBehaviour dressing
                && MachineMixinSupport.armorAsks()
                && dressing.eris$dresses(source, stack)) {
            return null;
        }
        Verdict verdict = handler.fire(source, stack);
        if (verdict == null) {
            return null;
        }
        if (verdict.cancelled()) {
            // Paper's cancelled execute still goes through playSound and playAnimation of the
            // behaviour, so a cancelled dispense keeps the click and the particles.
            playCancelled(behavior, source);
            return stack;
        }
        ItemStack edited = verdict.item();
        // Paper's item-entity family (DefaultDispenseItemBehavior#spawnItem) decides by exact
        // class, the helper and projectile families by identity (ADR-027 section 6).
        boolean plainDrop = behavior.getClass() == DefaultDispenseItemBehavior.class;
        if (edited != null && edited.getItem() != stack.getItem()) {
            DispenseItemBehavior other = DispenserBlock.DISPENSER_REGISTRY.get(edited.getItem());
            boolean own =
                    plainDrop
                            ? other.getClass() == DefaultDispenseItemBehavior.class
                            : other == behavior;
            if (other != DispenseItemBehavior.NOOP && !own) {
                DispenseScope.enterRedispatch();
                try {
                    other.dispense(source, edited);
                } finally {
                    DispenseScope.exitRedispatch();
                }
                return stack;
            }
        }
        if (edited != null && plainDrop) {
            // Paper's spawnItem: the original loses one and the entity carries the event's item.
            stack.shrink(1);
            Direction facing = source.state().getValue(DispenserBlock.FACING);
            DefaultDispenseItemBehavior.spawnItem(
                    source.level(), edited, 6, facing, DispenserBlock.getDispensePosition(source));
            playCancelled(behavior, source);
            return stack;
        }
        if (edited != null && !(behavior instanceof ProjectileDispenseBehavior)) {
            // The helper family ignores edits of the same item type.
            edited = null;
        }
        boolean projectile = behavior instanceof ProjectileDispenseBehavior;
        DispenseScope.enter(projectile ? edited : null, projectile ? verdict.velocity() : null);
        return runScoped();
    }

    private static void playCancelled(DispenseItemBehavior behavior, BlockSource source) {
        Direction facing = source.state().getValue(DispenserBlock.FACING);
        if (behavior instanceof DefaultDispenseItemBehavior) {
            DefaultDispenseItemBehaviorAccess access = (DefaultDispenseItemBehaviorAccess) behavior;
            access.eris$playSound(source);
            access.eris$playAnimation(source, facing);
        } else {
            source.level().levelEvent(1000, source.pos(), 0);
            source.level().levelEvent(2000, source.pos(), facing.get3DDataValue());
        }
    }
}
