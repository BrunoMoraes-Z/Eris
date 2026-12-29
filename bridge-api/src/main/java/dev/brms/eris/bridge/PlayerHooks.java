// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * The player lifecycle hook points the platform fires. All fire on the main thread except {@link
 * #preLogin()} and {@link #tabComplete()}, which fire on a platform thread that may block (see
 * {@link PlayerPreLogin} and {@link PlayerTabComplete}).
 */
public interface PlayerHooks {

    @AnyThread
    HookPoint<PlayerJoin> join();

    @AnyThread
    HookPoint<PlayerQuit> quit();

    @AnyThread
    HookPoint<PlayerChat> chat();

    /** After a player arrived in another world. */
    @AnyThread
    HookPoint<PlayerChangedWorld> changedWorld();

    /** Before a player respawns; the respawn point may be changed. */
    @AnyThread
    HookPoint<PlayerRespawn> respawn();

    /**
     * After authentication, before the game's ban, whitelist and limit checks. <b>Not</b> the main
     * thread: handlers run on a platform login thread and may block; they must not touch game
     * state. With {@link #tabComplete()}, an exception to {@link HookPoint#subscribe}'s thread
     * rule.
     */
    @AnyThread
    HookPoint<PlayerPreLogin> preLogin();

    /** Before the player is placed in the world; may refuse or allow the login. */
    @AnyThread
    HookPoint<PlayerLogin> login();

    /** A real player is about to be placed in the world; the place may be changed (ADR-067). */
    @AnyThread
    default HookPoint<PlayerSpawnLocation> spawnLocation() {
        return HookPoint.none();
    }

    /** Before the game disconnects a player in the world; may cancel the kick. */
    @AnyThread
    HookPoint<PlayerKick> kick();

    /**
     * A player's movement packet crossed {@link MoveThreshold}; may be cancelled or redirected
     * (ADR-030). Main thread.
     */
    @AnyThread
    HookPoint<PlayerMove> move();

    /** A real player is about to fill or empty a bucket (ADR-039). */
    @AnyThread
    default HookPoint<PlayerBucket> bucket() {
        return HookPoint.none();
    }

    /** A player typed a command, before it runs (ADR-039). */
    @AnyThread
    default HookPoint<PlayerCommand> command() {
        return HookPoint.none();
    }

    /** A real player's game mode is about to change (ADR-043). */
    @AnyThread
    default HookPoint<GameModeChange> gameModeChange() {
        return HookPoint.none();
    }

    /** A real player's food level is about to change (ADR-043). */
    @AnyThread
    default HookPoint<FoodChange> foodChange() {
        return HookPoint.none();
    }

    /** A real player is about to finish using up an item (ADR-043). */
    @AnyThread
    default HookPoint<ItemConsume> consume() {
        return HookPoint.none();
    }

    /** A real player tries to sleep in a bed (ADR-043). */
    @AnyThread
    default HookPoint<BedEnter> bedEnter() {
        return HookPoint.none();
    }

    /** A real, sleeping player is about to leave the bed (ADR-043). */
    @AnyThread
    default HookPoint<BedLeave> bedLeave() {
        return HookPoint.none();
    }

    /** A step of a real player's fishing (ADR-043). */
    @AnyThread
    default HookPoint<PlayerFish> fish() {
        return HookPoint.none();
    }

    /** A real player is about to take the book from a lectern (ADR-062). */
    @AnyThread
    default HookPoint<LecternTake> lecternTake() {
        return HookPoint.none();
    }

    /** An egg a real player threw hit something (ADR-062). */
    @AnyThread
    default HookPoint<EggThrow> eggThrow() {
        return HookPoint.none();
    }

    /** A player in the world is about to get another client language. */
    @AnyThread
    default HookPoint<PlayerLocaleChange> localeChange() {
        return HookPoint.none();
    }

    /**
     * A player's client asked for completions. <b>Not</b> the main thread: handlers run on a
     * platform thread of their own (see {@link PlayerTabComplete}).
     */
    @AnyThread
    default HookPoint<PlayerTabComplete> tabComplete() {
        return HookPoint.none();
    }

