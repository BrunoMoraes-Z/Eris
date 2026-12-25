// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ScoreCriterion;
import dev.brms.eris.mc1211.paper.generated.UnsupportedCriteria;
import org.bukkit.scoreboard.RenderType;

/** Paper's {@code CraftCriteria}: equal by name. */
final class ErisCriteria extends UnsupportedCriteria {

    private final String name;
    private final boolean readOnly;
    private final RenderType render;

    ErisCriteria(ScoreCriterion criterion) {
        this.name = criterion.name();
        this.readOnly = criterion.readOnly();
        this.render = RenderType.valueOf(criterion.defaultRender().name());
    }

    /** A name the game does not know: counts as {@code dummy} but keeps its name. */
    ErisCriteria(String name) {
        this.name = name;
        this.readOnly = false;
        this.render = RenderType.INTEGER;
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public boolean isReadOnly() {
        return readOnly;
    }

    @Override
    public RenderType getDefaultRenderType() {
        return render;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ErisCriteria criteria && criteria.name.equals(name);
    }

    @Override
    public int hashCode() {
        return name.hashCode() ^ ErisCriteria.class.hashCode();
    }

    @Override
    public String toString() {
        return "Criteria[" + name + "]";
    }
}
