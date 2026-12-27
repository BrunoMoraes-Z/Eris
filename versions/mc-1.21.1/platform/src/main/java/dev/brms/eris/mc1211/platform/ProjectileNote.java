// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

/** Added to every projectile by a Mixin: a plugin refused the block hit in progress. */
public interface ProjectileNote {
    boolean eris$blockRefused();

    void eris$blockRefused(boolean refused);
}
