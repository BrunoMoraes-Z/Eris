// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper.compat;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.plugin.compat.CompatPolicy.Match;
import dev.brms.eris.plugin.compat.CompatPolicy.PluginIdentity;
import java.io.IOException;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** ADR-036 Amendment A1, A2 and A6: verified and assumed matching. */
class CompatMatchingTest {

    private static final String SHA = "a".repeat(64);
    private static final String MAIN = "me.lucko.luckperms.Main";

    private static String entry(
            String tested, String extra, String sha, String nms, String identity) {
        return "[[plugin]]\nsha256 = \""
                + sha
                + "\"\nname = \"LuckPerms\"\nmain = \""
                + MAIN
                + "\"\nversion = \""
                + tested
                + "\"\ntested = \""
                + tested
                + "\"\n"
                + extra
                + "nms = \""
                + nms
                + "\"\nidentity = \""
                + identity
                + "\"\nfacade-sensitive = false\nevidence = \"XTest\"\nneeds = \"n\"\n"
                + "verified = \"2026-12-21\"\n";
    }

    private static CompatDatabase db(String... entries) throws IOException {
        return CompatDatabase.parse(String.join("\n", entries));
    }

    private static Optional<Match> match(
            CompatDatabase db, String name, String main, String version) {
        return db.match(new PluginIdentity(name, main, version, "f".repeat(64)));
    }

    @Test
    void anExactHashIsVerifiedWhateverTheDescriptorSays() throws IOException {
        CompatDatabase db = db(entry("5.5.96", "", SHA, "on", "on"));
        Match m = db.match(new PluginIdentity("Renamed", "x.Y", "9-SNAPSHOT", SHA)).orElseThrow();
        assertThat(m.assumed()).isFalse();
        assertThat(m.label()).isEqualTo("verified (tested 5.5.96)");
        assertThat(m.verdict().identity()).isTrue();
    }

    @Test
    void aHigherVersionInTheSameMajorIsAssumedWithTheSameVerdict() throws IOException {
        CompatDatabase db = db(entry("5.5.96", "", SHA, "on", "on"));
        Match m = match(db, "luckperms", MAIN, "5.5.97").orElseThrow();
        assertThat(m.assumed()).isTrue();
        assertThat(m.label()).isEqualTo("assumed (tested 5.5.96, found 5.5.97)");
        assertThat(m.verdict().nms().name()).isEqualTo("ON");
        assertThat(m.identityDropped()).isTrue();
        assertThat(match(db, "LuckPerms", MAIN, "5.99").isPresent()).isTrue();
        assertThat(match(db, "LuckPerms", MAIN, "5.5.96+build7").isPresent()).isTrue();
    }

    @Test
    void vaultAndChestShopFormatsMatchByTheirNumericCore() throws IOException {
        CompatDatabase db = db(entry("1.7.3", "", SHA, "off", "off"));
        assertThat(match(db, "LuckPerms", MAIN, "1.7.3-b131")).isPresent();
        assertThat(match(db, "LuckPerms", MAIN, "1.7.4-b140")).isPresent();
        CompatDatabase shop = db(entry("3.12.2", "", SHA, "off", "off"));
        assertThat(match(shop, "LuckPerms", MAIN, "3.12.3 (build 360)")).isPresent();
        assertThat(match(shop, "LuckPerms", MAIN, "5.6.0-SNAPSHOT")).isEmpty();
        assertThat(
                        match(
                                db(entry("5.5.96", "", SHA, "on", "off")),
                                "LuckPerms",
                                MAIN,
                                "5.6.0-SNAPSHOT"))
                .isPresent();
    }

