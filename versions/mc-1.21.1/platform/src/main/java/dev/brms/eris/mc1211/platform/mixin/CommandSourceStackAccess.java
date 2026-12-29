// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import net.minecraft.commands.CommandSourceStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Target: {@code CommandSourceStack.silent}. Reason: a plugin's message of {@code
 * UnknownCommandEvent} goes out without the red of {@code sendFailure} (ADR-070), so Eris repeats
 * that method's two conditions. Accessor only: no behaviour changes and no call site is injected.
 */
@Mixin(value = CommandSourceStack.class, priority = 1000)
public interface CommandSourceStackAccess {

    @Accessor("silent")
    boolean eris$silent();
}
