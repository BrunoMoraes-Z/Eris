// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.world.level.block.entity.LecternBlockEntity;

/**
 * The lectern a lectern menu was opened on, which the menu itself does not know (ADR-062). Added to
 * {@code LecternMenu} by {@code LecternMenuMixin}; a mod's own menu has none.
 */
public interface LecternAt {

    void eris$lectern(LecternBlockEntity lectern);

    LecternBlockEntity eris$lectern();
}