    @Test
    void notMatchedOutsideTheBoundOrOnAnyMismatch() throws IOException {
        CompatDatabase db = db(entry("5.5.96", "", SHA, "on", "off"));
        assertThat(match(db, "LuckPerms", MAIN, "6.0")).isEmpty();
        assertThat(match(db, "LuckPerms", MAIN, "5.5.95")).isEmpty();
        assertThat(match(db, "LuckPerms", MAIN, "snapshot-5.6")).isEmpty();
        assertThat(match(db, "LuckPerms", "other.Main", "5.6.0")).isEmpty();
        assertThat(match(db, "Other", MAIN, "5.6.0")).isEmpty();
        assertThat(db.whyNotMatched(new PluginIdentity("LuckPerms", MAIN, "6.0", "x")))
                .hasValueSatisfying(w -> assertThat(w).startsWith("at or beyond"));
        assertThat(db.whyNotMatched(new PluginIdentity("LuckPerms", MAIN, "5.5.1", "x")))
                .hasValue("older than tested 5.5.96");
        assertThat(db.whyNotMatched(new PluginIdentity("LuckPerms", "z.Z", "5.6", "x")))
                .hasValue("main class differs");
        assertThat(db.whyNotMatched(new PluginIdentity("LuckPerms", MAIN, "dev-build", "x")))
                .hasValue("version not comparable");
    }

    @Test
    void untilStopsTheMatchBelowTheFoundVersion() throws IOException {
        CompatDatabase db = db(entry("5.5.96", "until = \"5.6\"\n", SHA, "on", "off"));
        assertThat(match(db, "LuckPerms", MAIN, "5.5.99")).isPresent();
        assertThat(match(db, "LuckPerms", MAIN, "5.6")).isEmpty();
    }

    @Test
    void zeroDotXHasTheNextMinorAsItsBound() throws IOException {
        CompatDatabase db = db(entry("0.4.2", "", SHA, "on", "off"));
        assertThat(match(db, "LuckPerms", MAIN, "0.4.9")).isPresent();
        assertThat(match(db, "LuckPerms", MAIN, "0.5.0")).isEmpty();
    }

    @Test
    void theHighestTestedWinsAndAssumeFalseIsHashOnly() throws IOException {
        CompatDatabase db =
                db(
                        entry("5.1", "", "b".repeat(64), "off", "off"),
                        entry("5.5", "", "c".repeat(64), "on", "off"));
        assertThat(match(db, "LuckPerms", MAIN, "5.7").orElseThrow().tested()).isEqualTo("5.5");
        assertThat(match(db, "LuckPerms", MAIN, "5.3").orElseThrow().tested()).isEqualTo("5.1");
        CompatDatabase hashOnly = db(entry("5.5", "assume = false\n", SHA, "on", "off"));
        assertThat(match(hashOnly, "LuckPerms", MAIN, "5.6")).isEmpty();
        assertThat(hashOnly.match(new PluginIdentity("LuckPerms", MAIN, "5.5", SHA))).isPresent();
    }

    @Test
    void versionsParseAsAmendmentA2Says() {
        assertThat(CompatVersion.parse("7.3.9+6959-7adf70b")).isPresent();
        // Owner decision 2026-12-21: only the leading numeric core counts, any suffix is ignored.
        assertThat(CompatVersion.parse("1.7.3-b131").orElseThrow())
                .isEqualByComparingTo(CompatVersion.parse("1.7.3").orElseThrow());
        assertThat(CompatVersion.parse("3.12.2 (build 353)").orElseThrow())
                .isEqualByComparingTo(CompatVersion.parse("3.12.2").orElseThrow());
        assertThat(CompatVersion.parse("5.6.0-SNAPSHOT")).isPresent();
        assertThat(CompatVersion.parse("2.1-rc1")).isPresent();
        assertThat(CompatVersion.parse("v1.2")).isEmpty();
        assertThat(CompatVersion.parse("")).isEmpty();
        assertThat(CompatVersion.parse("1.2").orElseThrow())
                .isEqualByComparingTo(CompatVersion.parse("1.2.0.0").orElseThrow());
    }

    @Test
    void anUnparseableTestedNeedsAssumeFalse() {
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> db(entry("unknown", "", SHA, "off", "off")))
                .isInstanceOf(IOException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> db(entry("5.5", "until = \"5.4\"\n", SHA, "off", "off")))
                .isInstanceOf(IOException.class);
    }
}
