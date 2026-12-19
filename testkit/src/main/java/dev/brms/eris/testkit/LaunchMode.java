// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

/** The three ways the same prepared runtime is booted for comparison. */
public enum LaunchMode {
    /** {@code java -jar eris.jar nogui}: official NeoForge plus the Eris platform. */
    ERIS,
    /** {@code java -jar eris.jar --eris-no-platform nogui}: the Eris bootstrap, no platform mod. */
    ERIS_NO_PLATFORM,
    /** The installer's own {@code java @user_jvm_args.txt @libraries/.../win_args.txt nogui}. */
    OFFICIAL
}
