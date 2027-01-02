// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedExperienceOrb;

/**
 * An experience orb, which the experience events demand by type (ADR-071 W1). Its value and count
 * come from its bridge view. what the interface adds is not implemented.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisExperienceOrb extends UnsupportedExperienceOrb {

    private final ErisServer server;

    public ErisExperienceOrb(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
        this.server = server;
    }

    private dev.brms.eris.bridge.ExperienceOrbBridge view() {
        return entityBridge().experienceOrb().orElse(null);
    }

    private void write(
            String member,
            java.util.function.Consumer<dev.brms.eris.bridge.ExperienceOrbBridge> change) {
        dev.brms.eris.bridge.ExperienceOrbBridge view = view();
        if (view == null) {
            server.objects().ignoreWrite("ExperienceOrb#" + member);
            return;
        }
        AsyncGuard.run(server, "ExperienceOrb#" + member, () -> change.accept(view));
    }

    @Override
    public int getExperience() {
        return view() == null ? 0 : view().value();
    }

    @Override
    public void setExperience(int value) {
        write("setExperience", view -> view.setValue(value));
    }

    @Override
    public int getCount() {
        return view() == null ? 1 : view().count();
    }

    @Override
    public void setCount(int count) {
        write("setCount", view -> view.setCount(count));
    }

    /** Where an orb came from is kept by Paper alone. */
    @Override
    public org.bukkit.entity.ExperienceOrb.SpawnReason getSpawnReason() {
        return org.bukkit.entity.ExperienceOrb.SpawnReason.UNKNOWN;
    }

    @Override
    public java.util.UUID getTriggerEntityId() {
        return null;
    }

    @Override
    public java.util.UUID getSourceEntityId() {
        return null;
    }
}
