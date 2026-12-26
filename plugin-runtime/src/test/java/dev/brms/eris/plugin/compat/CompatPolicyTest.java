// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.compat;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.plugin.compat.CompatPolicy.Match;
import dev.brms.eris.plugin.compat.CompatPolicy.ScanResult;
import dev.brms.eris.plugin.compat.CompatPolicy.Verdict;
import dev.brms.eris.plugin.compat.PluginCompat.Source;
import dev.brms.eris.plugin.loader.NmsGrants;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** ADR-036 item 2: deny beats force beats database beats scan, NMS and identity independently. */
class CompatPolicyTest {

    private static final Path JAR = Path.of("p.jar");
    private final AtomicInteger scans = new AtomicInteger();
    private final CompatPolicy.Scanner grantingScan =
            (jar, sha) -> {
                scans.incrementAndGet();
                return new ScanResult(true, List.of("net.minecraft.X"));
            };

    private static CompatSettings settings(
            boolean nmsAuto,
            List<String> force,
            List<String> deny,
            boolean idAuto,
            List<String> idForce,
            List<String> idDeny) {
        return new CompatSettings(
                nmsAuto,
                NmsGrants.parse(force),
                NmsGrants.parse(deny),
                idAuto,
                NmsGrants.parse(idForce),
                NmsGrants.parse(idDeny));
    }

    private static CompatSettings auto() {
        return settings(true, List.of(), List.of(), true, List.of(), List.of());
    }

    private static CompatPolicy.Database db(Verdict.Nms nms, boolean identity) {
        return id ->
                Optional.of(
                        new Match(
                                new Verdict(nms, identity, false, "entry"),
                                false,
                                "1",
                                "1",
                                false));
    }

    private static CompatPolicy.Database assumed(Verdict.Nms nms, boolean identity) {
        return id ->
                Optional.of(
                        new Match(
                                new Verdict(nms, identity, false, "entry"),
                                true,
                                "1.0",
                                "1.1",
                                identity));
    }

    private static final CompatPolicy.Database EMPTY = id -> Optional.empty();
    private static final CompatPolicy.PluginIdentity ID =
            new CompatPolicy.PluginIdentity("P", "p.Main", "1", "aa");

    @Test
    void denyBeatsEverythingIncludingForceOn() {
        CompatSettings s =
                settings(true, List.of("P"), List.of("p"), true, List.of("P"), List.of("P"));
        PluginCompat c =
                CompatPolicy.decide(s, "P", JAR, ID, db(Verdict.Nms.ON, true), grantingScan);
        assertThat(c.nms()).isFalse();
        assertThat(c.nmsSource()).isEqualTo(Source.DENY);
        assertThat(c.identity()).isFalse();
        assertThat(c.identitySource()).isEqualTo(Source.DENY);
        assertThat(scans).hasValue(0);
    }

    @Test
    void forceOnBeatsADatabaseOff() {
        CompatSettings s = settings(true, List.of("P"), List.of(), true, List.of("P"), List.of());
        PluginCompat c =
                CompatPolicy.decide(s, "p", JAR, ID, db(Verdict.Nms.OFF, false), grantingScan);
        assertThat(c.nms()).isTrue();
        assertThat(c.nmsSource()).isEqualTo(Source.FORCE);
        assertThat(c.identity()).isTrue();
        assertThat(c.identitySource()).isEqualTo(Source.FORCE);
    }

    @Test
    void databaseOffIsFinalAndTheScanNeverRuns() {
        PluginCompat c =
                CompatPolicy.decide(auto(), "P", JAR, ID, db(Verdict.Nms.OFF, false), grantingScan);
        assertThat(c.nms()).isFalse();
        assertThat(c.nmsSource()).isEqualTo(Source.DATABASE);
        assertThat(scans).hasValue(0);
    }

    @Test
    void databaseUnverifiedGrantsNothing() {
        PluginCompat c =
                CompatPolicy.decide(
                        auto(), "P", JAR, ID, db(Verdict.Nms.UNVERIFIED, false), grantingScan);
        assertThat(c.nms()).isFalse();
        assertThat(c.facadeOnly()).isFalse();
        assertThat(scans).hasValue(0);
    }

    @Test
    void databaseFacadeIsTheFacadeOnlyTierAndNoFullGrant() {
        PluginCompat c =
                CompatPolicy.decide(
                        auto(), "P", JAR, ID, db(Verdict.Nms.FACADE, false), grantingScan);
        assertThat(c.nms()).isFalse();
        assertThat(c.facadeOnly()).isTrue();
        assertThat(c.nmsSource()).isEqualTo(Source.DATABASE);
        assertThat(c.describe()).contains("NMS grant for P: facade-only (source: database");
        assertThat(scans).hasValue(0);
        // An assumed match carries the tier like any other verdict that is not identity.
        assertThat(
                        CompatPolicy.decide(
                                        auto(),
                                        "P",
                                        JAR,
                                        ID,
                                        assumed(Verdict.Nms.FACADE, false),
                                        grantingScan)
                                .facadeOnly())
                .isTrue();
    }

