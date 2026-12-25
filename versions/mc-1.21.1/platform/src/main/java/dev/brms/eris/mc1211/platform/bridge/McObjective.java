// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.ObjectiveBridge;
import dev.brms.eris.bridge.ScoreCriterion;
import dev.brms.eris.bridge.ScoreNumberFormat;
import dev.brms.eris.bridge.ScoreOwner;
import dev.brms.eris.bridge.ScoreState;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.numbers.BlankFormat;
import net.minecraft.network.chat.numbers.FixedFormat;
import net.minecraft.network.chat.numbers.NumberFormat;
import net.minecraft.network.chat.numbers.StyledFormat;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.ReadOnlyScoreInfo;
import net.minecraft.world.scores.Score;
import net.minecraft.world.scores.ScoreAccess;
import net.minecraft.world.scores.ScoreHolder;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;

/** One {@link Objective} of a {@link McScoreboard}. */
final class McObjective implements ObjectiveBridge {

    private final McScoreboard owner;
    private final Objective objective;

    McObjective(McScoreboard owner, Objective objective) {
        this.owner = owner;
        this.objective = objective;
    }

    Scoreboard board() {
        return owner.board();
    }

    /** The game object, for a write: refuses one the scoreboard has dropped. */
    Objective live() {
        if (!registered()) {
            throw new IllegalStateException("Unregistered scoreboard component");
        }
        return objective;
    }

    @Override
    public boolean registered() {
        return McBossBars.read(() -> board().getObjective(objective.getName()), null) == objective;
    }

    @Override
    public String name() {
        return objective.getName();
    }

    @Override
    public ScoreCriterion criterion() {
        return McScoreboards.describe(objective.getCriteria());
    }

    @Override
    public String displayNameJson() {
        return owner.json(objective.getDisplayName());
    }

    @Override
    public void setDisplayNameJson(String componentJson) {
        write("scoreboard objective name").setDisplayName(owner.component(componentJson));
    }

    @Override
    public ScoreCriterion.Render render() {
        return ScoreCriterion.Render.valueOf(objective.getRenderType().name());
    }

    @Override
    public void setRender(ScoreCriterion.Render render) {
        write("scoreboard objective render")
                .setRenderType(ObjectiveCriteria.RenderType.valueOf(render.name()));
    }

    @Override
    public boolean autoUpdateDisplay() {
        return objective.displayAutoUpdate();
    }

    @Override
    public void setAutoUpdateDisplay(boolean autoUpdate) {
        write("scoreboard objective auto update").setDisplayAutoUpdate(autoUpdate);
    }

    @Override
    public Optional<ScoreNumberFormat> numberFormat() {
        return describe(objective.numberFormat());
    }

    @Override
    public void setNumberFormat(Optional<ScoreNumberFormat> format) {
        write("scoreboard number format").setNumberFormat(format(format));
    }

    @Override
    public void unregister() {
        board().removeObjective(write("scoreboard objective removal"));
    }

    @Override
    public Optional<ScoreState> score(String entry) {
        return McBossBars.read(() -> read(entry), Optional.empty());
    }

    private Optional<ScoreState> read(String entry) {
        ReadOnlyScoreInfo info =
                board().getPlayerScoreInfo(ScoreHolder.forNameOnly(entry), objective);
        if (info == null) {
            return Optional.empty();
        }
        Component display = info instanceof Score score ? score.display() : null;
        return Optional.of(
                new ScoreState(
                        info.value(),
                        Optional.ofNullable(display).map(owner::json),
                        describe(info.numberFormat()),
                        info.isLocked()));
    }

    @Override
    public void setScore(ScoreOwner holder, int value) {
        Objective target = write("scoreboard score");
        // Before the access: asking for it creates the score.
        if (target.getCriteria().isReadOnly()) {
            throw new IllegalStateException("Cannot modify read-only score");
        }
        access(holder, target).set(value);
    }

    @Override
    public void setScoreDisplay(ScoreOwner holder, Optional<String> componentJson) {
        access(holder, write("scoreboard score display"))
                .display(componentJson.map(owner::component).orElse(null));
    }

    @Override
    public void setScoreFormat(ScoreOwner holder, Optional<ScoreNumberFormat> format) {
        access(holder, write("scoreboard score format")).numberFormatOverride(format(format));
    }

    @Override
    public void setScoreLocked(ScoreOwner holder, boolean locked) {
        ScoreAccess access = access(holder, write("scoreboard score lock"));
        if (locked) {
            access.lock();
        } else {
            access.unlock();
        }
    }

    @Override
    public void resetScore(String entry) {
        Objective target = write("scoreboard score reset");
        board().resetSinglePlayerScore(ScoreHolder.forNameOnly(entry), target);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof McObjective that && that.objective == objective;
    }

    @Override
    public int hashCode() {
        return System.identityHashCode(objective);
    }

    private Objective write(String operation) {
        owner.bridge().requireMainThread(operation);
        return live();
    }

    private ScoreAccess access(ScoreOwner holder, Objective target) {
        return board().getOrCreatePlayerScore(holderOf(holder), target);
    }

    /** The entry, with the live entity's name for the display when there is one. */
    private static ScoreHolder holderOf(ScoreOwner owner) {
        EntityBridge bridged = owner.entity().orElse(null);
        Entity entity = bridged instanceof McEntity mine ? mine.handle() : null;
        if (entity == null) {
            return ScoreHolder.forNameOnly(owner.entry());
        }
        if (entity.getScoreboardName().equals(owner.entry())) {
            return entity;
        }
        return new ScoreHolder() {
            @Override
            public String getScoreboardName() {
                return owner.entry();
            }

            @Override
            public Component getDisplayName() {
                return entity.getDisplayName();
            }
        };
    }

    /** Empty for the default and for a type of a mod: the type is compared, not the class. */
    private Optional<ScoreNumberFormat> describe(NumberFormat format) {
        if (format == null) {
            return Optional.empty();
        }
        if (format.type() == BlankFormat.TYPE) {
            return Optional.of(new ScoreNumberFormat.Blank());
        }
        // The game keeps the style and the text private; formatting a number shows both.
        if (format.type() == StyledFormat.TYPE) {
            return Optional.of(
                    new ScoreNumberFormat.Styled(
                            owner.json(Component.empty().withStyle(format.format(0).getStyle()))));
        }
        if (format.type() == FixedFormat.TYPE) {
            return Optional.of(new ScoreNumberFormat.Fixed(owner.json(format.format(0))));
        }
        return Optional.empty();
    }

    private NumberFormat format(Optional<ScoreNumberFormat> format) {
        if (format.isEmpty()) {
            return null;
        }
        return switch (format.get()) {
            case ScoreNumberFormat.Blank blank -> BlankFormat.INSTANCE;
            case ScoreNumberFormat.Styled styled ->
                    new StyledFormat(owner.component(styled.styleJson()).getStyle());
            case ScoreNumberFormat.Fixed fixed ->
                    new FixedFormat(owner.component(fixed.componentJson()));
        };
    }
}
