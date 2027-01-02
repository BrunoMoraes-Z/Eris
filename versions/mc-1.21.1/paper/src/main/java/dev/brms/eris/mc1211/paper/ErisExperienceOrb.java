// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.ExperienceOrbBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedExperienceOrb;
import java.util.Optional;

/**
 * An experience orb (ADR-071 W1), its value and count over {@code ExperienceOrbBridge} (G3). For an
 * orb whose game object is gone both read 0 and writes do nothing.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisExperienceOrb extends UnsupportedExperienceOrb {

    private final ErisServer server;

    public ErisExperienceOrb(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
        this.server = server;
    }

    private Optional<ExperienceOrbBridge> orb() {
        return entityBridge().experienceOrb();
    }

    @Override
    public int getExperience() {
        return orb().map(ExperienceOrbBridge::value).orElse(0);
    }

    @Override
    public void setExperience(int value) {
        AsyncGuard.run(
                server,
                "ExperienceOrb#setExperience",
                () -> orb().ifPresent(orb -> orb.setValue(value)));
    }

    @Override
    public int getCount() {
        return orb().map(ExperienceOrbBridge::count).orElse(0);
    }

    @Override
    public void setCount(int count) {
        AsyncGuard.run(
                server,
                "ExperienceOrb#setCount",
                () -> orb().ifPresent(orb -> orb.setCount(count)));
    }
}