    @Test
    void theFacadeOnlyTierYieldsToDenyAndToTheForcedFullGrant() {
        CompatSettings deny = settings(true, List.of(), List.of("P"), true, List.of(), List.of());
        PluginCompat denied =
                CompatPolicy.decide(
                        deny, "P", JAR, ID, db(Verdict.Nms.FACADE, false), grantingScan);
        assertThat(denied.facadeOnly()).isFalse();
        assertThat(denied.nms()).isFalse();
        CompatSettings force = settings(true, List.of("P"), List.of(), true, List.of(), List.of());
        PluginCompat forced =
                CompatPolicy.decide(
                        force, "P", JAR, ID, db(Verdict.Nms.FACADE, false), grantingScan);
        assertThat(forced.nms()).isTrue();
        assertThat(forced.facadeOnly()).isFalse();
    }

    @Test
    void databaseOnGrantsAndDecidesIdentityIndependently() {
        PluginCompat c =
                CompatPolicy.decide(auto(), "P", JAR, ID, db(Verdict.Nms.ON, true), grantingScan);
        assertThat(c.nms()).isTrue();
        assertThat(c.nmsSource()).isEqualTo(Source.DATABASE);
        assertThat(c.identity()).isTrue();
        CompatSettings denyIdentity =
                settings(true, List.of(), List.of(), true, List.of(), List.of("P"));
        PluginCompat d =
                CompatPolicy.decide(
                        denyIdentity, "P", JAR, ID, db(Verdict.Nms.ON, true), grantingScan);
        assertThat(d.nms()).isTrue();
        assertThat(d.identity()).isFalse();
    }

    @Test
    void anAssumedMatchCarriesNmsButNeverIdentity() {
        PluginCompat c =
                CompatPolicy.decide(
                        auto(), "P", JAR, ID, assumed(Verdict.Nms.ON, true), grantingScan);
        assertThat(c.nms()).isTrue();
        assertThat(c.identity()).isFalse();
        assertThat(c.identitySource()).isEqualTo(Source.DATABASE);
        assertThat(c.describe()).contains("database assumed (tested 1.0, found 1.1)");
    }

    @Test
    void anAssumedOffIsFinalAndTheScanNeverRuns() {
        PluginCompat c =
                CompatPolicy.decide(
                        auto(), "P", JAR, ID, assumed(Verdict.Nms.OFF, false), grantingScan);
        assertThat(c.nms()).isFalse();
        assertThat(c.nmsSource()).isEqualTo(Source.DATABASE);
        assertThat(scans).hasValue(0);
    }

    @Test
    void aVerifiedMatchDescribesItself() {
        PluginCompat c =
                CompatPolicy.decide(auto(), "P", JAR, ID, db(Verdict.Nms.ON, true), grantingScan);
        assertThat(c.describe())
                .isEqualTo(
                        "NMS grant for P: granted (source: database verified (tested 1)); Paper"
                                + " identity: yes (source: database verified (tested 1));"
                                + " Spigot config: no");
    }

    private static CompatPolicy.Database spigot(boolean assumed) {
        return id ->
                Optional.of(
                        new Match(
                                new Verdict(Verdict.Nms.ON, false, false, "entry", true),
                                assumed,
                                "1.0",
                                "1.1",
                                false));
    }

    /** ADR-035 Amendment F: the switches can block the Spigot marker, never grant it. */
    @Test
    void theSpigotMarkerComesFromTheDatabaseAndIsCarriedByAnAssumedMatch() {
        assertThat(
                        CompatPolicy.decide(auto(), "P", JAR, ID, spigot(false), grantingScan)
                                .spigotConfig())
                .isTrue();
        PluginCompat assumed =
                CompatPolicy.decide(auto(), "P", JAR, ID, spigot(true), grantingScan);
        assertThat(assumed.spigotConfig()).isTrue();
        assertThat(assumed.identity()).isFalse();
        assertThat(assumed.describe()).endsWith("Spigot config: yes");
        assertThat(
                        CompatPolicy.decide(
                                        auto(),
                                        "P",
                                        JAR,
                                        ID,
                                        db(Verdict.Nms.ON, false),
                                        grantingScan)
                                .spigotConfig())
                .isFalse();
        assertThat(CompatPolicy.decide(auto(), "P", JAR, ID, EMPTY, grantingScan).spigotConfig())
                .isFalse();
    }

    @Test
    void theSpigotMarkerObeysDenyForceAndAutoOff() {
        CompatSettings deny = settings(true, List.of(), List.of(), true, List.of(), List.of("P"));
        assertThat(
                        CompatPolicy.decide(deny, "P", JAR, ID, spigot(false), grantingScan)
                                .spigotConfig())
                .isFalse();
        CompatSettings force = settings(true, List.of(), List.of(), true, List.of("P"), List.of());
        assertThat(CompatPolicy.decide(force, "P", JAR, ID, EMPTY, grantingScan).spigotConfig())
                .as("the force list never grants it")
                .isFalse();
        assertThat(
                        CompatPolicy.decide(force, "P", JAR, ID, spigot(false), grantingScan)
                                .spigotConfig())
                .isTrue();
        CompatSettings off = settings(true, List.of(), List.of(), false, List.of(), List.of());
        assertThat(
                        CompatPolicy.decide(off, "P", JAR, ID, spigot(false), grantingScan)
                                .spigotConfig())
                .isFalse();
    }

