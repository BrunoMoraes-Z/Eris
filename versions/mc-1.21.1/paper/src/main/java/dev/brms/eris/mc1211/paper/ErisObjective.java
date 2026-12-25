// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static com.google.common.base.Preconditions.checkArgument;

import dev.brms.eris.bridge.ObjectiveBridge;
import dev.brms.eris.bridge.ScoreCriterion;
import dev.brms.eris.bridge.ScoreboardBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedObjective;
import io.papermc.paper.scoreboard.numbers.NumberFormat;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Entity;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.RenderType;
import org.bukkit.scoreboard.Score;
import org.bukkit.scoreboard.Scoreboard;

/**
 * Paper's {@code CraftObjective}: every call but {@link #getScoreboard} needs a registered
 * objective. Unlike Paper, which looks the name up, a handle of a removed objective stays dead when
 * the name is used again (ADR-058).
 */
@SuppressWarnings("deprecation") // the old calls plugins still make
final class ErisObjective extends UnsupportedObjective {

    private static final int MAX_ENTRY = 32767;

    private final ErisScoreboard scoreboard;
    private final ObjectiveBridge objective;

    ErisObjective(ErisScoreboard scoreboard, ObjectiveBridge objective) {
        this.scoreboard = scoreboard;
        this.objective = objective;
    }

    static ScoreboardBridge.Slot slot(DisplaySlot slot) {
        return ScoreboardBridge.Slot.valueOf(slot.name());
    }

    /** The bridge objective, checked to be registered. */
    ObjectiveBridge live() {
        if (!objective.registered()) {
            throw new IllegalStateException(ScoreboardSupport.UNREGISTERED);
        }
        return objective;
    }

    ErisScoreboard scoreboard() {
        return scoreboard;
    }

    private void write(String method, Runnable action) {
        live();
        ScoreboardSupport.write(scoreboard.server(), method, objective::registered, action);
    }

    @Override
    public String getName() {
        return live().name();
    }

    @Override
    public Component displayName() {
        return ScoreboardSupport.component(live().displayNameJson());
    }

    @Override
    public void displayName(Component displayName) {
        String json = ScoreboardSupport.json(displayName);
        write("Objective#displayName", () -> objective.setDisplayNameJson(json));
    }

    @Override
    public String getDisplayName() {
        return ScoreboardSupport.legacy(live().displayNameJson());
    }

    @Override
    public void setDisplayName(String displayName) {
        checkArgument(displayName != null, "Display name cannot be null");
        String json = ScoreboardSupport.fromLegacy(displayName);
        write("Objective#setDisplayName", () -> objective.setDisplayNameJson(json));
    }

    @Override
    public String getCriteria() {
        return live().criterion().name();
    }

    @Override
    public Criteria getTrackedCriteria() {
        return scoreboard.server().criteriaOf(live().criterion());
    }

    @Override
    public boolean isModifiable() {
        return !live().criterion().readOnly();
    }

    @Override
    public Scoreboard getScoreboard() {
        return scoreboard;
    }

    @Override
    public void unregister() {
        write("Objective#unregister", objective::unregister);
    }

    @Override
    public void setDisplaySlot(DisplaySlot slot) {
        ScoreboardBridge.Slot target = slot == null ? null : slot(slot);
        write(
                "Objective#setDisplaySlot",
                () -> {
                    ScoreboardBridge board = scoreboard.handle();
                    // Paper empties every slot of the objective first.
                    for (ScoreboardBridge.Slot other : ScoreboardBridge.Slot.values()) {
                        if (board.displayed(other).filter(objective::equals).isPresent()) {
                            board.display(other, Optional.empty());
                        }
                    }
                    if (target != null) {
                        board.display(target, Optional.of(objective));
                    }
                });
    }

    @Override
    public DisplaySlot getDisplaySlot() {
        live();
        for (ScoreboardBridge.Slot slot : ScoreboardBridge.Slot.values()) {
            if (scoreboard.handle().displayed(slot).filter(objective::equals).isPresent()) {
                return DisplaySlot.valueOf(slot.name());
            }
        }
        return null;
    }

    @Override
    public void setRenderType(RenderType renderType) {
        checkArgument(renderType != null, "RenderType cannot be null");
        ScoreCriterion.Render render = ScoreCriterion.Render.valueOf(renderType.name());
        write("Objective#setRenderType", () -> objective.setRender(render));
    }

    @Override
    public RenderType getRenderType() {
        return RenderType.valueOf(live().render().name());
    }

    @Override
    public Score getScore(String entry) {
        checkArgument(entry != null, "Entry cannot be null");
        checkArgument(
                entry.length() <= MAX_ENTRY,
                "Score '" + entry + "' is longer than the limit of 32767 characters");
        live();
        return new ErisScore(this, entry, Optional.empty());
    }

    @Override
    public Score getScore(OfflinePlayer player) {
        live();
        checkArgument(player != null, "OfflinePlayer cannot be null");
        return new ErisScore(
                this,
                ScoreboardSupport.entry(player),
                ScoreboardSupport.entity(scoreboard.server(), player));
    }

    @Override
    public Score getScoreFor(Entity entity) {
        checkArgument(entity != null, "Entity cannot be null");
        live();
        return new ErisScore(
                this,
                ScoreboardSupport.entry(entity),
                ScoreboardSupport.entity(scoreboard.server(), entity));
    }

    @Override
    public boolean willAutoUpdateDisplay() {
        return live().autoUpdateDisplay();
    }

    @Override
    public void setAutoUpdateDisplay(boolean autoUpdateDisplay) {
        write(
                "Objective#setAutoUpdateDisplay",
                () -> objective.setAutoUpdateDisplay(autoUpdateDisplay));
    }

    @Override
    public NumberFormat numberFormat() {
        return ScoreboardSupport.fromBridge(live().numberFormat());
    }

    @Override
    public void numberFormat(NumberFormat format) {
        live();
        var value = ScoreboardSupport.toBridge(format);
        write("Objective#numberFormat", () -> objective.setNumberFormat(value));
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ErisObjective that && that.objective.equals(objective);
    }

    @Override
    public int hashCode() {
        return objective.hashCode();
    }
}
