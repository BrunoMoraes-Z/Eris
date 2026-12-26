// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static com.google.common.base.Preconditions.checkArgument;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.ObjectiveBridge;
import dev.brms.eris.bridge.ScoreOwner;
import dev.brms.eris.bridge.ScoreState;
import dev.brms.eris.mc1211.paper.generated.UnsupportedScore;
import io.papermc.paper.scoreboard.numbers.NumberFormat;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import org.bukkit.OfflinePlayer;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;

/** Paper's {@code CraftScore}: a view of one entry of one objective, which creates nothing. */
@SuppressWarnings("deprecation") // the old calls plugins still make
final class ErisScore extends UnsupportedScore {

    private final ErisObjective objective;
    private final ScoreOwner owner;

    ErisScore(ErisObjective objective, String entry, Optional<EntityBridge> entity) {
        this.objective = objective;
        this.owner = new ScoreOwner(entry, entity);
    }

    private Optional<ScoreState> state() {
        return objective.live().score(owner.entry());
    }

    private void write(String method, java.util.function.Consumer<ObjectiveBridge> action) {
        ObjectiveBridge target = objective.live();
        ScoreboardSupport.write(
                objective.scoreboard().server(),
                method,
                target::registered,
                () -> action.accept(target));
    }

    @Override
    public OfflinePlayer getPlayer() {
        return objective.scoreboard().server().getOfflinePlayer(owner.entry());
    }

    @Override
    public String getEntry() {
        return owner.entry();
    }

    @Override
    public Objective getObjective() {
        return objective;
    }

    @Override
    public Scoreboard getScoreboard() {
        return objective.getScoreboard();
    }

    @Override
    public int getScore() {
        return state().map(ScoreState::value).orElse(0);
    }

    @Override
    public void setScore(int score) {
        if (objective.live().criterion().readOnly()) {
            throw new IllegalStateException("Cannot modify read-only score");
        }
        write("Score#setScore", target -> target.setScore(owner, score));
    }

    @Override
    public boolean isScoreSet() {
        return state().isPresent();
    }

    @Override
    public void resetScore() {
        write("Score#resetScore", target -> target.resetScore(owner.entry()));
    }

    private boolean isTrigger() {
        return objective.getTrackedCriteria().getName().equals("trigger");
    }

    @Override
    public boolean isTriggerable() {
        return isTrigger() && state().map(score -> !score.locked()).orElse(false);
    }

    @Override
    public void setTriggerable(boolean triggerable) {
        checkArgument(isTrigger(), "the criteria isn't 'trigger'");
        write("Score#setTriggerable", target -> target.setScoreLocked(owner, !triggerable));
    }

    @Override
    public Component customName() {
        return state().flatMap(ScoreState::displayJson)
                .map(ScoreboardSupport::component)
                .orElse(null);
    }

    @Override
    public void customName(Component customName) {
        Optional<String> json = Optional.ofNullable(customName).map(ScoreboardSupport::json);
        write("Score#customName", target -> target.setScoreDisplay(owner, json));
    }

    @Override
    public NumberFormat numberFormat() {
        return ScoreboardSupport.fromBridge(state().flatMap(ScoreState::format));
    }

    @Override
    public void numberFormat(NumberFormat format) {
        objective.live();
        var value = ScoreboardSupport.toBridge(format);
        write("Score#numberFormat", target -> target.setScoreFormat(owner, value));
    }
}
