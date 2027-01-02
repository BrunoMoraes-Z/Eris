// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedEnderDragon;

/**
 * The ender dragon. Its reads answer, neutrally where the bridge carries nothing; writes without a
 * contract are not implemented (ADR-071 W2).
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisEnderDragon extends UnsupportedEnderDragon {

    private final ErisServer server;

    public ErisEnderDragon(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
        this.server = server;
    }

    private dev.brms.eris.bridge.EnderDragonBridge view() {
        return ((dev.brms.eris.bridge.LivingEntityBridge) entityBridge())
                .enderDragon()
                .orElse(null);
    }

    @Override
    public org.bukkit.entity.EnderDragon.Phase getPhase() {
        String name = view() == null ? null : view().phase().orElse(null);
        for (var phase : org.bukkit.entity.EnderDragon.Phase.values()) {
            if (phase.name().equals(name)) {
                return phase;
            }
        }
        return org.bukkit.entity.EnderDragon.Phase.HOVER;
    }

    @Override
    public void setPhase(org.bukkit.entity.EnderDragon.Phase phase) {
        dev.brms.eris.bridge.EnderDragonBridge view = view();
        if (view == null) {
            server.objects().ignoreWrite("EnderDragon#setPhase");
            return;
        }
        String name = phase.name();
        AsyncGuard.run(server, "EnderDragon#setPhase", () -> view.setPhase(name));
    }

    @Override
    public int getDeathAnimationTicks() {
        return view() == null ? 0 : view().deathTicks();
    }

    /** Null for a dragon without a fight, as Paper. */
    @Override
    public org.bukkit.boss.BossBar getBossBar() {
        return view() == null
                ? null
                : view().bossBar().map(bar -> new ErisBossBar(server, bar)).orElse(null);
    }

    /** The parts are hidden from the bridge: none. */
    @Override
    public java.util.Set<org.bukkit.entity.ComplexEntityPart> getParts() {
        return java.util.Set.of();
    }

    /** No contract covers the battle: as for a dragon without one. */
    @Override
    public org.bukkit.boss.DragonBattle getDragonBattle() {
        return null;
    }
}
