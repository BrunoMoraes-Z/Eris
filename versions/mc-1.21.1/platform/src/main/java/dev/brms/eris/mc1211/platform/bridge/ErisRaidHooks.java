// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.RaidFinish;
import dev.brms.eris.bridge.RaidHooks;
import dev.brms.eris.bridge.RaidStop;
import dev.brms.eris.bridge.RaidTrigger;
import dev.brms.eris.bridge.RaidWave;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.RaidMixinSupport;
import dev.brms.eris.mc1211.platform.mixin.RaidAccess;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.raid.Raid;
import net.minecraft.world.entity.raid.Raider;
import net.neoforged.neoforge.common.util.FakePlayer;

/** Raid hooks (ADR-070 track R), fired by the raid Mixins. All on the server thread. */
final class ErisRaidHooks implements RaidHooks, RaidMixinSupport.Handler {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<RaidTrigger> trigger;
    private final SimpleHookPoint<RaidWave> wave;
    private final SimpleHookPoint<RaidFinish> finish;
    private final SimpleHookPoint<RaidStop> stop;
    private final ActivatingHookPoint<RaidTrigger> triggerActive;
    private final ActivatingHookPoint<RaidWave> waveActive;
    private final ActivatingHookPoint<RaidFinish> finishActive;
    private final ActivatingHookPoint<RaidStop> stopActive;
    // Server thread: a handler that starts a raid from the trigger is not asked again.
    private boolean asking;
    private boolean failed;
    // Guarded by this.
    private boolean closed;

    ErisRaidHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.trigger = new SimpleHookPoint<>("raid.trigger", logger);
        this.wave = new SimpleHookPoint<>("raid.wave", logger);
        this.finish = new SimpleHookPoint<>("raid.finish", logger);
        this.stop = new SimpleHookPoint<>("raid.stop", logger);
        this.triggerActive = new ActivatingHookPoint<>(trigger, this::sync);
        this.waveActive = new ActivatingHookPoint<>(wave, this::sync);
        this.finishActive = new ActivatingHookPoint<>(finish, this::sync);
        this.stopActive = new ActivatingHookPoint<>(stop, this::sync);
    }

    @Override
    public HookPoint<RaidTrigger> trigger() {
        return triggerActive;
    }

    @Override
    public HookPoint<RaidWave> wave() {
        return waveActive;
    }

    @Override
    public HookPoint<RaidFinish> finish() {
        return finishActive;
    }

    @Override
    public HookPoint<RaidStop> stop() {
        return stopActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        boolean any =
                trigger.hasSubscribers()
                        || wave.hasSubscribers()
                        || finish.hasSubscribers()
                        || stop.hasSubscribers();
        RaidMixinSupport.set(any ? this : null);
    }

    synchronized void close() {
        closed = true;
        RaidMixinSupport.clear(this);
    }

    /** The level of a raid, when its events may be raised from this thread. */
    private static ServerLevel level(Raid raid) {
        return raid.getLevel() instanceof ServerLevel level && level.getServer().isSameThread()
                ? level
                : null;
    }

    @Override
    public boolean trigger(Raid raid, ServerPlayer player) {
        try {
            if (!trigger.hasSubscribers() || asking || level(raid) == null) {
                return true;
            }
            RaidTrigger event = new RaidTrigger(new McRaid(bridge, raid), bridge.wrap(player));
            asking = true;
            try {
                trigger.fire(event);
            } finally {
                asking = false;
            }
            return !event.cancelled();
        } catch (Throwable t) {
            failed("trigger", t);
            return true;
        }
    }

    @Override
    public void wave(Raid raid) {
        try {
            if (!wave.hasSubscribers() || level(raid) == null) {
                return;
            }
            // Nobody else is alive when a wave spawns; the wave number is what the game gave them.
            int number = raid.getGroupsSpawned();
            List<EntityBridge> raiders = new ArrayList<>();
            for (Raider raider : McRaid.ordered(raid.getAllRaiders())) {
                if (raider.getWave() == number) {
                    raiders.add(bridge.entity(raider));
                }
            }
            Raider leader = raid.getLeader(number);
            wave.fire(
                    new RaidWave(
                            new McRaid(bridge, raid),
                            Optional.ofNullable(leader).map(bridge::entity),
                            raiders));
        } catch (Throwable t) {
            failed("wave", t);
        }
    }

    @Override
    public void finish(Raid raid) {
        try {
            ServerLevel level = finish.hasSubscribers() ? level(raid) : null;
            if (level == null) {
                return;
            }
            List<PlayerBridge> winners = new ArrayList<>();
            if (raid.isVictory()) {
                for (UUID hero : ((RaidAccess) raid).eris$heroes()) {
                    if (level.getEntity(hero) instanceof ServerPlayer player
                            && !(player instanceof FakePlayer)
                            && !player.isSpectator()) {
                        winners.add(bridge.wrap(player));
                    }
                }
            }
            finish.fire(new RaidFinish(new McRaid(bridge, raid), winners));
        } catch (Throwable t) {
            failed("finish", t);
        }
    }

    @Override
    public void stop(Raid raid) {
        try {
            ServerLevel level = stop.hasSubscribers() ? level(raid) : null;
            if (level != null) {
                stop.fire(new RaidStop(new McRaid(bridge, raid), reason(level, raid)));
            }
        } catch (Throwable t) {
            failed("stop", t);
        }
    }

    /**
     * Why {@code Raid#tick} is about to stop this raid, read from its state: the order of the calls
     * is the game's to change. The states overlap, so the order here matters: a finished raid stops
     * after its celebration whatever the difficulty, and a raid lost in this very tick can still
     * time out.
     */
    private static RaidStop.Reason reason(ServerLevel level, Raid raid) {
        RaidAccess access = (RaidAccess) raid;
        if (raid.isOver() && access.eris$celebrationTicks() >= 600) {
            return RaidStop.Reason.FINISHED;
        }
        if (level.getDifficulty() == Difficulty.PEACEFUL) {
            return RaidStop.Reason.PEACE;
        }
        if (access.eris$ticksActive() >= 48000L) {
            return RaidStop.Reason.TIMEOUT;
        }
        if (raid.getGroupsSpawned() == 0 && !level.isVillage(raid.getCenter())) {
            return RaidStop.Reason.NOT_IN_VILLAGE;
        }
        return RaidStop.Reason.UNSPAWNABLE;
    }

    private void failed(String what, Throwable t) {
        if (!failed) {
            failed = true;
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris raid " + what + " hook failed and was skipped (the game goes on): " + t);
        }
    }
}
