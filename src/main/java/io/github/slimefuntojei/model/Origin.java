// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.model;

/** Where a recipe comes from. */
public enum Origin {
    /** A real recipe of the server (vanilla data pack or another plugin). */
    SERVER,
    /** A Slimefun item recipe. */
    SLIMEFUN,
    /** Work of a Slimefun machine (input → output). */
    MACHINE,
    /** Display-only entry of an item that cannot be crafted ("Not craftable" grid). */
    UNSUPPORTED
}
