// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Gameplay hook points of milestone M4 (interaction, damage, explosions, pistons, signs). All fire
 * on the main thread; each is subscribed in the game only while a plugin listens, so a server
 * without such plugins pays one volatile read per hook. Player-initiated hooks skip fake players
 * and machines until ADR-016's policy API exists (the safe default); world-driven hooks (explosion,
 * piston, damage) fire for every source, mods included.
 */
public interface GameplayHooks {

    /**
     * A player clicked a block or used an item in the air. NeoForge: {@code PlayerInteractEvent}.
     */
    @AnyThread
    HookPoint<PlayerInteract> interact();

    /** A player right-clicked an entity. NeoForge: {@code PlayerInteractEvent.EntityInteract*}. */
    @AnyThread
    HookPoint<EntityInteract> interactEntity();

    /** A living entity takes damage. NeoForge: {@code LivingIncomingDamageEvent}. */
    @AnyThread
    HookPoint<EntityDamage> damage();

    /** An explosion destroys blocks. NeoForge: {@code ExplosionEvent.Detonate}. */
    @AnyThread
    HookPoint<ExplosionBlocks> explosion();

    /** A piston extends or retracts. NeoForge: {@code PistonEvent.Pre}. */
    @AnyThread
    HookPoint<PistonMove> piston();

    /** A player edited a sign. Eris Mixin on the sign update packet handler. */
    @AnyThread
    HookPoint<SignEdit> signEdit();
}
