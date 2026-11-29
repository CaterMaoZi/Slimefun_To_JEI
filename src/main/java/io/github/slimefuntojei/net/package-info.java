// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
/**
 * Netty side: the per-connection handler that writes payloads around {@code ClientboundUpdateRecipesPacket}, notices
 * recipe-book resets and answers clicks on display-only recipe-book entries; client detection (brand, protocol, channels).
 */
package io.github.slimefuntojei.net;
