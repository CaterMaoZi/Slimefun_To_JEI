// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.source;

import io.github.slimefuntojei.model.Text;

/** The {@code recipe.*} texts of the language file that end up inside recipes (one language per build). */
public interface RecipeTexts {

    /** "Crafted in the &lt;machine&gt;" (crafting tables: machines without own input → output pairs). */
    Text craftedIn(String machine);

    /** "Processed in the &lt;machine&gt;" (machines that list input → output pairs). */
    Text processedIn(String machine);

    /** "Obtained by: &lt;type&gt;" (items no machine makes). */
    Text obtainedBy(String type);

    /** "Needs ×&lt;count&gt;" (ingredient amount above one). */
    Text amount(int count);

    /**
     * "Also produces: &lt;items&gt;" (machine recipes with more than one output). Each item is its own text (a name,
     * or a translated vanilla item name, with its amount); the language joins them with its list separator.
     */
    Text extraOutputs(java.util.List<Text> items);

    /** Name used when a recipe type has no readable name. */
    String defaultTypeName();

    /** Line of a recipe larger than 3×3. */
    Text gridTooLarge();

    /** Several machine names for one line (identical work of several machines), in the given order. */
    default String machineList(java.util.List<String> machines) {
        return String.join(" / ", machines);
    }
}
