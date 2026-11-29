// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.model;

/**
 * A recipe ingredient: a direct item list ({@link Items}) or items that must show a name / lore ({@link Named}).
 * Tags are always expanded to item lists (a tag the client does not know would disconnect it).
 */
public sealed interface Ingr permits Items, Named {
}
