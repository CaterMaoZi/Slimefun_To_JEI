// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.source.slimefun;

import io.github.slimefuntojei.model.LockView;
import org.bukkit.entity.Player;

/** A loaded Slimefun profile. */
public interface ProfileView {

    /** Changes whenever the set of unlocked researches changes. */
    int signature();

    /** Lock view of {@code p} with this profile (main thread; snapshot it before using it on another thread). */
    LockView locks(Player p);
}
