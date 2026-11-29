// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.net;

/** Connections for tests outside this package. */
public final class TestClients {

    private TestClients() {
    }

    /** An identified Fabric client of {@code protocol} without a channel or player. */
    public static ClientInfo fabric(int protocol) {
        ClientInfo c = new ClientInfo(null, null);
        c.loader = Loader.FABRIC;
        c.brand = "fabric";
        c.protocol = protocol;
        c.identified = true;
        return c;
    }
}
