// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
/**
 * REI (Roughly Enough Items) on Fabric, NeoForge and — through ViaBackwards — Forge: the empty display sync that keeps
 * REI 18.0.815 / 21.11.816 / 26.x from dropping recipe-book entries ({@link io.github.slimefuntojei.target.rei.ReiPackets}),
 * display-only copies of the server recipes a player has not discovered and of every recipe whose result has a search
 * marker ({@link io.github.slimefuntojei.target.rei.ReiBook}), and the recipe-book resend after another target restarted
 * the client's viewer ({@link io.github.slimefuntojei.target.rei.ReiTarget}). No REI channel is ever registered.
 */
package io.github.slimefuntojei.target.rei;
