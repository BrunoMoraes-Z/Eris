// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BossBarBridge;
import dev.brms.eris.bridge.EnderDragonBridge;
import dev.brms.eris.mc1211.platform.mixin.EndDragonFightAccess;
import java.util.List;
import java.util.Optional;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhase;
import net.minecraft.world.level.dimension.end.EndDragonFight;

/** The ender dragon members of an entity (ADR-071 "Mob data"), resolved on every call. */
final class McEnderDragon implements EnderDragonBridge {

    /**
     * The names of Bukkit's {@code EnderDragon.Phase} in the order of the game's phase ids, which
     * is how {@code CraftEnderDragon} matches them. A phase a mod added has an id past the end.
     */
    private static final List<String> PHASES =
            List.of(
                    "CIRCLING",
                    "STRAFING",
                    "FLY_TO_PORTAL",
                    "LAND_ON_PORTAL",
                    "LEAVE_PORTAL",
                    "BREATH_ATTACK",
                    "SEARCH_FOR_BREATH_ATTACK_TARGET",
                    "ROAR_BEFORE_ATTACK",
                    "CHARGE_PLAYER",
                    "DYING",
                    "HOVER");

    private final McEntity entity;

    McEnderDragon(McEntity entity) {
        this.entity = entity;
    }

    private EnderDragon read() {
        return entity.handle() instanceof EnderDragon dragon ? dragon : null;
    }

    @Override
    public Optional<String> phase() {
        EnderDragon dragon = read();
        if (dragon == null) {
            return Optional.empty();
        }
        // The synced value: the phase manager's own fields are the server thread's.
        int id = dragon.getEntityData().get(EnderDragon.DATA_PHASE);
        return id >= 0 && id < PHASES.size() ? Optional.of(PHASES.get(id)) : Optional.empty();
    }

    @Override
    public void setPhase(String phase) {
        entity.bridge.requireMainThread("dragon phase");
        int id = PHASES.indexOf(phase);
        if (id >= 0 && entity.writable() instanceof EnderDragon dragon) {
            dragon.getPhaseManager().setPhase(EnderDragonPhase.getById(id));
        }
    }

    @Override
    public int deathTicks() {
        EnderDragon dragon = read();
        return dragon == null ? 0 : dragon.dragonDeathTime;
    }

    @Override
    public Optional<BossBarBridge> bossBar() {
        EnderDragon dragon = read();
        EndDragonFight fight = dragon == null ? null : dragon.getDragonFight();
        return fight == null
                ? Optional.empty()
                : Optional.of(
                        new McBossBar(
                                entity.bridge, ((EndDragonFightAccess) fight).eris$bossEvent()));
    }
}