    @Test
    void aForceListedPluginWithoutTheSpigotFieldDoesNotGetTheMarker() {
        CompatSettings force = settings(true, List.of(), List.of(), true, List.of("P"), List.of());
        CompatPolicy.Database fieldOff =
                id ->
                        Optional.of(
                                new Match(
                                        new Verdict(Verdict.Nms.ON, false, false, "entry", false),
                                        false,
                                        "1.0",
                                        "1.0",
                                        false));
        PluginCompat decision = CompatPolicy.decide(force, "P", JAR, ID, fieldOff, grantingScan);
        assertThat(decision.identity()).as("the identity itself is still forced").isTrue();
        assertThat(decision.spigotConfig()).isFalse();
        CompatDecisions listsOnly = CompatDecisions.listsOnly(force);
        assertThat(listsOnly.spigotConfig("P")).isFalse();
        assertThat(listsOnly.anySpigotConfig()).isFalse();
    }

    @Test
    void scanRunsOnlyForAnUnlistedJarAndOnlyWhenNmsAutoIsOn() {
        PluginCompat c = CompatPolicy.decide(auto(), "P", JAR, ID, EMPTY, grantingScan);
        assertThat(c.nms()).isTrue();
        assertThat(c.nmsSource()).isEqualTo(Source.SCAN);
        assertThat(c.nmsDetail()).containsExactly("net.minecraft.X");
        assertThat(c.identity()).as("the scan never decides identity").isFalse();
        assertThat(c.identitySource()).isEqualTo(Source.NONE);

        CompatSettings off = settings(false, List.of(), List.of(), true, List.of(), List.of());
        PluginCompat o = CompatPolicy.decide(off, "P", JAR, ID, EMPTY, grantingScan);
        assertThat(o.nms()).isFalse();
        assertThat(o.nmsSource()).isEqualTo(Source.AUTO_OFF);
        assertThat(scans).hasValue(1);
    }

    @Test
    void anUnreadableJarIsNotGranted() {
        PluginCompat c =
                CompatPolicy.decide(
                        auto(),
                        "P",
                        JAR,
                        ID,
                        EMPTY,
                        (jar, sha) -> {
                            throw new java.io.IOException("boom");
                        });
        assertThat(c.nms()).isFalse();
        assertThat(c.nmsSource()).isEqualTo(Source.NONE);
    }

    @Test
    void bothAutoKeysOffWithEmptyListsIsTheOldBehaviour() {
        CompatSettings s = settings(false, List.of(), List.of(), false, List.of(), List.of());
        CompatDecisions d = CompatDecisions.listsOnly(s);
        assertThat(d.anyNms()).isFalse();
        assertThat(d.anyIdentity()).isFalse();
        assertThat(d.nms("anything")).isFalse();
        assertThat(d.nmsGrants().isEmpty()).isTrue();
    }

    @Test
    void onlyAGrantFromTheAdminListIsForced() {
        PluginCompat listed =
                CompatPolicy.decide(
                        settings(true, List.of("P"), List.of(), false, List.of(), List.of()),
                        "P",
                        JAR,
                        ID,
                        EMPTY,
                        grantingScan);
        PluginCompat scanned = CompatPolicy.decide(auto(), "Q", JAR, ID, EMPTY, grantingScan);
        CompatDecisions pass = CompatDecisions.of(auto(), List.of(listed, scanned), Map.of());
        CompatDecisions lists =
                CompatDecisions.listsOnly(
                        settings(false, List.of("P"), List.of(), false, List.of(), List.of()));

        assertThat(pass.nmsForced("P")).isTrue();
        assertThat(pass.nms("Q")).isTrue();
        assertThat(pass.nmsForced("Q")).isFalse();
        assertThat(lists.nmsForced("P")).isTrue();
        assertThat(lists.nmsForced("Q")).isFalse();
    }

    @Test
    void listsOnlyAppliesDenyToForce() {
        CompatSettings s =
                settings(false, List.of("A", "B"), List.of("b"), false, List.of("A"), List.of());
        CompatDecisions d = CompatDecisions.listsOnly(s);
        assertThat(d.nms("a")).isTrue();
        assertThat(d.nms("B")).isFalse();
        assertThat(d.nmsNames()).containsExactly("a");
        assertThat(d.identity("A")).isTrue();
    }

    @Test
    void describeFollowsTheAdrLine() {
        PluginCompat c = CompatPolicy.decide(auto(), "P", JAR, ID, EMPTY, grantingScan);
        assertThat(c.describe())
                .isEqualTo(
                        "NMS grant for P: granted (source: scan; net.minecraft.X); Paper identity:"
                                + " no (source: none); Spigot config: no");
        assertThat(c.autoTookPart()).isTrue();
    }
}
