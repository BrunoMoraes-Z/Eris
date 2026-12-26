// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.ObjectiveBridge;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.ScoreCriterion;
import dev.brms.eris.bridge.ScoreNumberFormat;
import dev.brms.eris.bridge.ScoreOwner;
import dev.brms.eris.bridge.ScoreState;
import dev.brms.eris.bridge.ScoreboardBridge;
import dev.brms.eris.bridge.Scoreboards;
import dev.brms.eris.bridge.TeamBridge;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Scoreboards in memory (ADR-058). Writes demand the main thread, as the platform's do. */
final class FakeScoreboards implements Scoreboards {

    private final FakeBridge game;
    final FakeScoreboard main;
    final Map<UUID, ScoreboardBridge> shown = new ConcurrentHashMap<>();

    /** The last owner entity a score write carried. */
    Optional<EntityBridge> lastOwner = Optional.empty();

    FakeScoreboards(FakeBridge game) {
        this.game = game;
        this.main = new FakeScoreboard(true);
    }

    @Override
    public Optional<ScoreboardBridge> main() {
        return game.worlds.list().isEmpty() ? Optional.empty() : Optional.of(main);
    }

    @Override
    public ScoreboardBridge create() {
        game.requireMain("scoreboard creation");
        return new FakeScoreboard(false);
    }

    @Override
    public ScoreboardBridge shownTo(PlayerBridge player) {
        return shown.getOrDefault(player.uuid(), main);
    }

    @Override
    public boolean show(PlayerBridge player, ScoreboardBridge scoreboard) {
        game.requireMain("scoreboard change");
        if (game.player(player.uuid()).isEmpty()) {
            return false;
        }
        shown.put(player.uuid(), scoreboard);
        return true;
    }

    @Override
    public List<ScoreCriterion> fixedCriteria() {
        game.requireMain("scoreboard criteria");
        List<ScoreCriterion> all = new ArrayList<>();
        for (String name :
                List.of("dummy", "trigger", "deathCount", "playerKillCount", "totalKillCount")) {
            all.add(new ScoreCriterion(name, false, ScoreCriterion.Render.INTEGER));
        }
        all.add(new ScoreCriterion("health", true, ScoreCriterion.Render.HEARTS));
        for (String name : List.of("food", "air", "armor", "xp", "level")) {
            all.add(new ScoreCriterion(name, true, ScoreCriterion.Render.INTEGER));
        }
        for (String prefix : List.of("teamkill.", "killedByTeam.")) {
            for (String color :
                    List.of(
                            "black",
                            "dark_blue",
                            "dark_green",
                            "dark_aqua",
                            "dark_red",
                            "dark_purple",
                            "gold",
                            "gray",
                            "dark_gray",
                            "blue",
                            "green",
                            "aqua",
                            "red",
                            "light_purple",
                            "yellow",
                            "white")) {
                all.add(new ScoreCriterion(prefix + color, false, ScoreCriterion.Render.INTEGER));
            }
        }
        return all;
    }

    @Override
    public Optional<ScoreCriterion> criterion(String name) {
        game.requireMain("scoreboard criterion lookup");
        Optional<ScoreCriterion> fixed =
                fixedCriteria().stream().filter(c -> c.name().equals(name)).findFirst();
        if (fixed.isPresent() || !name.startsWith("minecraft.")) {
            return fixed;
        }
        return Optional.of(new ScoreCriterion(name, false, ScoreCriterion.Render.INTEGER));
    }

    private static IllegalStateException unregistered() {
        return new IllegalStateException("Unregistered scoreboard component");
    }

    final class FakeScoreboard implements ScoreboardBridge {

        private final boolean isMain;
        final Map<String, FakeObjective> objectives = new LinkedHashMap<>();
        final Map<String, FakeTeam> teams = new LinkedHashMap<>();
        final Map<Slot, FakeObjective> slots = new EnumMap<>(Slot.class);

        FakeScoreboard(boolean isMain) {
            this.isMain = isMain;
        }

        @Override
        public boolean isMain() {
            return isMain;
        }

        @Override
        public List<ObjectiveBridge> objectives() {
            return List.copyOf(objectives.values());
        }

        @Override
        public Optional<ObjectiveBridge> objective(String name) {
            return Optional.ofNullable(objectives.get(name));
        }

