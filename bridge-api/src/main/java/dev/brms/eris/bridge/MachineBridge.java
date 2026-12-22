// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Whether mod machines (fake players) are put before plugins (ADR-040). The binding switches it on
 * while a protection plugin is enabled; until then the platform skips a machine at every
 * player-driven hook, as official NeoForge behaves.
 */
public interface MachineBridge {

    /**
     * Whether plugins are asked about machines. The platform keeps it in a volatile field and reads
     * it before it builds anything for a machine. While true, a machine reaches the player-driven
     * hooks as a {@link PlayerBridge} whose {@link PlayerBridge#machine()} is present, and only the
     * refusal of the answer is applied: experience, drops and other edits are ignored, because many
     * mods post these events as a question and act on their own.
     */
    @AnyThread
    void ask(boolean enabled);

    /** A bridge that never asks; the default of {@link GameBridge#machines()}. */
    @AnyThread
    static MachineBridge none() {
        return None.INSTANCE;
    }

    /** Stateless no-op implementation. */
    final class None implements MachineBridge {

        private static final None INSTANCE = new None();

        private None() {}

        @Override
        public void ask(boolean enabled) {
            // Nothing to switch.
        }
    }
}
