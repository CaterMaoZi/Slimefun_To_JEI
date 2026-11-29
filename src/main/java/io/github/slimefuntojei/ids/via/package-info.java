// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
/**
 * The only package that links ViaVersion API types. Loaded only when ViaVersion is enabled; every entry point catches
 * {@link java.lang.LinkageError} so an incompatible Via version disables cross-version payloads instead of the plugin.
 */
package io.github.slimefuntojei.ids.via;