        @Override
        public ObjectiveBridge createObjective(
                String name,
                String criterion,
                String displayNameJson,
                ScoreCriterion.Render render) {
            game.requireMain("scoreboard objective creation");
            if (objectives.containsKey(name)) {
                throw new IllegalArgumentException("taken");
            }
            ScoreCriterion known =
                    FakeScoreboards.this
                            .criterion(criterion)
                            .orElse(
                                    new ScoreCriterion(
                                            "dummy", false, ScoreCriterion.Render.INTEGER));
            FakeObjective objective = new FakeObjective(this, name, known, displayNameJson, render);
            objectives.put(name, objective);
            return objective;
        }

        @Override
        public Optional<ObjectiveBridge> displayed(Slot slot) {
            return Optional.ofNullable(slots.get(slot));
        }

        @Override
        public void display(Slot slot, Optional<ObjectiveBridge> objective) {
            game.requireMain("scoreboard display");
            if (objective.isEmpty()) {
                slots.remove(slot);
                return;
            }
            FakeObjective target = (FakeObjective) objective.get();
            if (target.board != this) {
                throw new IllegalArgumentException("other scoreboard");
            }
            if (!target.registered()) {
                throw unregistered();
            }
            slots.put(slot, target);
        }

        @Override
        public Set<String> entries() {
            Set<String> entries = new LinkedHashSet<>();
            objectives.values().forEach(o -> entries.addAll(o.scores.keySet()));
            return Set.copyOf(entries);
        }

        @Override
        public void resetScores(String entry) {
            game.requireMain("scoreboard reset");
            objectives.values().forEach(o -> o.scores.remove(entry));
        }

        @Override
        public List<TeamBridge> teams() {
            return List.copyOf(teams.values());
        }

        @Override
        public Optional<TeamBridge> team(String name) {
            return Optional.ofNullable(teams.get(name));
        }

        @Override
        public Optional<TeamBridge> teamOf(String entry) {
            return teams.values().stream()
                    .filter(t -> t.members.contains(entry))
                    .<TeamBridge>map(t -> t)
                    .findFirst();
        }

        @Override
        public TeamBridge createTeam(String name) {
            game.requireMain("scoreboard team creation");
            FakeTeam team = new FakeTeam(this, name);
            if (teams.putIfAbsent(name, team) != null) {
                throw new IllegalArgumentException("taken");
            }
            return team;
        }
    }

    final class FakeObjective implements ObjectiveBridge {

        final FakeScoreboard board;
        private final String name;
        private final ScoreCriterion criterion;
        private String displayName;
        private ScoreCriterion.Render render;
        private boolean autoUpdate = true;
        private Optional<ScoreNumberFormat> format = Optional.empty();
        final Map<String, ScoreState> scores = new LinkedHashMap<>();

        FakeObjective(
                FakeScoreboard board,
                String name,
                ScoreCriterion criterion,
                String displayName,
                ScoreCriterion.Render render) {
            this.board = board;
            this.name = name;
            this.criterion = criterion;
            this.displayName = displayName;
            this.render = render;
        }

        private void write() {
            game.requireMain("scoreboard objective write");
            if (!registered()) {
                throw unregistered();
            }
        }

