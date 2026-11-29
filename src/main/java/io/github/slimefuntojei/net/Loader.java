// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.net;

import java.util.Locale;

/** Client loader as guessed from the brand (target selection uses the configurable brand lists, not this enum). */
public enum Loader {
    FABRIC, NEOFORGE, FORGE, VANILLA, BEDROCK, UNKNOWN;

    public static Loader fromBrand(String brand) {
        if (brand == null) return UNKNOWN;
        String b = brand.toLowerCase(Locale.ROOT);
        if (b.contains("geyser") || b.contains("floodgate")) return BEDROCK;
        if (b.contains("neoforge")) return NEOFORGE;           // before "forge"
        if (b.contains("forge")) return FORGE;
        if (b.contains("fabric") || b.contains("quilt")) return FABRIC;
        if (b.contains("vanilla")) return VANILLA;
        return UNKNOWN;
    }

    public String langKey() {
        return "loader." + name().toLowerCase(Locale.ROOT);
    }
}
