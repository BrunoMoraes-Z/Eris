// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.command;

/**
 * A command node that Eris created while converting a stock Brigadier node (ADR-014, Amendment
 * A.8). It knows the permission name of the command it belongs to.
 */
public interface ErisNode {

    /** The dot-joined, normalised path below the root, for example {@code gamemode.survival}. */
    String path();

    /** The permission node asked of the permission providers, {@code command.<path>}. */
    String permissionNode();

    /** The registry that records the stock originals of this tree. */
    OriginRegistry origins();
}