        @Override
        public boolean registered() {
            return board.objectives.get(name) == this;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public ScoreCriterion criterion() {
            return criterion;
        }

        @Override
        public String displayNameJson() {
            return displayName;
        }

        @Override
        public void setDisplayNameJson(String componentJson) {
            write();
            displayName = componentJson;
        }

        @Override
        public ScoreCriterion.Render render() {
            return render;
        }

        @Override
        public void setRender(ScoreCriterion.Render value) {
            write();
            render = value;
        }

        @Override
        public boolean autoUpdateDisplay() {
            return autoUpdate;
        }

        @Override
        public void setAutoUpdateDisplay(boolean value) {
            write();
            autoUpdate = value;
        }

        @Override
        public Optional<ScoreNumberFormat> numberFormat() {
            return format;
        }

        @Override
        public void setNumberFormat(Optional<ScoreNumberFormat> value) {
            write();
            format = value;
        }

        @Override
        public void unregister() {
            write();
            board.objectives.remove(name);
            board.slots.values().removeIf(o -> o == this);
        }

        @Override
        public Optional<ScoreState> score(String entry) {
            return Optional.ofNullable(scores.get(entry));
        }

        private ScoreState current(ScoreOwner owner) {
            lastOwner = owner.entity();
            return scores.getOrDefault(
                    owner.entry(), new ScoreState(0, Optional.empty(), Optional.empty(), true));
        }

        @Override
        public void setScore(ScoreOwner owner, int value) {
            write();
            if (criterion.readOnly()) {
                throw new IllegalStateException("Cannot modify read-only score");
            }
            ScoreState old = current(owner);
            scores.put(
                    owner.entry(),
                    new ScoreState(value, old.displayJson(), old.format(), old.locked()));
        }

        @Override
        public void setScoreDisplay(ScoreOwner owner, Optional<String> componentJson) {
            write();
            ScoreState old = current(owner);
            scores.put(
                    owner.entry(),
                    new ScoreState(old.value(), componentJson, old.format(), old.locked()));
        }

        @Override
        public void setScoreFormat(ScoreOwner owner, Optional<ScoreNumberFormat> value) {
            write();
            ScoreState old = current(owner);
            scores.put(
                    owner.entry(),
                    new ScoreState(old.value(), old.displayJson(), value, old.locked()));
        }

        @Override
        public void setScoreLocked(ScoreOwner owner, boolean locked) {
            write();
            ScoreState old = current(owner);
            scores.put(
                    owner.entry(),
                    new ScoreState(old.value(), old.displayJson(), old.format(), locked));
        }

        @Override
        public void resetScore(String entry) {
            write();
            scores.remove(entry);
        }
    }

    final class FakeTeam implements TeamBridge {

        private final FakeScoreboard board;
        private final String name;
        private String displayName;
        private String prefix = "{\"text\":\"\"}";
        private String suffix = "{\"text\":\"\"}";
        private Color color = Color.RESET;
        private boolean friendlyFire = true;
        private boolean invisibles = true;
        private Visibility nameTags = Visibility.ALWAYS;
        private Visibility deathMessages = Visibility.ALWAYS;
        private Collision collision = Collision.ALWAYS;
        final Set<String> members = new LinkedHashSet<>();

        FakeTeam(FakeScoreboard board, String name) {
            this.board = board;
            this.name = name;
            this.displayName = "{\"text\":\"" + name + "\"}";
        }

        private void write() {
            game.requireMain("team write");
            if (!registered()) {
                throw unregistered();
            }
        }

        @Override
        public boolean registered() {
            return board.teams.get(name) == this;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public String displayNameJson() {
            return displayName;
        }

        @Override
        public void setDisplayNameJson(String componentJson) {
            write();
            displayName = componentJson;
        }

        @Override
        public String prefixJson() {
            return prefix;
        }

        @Override
        public void setPrefixJson(String componentJson) {
            write();
            prefix = componentJson;
        }

        @Override
        public String suffixJson() {
            return suffix;
        }

        @Override
        public void setSuffixJson(String componentJson) {
            write();
            suffix = componentJson;
        }

        @Override
        public Color color() {
            return color;
        }

        @Override
        public void setColor(Color value) {
            write();
            color = value;
        }

        @Override
        public boolean friendlyFire() {
            return friendlyFire;
        }

        @Override
        public void setFriendlyFire(boolean allowed) {
            write();
            friendlyFire = allowed;
        }

        @Override
        public boolean seesFriendlyInvisibles() {
            return invisibles;
        }

        @Override
        public void setSeesFriendlyInvisibles(boolean sees) {
            write();
            invisibles = sees;
        }

        @Override
        public Visibility nameTagVisibility() {
            return nameTags;
        }

        @Override
        public void setNameTagVisibility(Visibility visibility) {
            write();
            nameTags = visibility;
        }

        @Override
        public Visibility deathMessageVisibility() {
            return deathMessages;
        }

        @Override
        public void setDeathMessageVisibility(Visibility visibility) {
            write();
            deathMessages = visibility;
        }

        @Override
        public Collision collision() {
            return collision;
        }

        @Override
        public void setCollision(Collision value) {
            write();
            collision = value;
        }

        @Override
        public Set<String> entries() {
            return Set.copyOf(members);
        }

        @Override
        public void addEntries(Collection<String> entries) {
            write();
            for (String entry : entries) {
                board.teams.values().forEach(team -> team.members.remove(entry));
                members.add(entry);
            }
        }

        @Override
        public boolean removeEntries(Collection<String> entries) {
            write();
            return members.removeAll(entries);
        }

        @Override
        public void unregister() {
            write();
            board.teams.remove(name);
        }
    }
}
