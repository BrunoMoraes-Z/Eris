// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Optional;

/** One advancement, read only (ADR-069): what Bukkit's {@code Advancement} answers. */
@MainThread
public interface AdvancementView {

    /** How an advancement is drawn; an advancement without this is not shown. */
    record Display(
            String titleJson,
            String descriptionJson,
            ItemSnapshot icon,
            String frame,
            boolean showToast,
            boolean announceChat,
            boolean hidden,
            Optional<String> background,
            float x,
            float y) {}

    String key();

    /** The names of the criteria. */
    List<String> criteria();

    Optional<Display> display();

    /** The name as the chat shows it, as JSON. */
    String displayNameJson();

    Optional<AdvancementView> parent();

    List<AdvancementView> children();

    /** The first advancement of the tab; itself for a root. */
    AdvancementView root();
}
