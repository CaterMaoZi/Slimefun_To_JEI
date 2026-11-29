// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.model;

import java.util.UUID;

/** Player head texture: the {@code textures} property (and its optional signature), sent as a partial profile. */
public record Profile(UUID id, String textures, String signature) {
}
