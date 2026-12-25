// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import org.bukkit.BanEntry;

/** What the profile and IP ban lists share: the entry and the game's default texts. */
final class Bans {

    /** The game's {@code BanListEntry} defaults for a blank reason and source (1.21.1). */
    static final String DEFAULT_REASON = "Banned by an operator.";

    static final String DEFAULT_SOURCE = "(Unknown)";

    /** Paper's "permanent" marker for {@code setExpiration} ({@code CraftProfileBanEntry}). */
    private static final long PERMANENT = Instant.parse("1899-12-31T04:00:00Z").toEpochMilli();

    private Bans() {}

    /** The entry as the game stores it: blank reason and source replaced by its own texts. */
    static dev.brms.eris.bridge.BanEntry defaulted(dev.brms.eris.bridge.BanEntry entry) {
        return new dev.brms.eris.bridge.BanEntry(
                entry.target(),
                entry.reason().isBlank() ? DEFAULT_REASON : entry.reason(),
                entry.source().isBlank() ? DEFAULT_SOURCE : entry.source(),
                entry.created(),
                entry.expires());
    }

    /** A copy of one ban; dates are copied in both directions. */
    @SuppressWarnings("deprecation") // BanEntry#getTarget
    abstract static class Entry<T> implements BanEntry<T> {

        private final String target;
        private Date created;
        private Date expiration;
        private String source;
        private String reason;

        Entry(dev.brms.eris.bridge.BanEntry entry) {
            this.target = entry.target();
            this.created = Date.from(entry.created());
            this.expiration = entry.expires().map(Date::from).orElse(null);
            this.source = entry.source();
            this.reason = entry.reason();
        }

        /** What {@code save} writes; a null creation date means now, as in the game's entry. */
        final dev.brms.eris.bridge.BanEntry values() {
            return new dev.brms.eris.bridge.BanEntry(
                    target,
                    reason,
                    source,
                    created == null ? Instant.now() : Instant.ofEpochMilli(created.getTime()),
                    Optional.ofNullable(expiration)
                            .map(date -> Instant.ofEpochMilli(date.getTime())));
        }

        @Override
        public final String getTarget() {
            return target;
        }

        @Override
        public final Date getCreated() {
            return copy(created);
        }

        @Override
        public final void setCreated(Date value) {
            this.created = copy(value);
        }

        @Override
        public final String getSource() {
            return source;
        }

        @Override
        public final void setSource(String value) {
            this.source = value;
        }

        @Override
        public final Date getExpiration() {
            return copy(expiration);
        }

        @Override
        public final void setExpiration(Date value) {
            this.expiration = value != null && value.getTime() == PERMANENT ? null : copy(value);
        }

        @Override
        public final String getReason() {
            return reason;
        }

        @Override
        public final void setReason(String value) {
            this.reason = value;
        }

        private static Date copy(Date date) {
            return date == null ? null : new Date(date.getTime());
        }
    }
}