    /** Completions are about to be sent to a player (ADR-070). */
    @AnyThread
    default HookPoint<Suggestions> suggestions() {
        return HookPoint.none();
    }

    /** A player has respawned (ADR-071). */
    @AnyThread
    default HookPoint<PlayerRespawned> respawned() {
        return HookPoint.none();
    }

    /** An entity is about to be shown (ADR-071). Hot. */
    @AnyThread
    default HookPoint<PlayerTrack> track() {
        return HookPoint.none();
    }

    /** An entity is no longer shown (ADR-071). */
    @AnyThread
    default HookPoint<PlayerUntrack> untrack() {
        return HookPoint.none();
    }

    /** A respawn point is about to change (ADR-071). */
    @AnyThread
    default HookPoint<SpawnPointSet> spawnPoint() {
        return HookPoint.none();
    }

    /** A player is about to attack (ADR-071). */
    @AnyThread
    default HookPoint<PlayerAttack> attack() {
        return HookPoint.none();
    }

    /** A player stopped using an item (ADR-071). */
    @AnyThread
    default HookPoint<StopUsing> stopUsing() {
        return HookPoint.none();
    }

    /** Sleeping failed (ADR-071). */
    @AnyThread
    default HookPoint<BedFail> bedFail() {
        return HookPoint.none();
    }

    /** A sleeper is about to count (ADR-071). Every tick. */
    @AnyThread
    default HookPoint<DeepSleep> deepSleep() {
        return HookPoint.none();
    }

    /** The watched entity changes (ADR-071). */
    @AnyThread
    default HookPoint<Spectate> spectate() {
        return HookPoint.none();
    }

    /** The attack cooldown is about to reset (ADR-071). */
    @AnyThread
    default HookPoint<AttackCooldownReset> attackCooldown() {
        return HookPoint.none();
    }

    /** A connection closed (ADR-071). */
    @AnyThread
    default HookPoint<ConnectionClosed> disconnected() {
        return HookPoint.none();
    }

    /** A recipe is about to be unlocked (ADR-071). */
    @AnyThread
    default HookPoint<RecipeDiscover> recipeDiscover() {
        return HookPoint.none();
    }

    /** An inventory slot changed (ADR-071). */
    @AnyThread
    default HookPoint<SlotChange> slotChange() {
        return HookPoint.none();
    }

    /** A player tires (ADR-071). Every tick. */
    @AnyThread
    default HookPoint<Exhaustion> exhaustion() {
        return HookPoint.none();
    }

    /** A statistic goes up (ADR-071). Every tick. */
    @AnyThread
    default HookPoint<StatisticIncrement> statistic() {
        return HookPoint.none();
    }

    /** A chat message is decorated (ADR-071). */
    @AnyThread
    default HookPoint<ChatDecorate> chatDecorate() {
        return HookPoint.none();
    }

    /** A client is about to be told its commands (ADR-069). */
    @AnyThread
    default HookPoint<PlayerCommandList> commandList() {
        return HookPoint.none();
    }

    /** A recipe book click (ADR-069). */
    @AnyThread
    default HookPoint<RecipeBookClick> recipeClick() {
        return HookPoint.none();
    }

    /** A criterion or advancement (ADR-069). */
    @AnyThread
    default HookPoint<AdvancementGrant> advancement() {
        return HookPoint.none();
    }

    /** What a client does (ADR-071). Default: hooks that never fire. */
    @AnyThread
    default PlayerInputHooks input() {
        return PlayerInputHooks.none();
    }

    /** What a player does with items (ADR-071). Default: hooks that never fire. */
    @AnyThread
    default ItemUseHooks items() {
        return ItemUseHooks.none();
    }

    /** Experience (ADR-071). Default: hooks that never fire. */
    @AnyThread
    default ExperienceHooks experience() {
        return ExperienceHooks.none();
    }
}
