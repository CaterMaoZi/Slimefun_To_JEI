// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.net;

import io.netty.channel.embedded.EmbeddedChannel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** R1B-N3: something done once per login stays done when a reload attaches a new ClientInfo to the same connection. */
class ClientInfoTest {

    @Test
    void onceClaimsLiveOnTheConnection() {
        EmbeddedChannel ch = new EmbeddedChannel();
        ClientInfo login = new ClientInfo(null, ch);
        assertTrue(login.firstOnConnection("hint"));
        assertFalse(login.firstOnConnection("hint"));
        ClientInfo afterReload = new ClientInfo(null, ch);          // /slimefuntojei reload: new tap, same connection
        assertFalse(afterReload.firstOnConnection("hint"), "no second hint after a reload");
        assertTrue(afterReload.firstOnConnection("other"), "keys are separate");
        ClientInfo nextLogin = new ClientInfo(null, new EmbeddedChannel());
        assertTrue(nextLogin.firstOnConnection("hint"), "a new connection (the next login) starts fresh");
        ClientInfo noChannel = new ClientInfo(null, null);
        assertTrue(noChannel.firstOnConnection("hint"));
        assertFalse(noChannel.firstOnConnection("hint"));
        ch.finishAndReleaseAll();
    }
}
