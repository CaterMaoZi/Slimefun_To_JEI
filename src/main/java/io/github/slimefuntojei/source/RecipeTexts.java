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

    /** "Also produces: &lt;items&gt;" (machine recipes with more than one output). */
    Text extraOutputs(String items);

    /** Name used when a recipe type has no readable name. */
    String defaultTypeName();

    /** Line of a recipe larger than 3×3. */
    Text gridTooLarge();
}
