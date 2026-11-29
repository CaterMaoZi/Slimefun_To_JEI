// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.target.book;

import io.github.slimefuntojei.config.Msg;

/** Test access to the recipe-book player line. */
public final class BookTexts {
    private BookTexts() {
    }

    public static Msg player(int held, int locked) {
        return RecipeBookTarget.playerText(held, locked);
    }
}
