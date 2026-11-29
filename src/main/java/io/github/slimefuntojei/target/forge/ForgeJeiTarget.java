// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.target.forge;

import io.github.slimefuntojei.config.Msg;
import io.github.slimefuntojei.config.Settings;
import io.github.slimefuntojei.net.ClientInfo;
import io.github.slimefuntojei.net.Loader;
import io.github.slimefuntojei.target.ClientTarget;
import io.github.slimefuntojei.target.Notes;

import java.util.ArrayList;
import java.util.List;

/**
 * JEI on (Minecraft)Forge. There is no Forge recipe payload: JEI exists for Forge only up to 1.21.1, and Forge itself
 * never got a recipe sync channel (checked up to Forge 66 / 26.3). On a 1.21.2+ server a Forge client therefore joins
 * through ViaBackwards, which rebuilds the old full recipe list from the player's recipe book; the
 * {@code recipe-book} target's display-only entries become JEI recipes there (docs/DESIGN.md §2, §3.2 "L").
 * This target sends nothing itself; it reports per client what applies:
 *
 * <ul>
 *   <li>recipes: through the recipe book (needs {@code targets.recipe-book.enabled} and ViaBackwards on this server);</li>
 *   <li>"+": 1.20.2 – 1.20.4 (JEI 16.x/17.x) on {@code jei:channel}, 1.20.5 – 1.21.1 (JEI 18.x/19.x) on the ten
 *   {@code jei:*} ids (all announced: Forge 52 requires every child id); 1.20.1 (Forge 47) has no "+": JEI trusts only
 *   the FML login handshake there. The transfer service registers every family.</li>
 * </ul>
 */
public final class ForgeJeiTarget implements ClientTarget {

    public static final String ID = "forge-jei";
    /** First protocol without any Forge JEI build (1.21.2). */
    static final int NO_JEI_FROM = 768;

    private final Settings settings;
    private final int serverProtocol;
    private final java.util.function.BooleanSupplier viaBackwards;

    public ForgeJeiTarget(Settings settings, int serverProtocol, java.util.function.BooleanSupplier viaBackwards) {
        this.settings = settings;
        this.serverProtocol = serverProtocol;
        this.viaBackwards = viaBackwards;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public boolean enabled() {
        return settings.targets().recipeBook().enabled();
    }

    @Override
    public Msg status() {
        if (!enabled()) return Msg.of("detail.forge-off");
        List<Msg> s = new ArrayList<>(3);
        s.add(Msg.of("detail.forge-on"));
        if (!viaBackwards.getAsBoolean()) s.add(Msg.of("detail.forge-no-viabackwards"));
        s.add(settings.transfer().enabled() ? Msg.of("detail.forge-transfer") : Msg.of("detail.forge-transfer-off"));
        return Msg.join(s);
    }

    @Override
    public Msg skipReason(ClientInfo c) {
        if (c.loader() != Loader.FORGE) return Msg.of("reason.not-forge");
        if (!enabled()) return Notes.TARGET_OFF;
        if (!c.syncAllowed) return Notes.NO_PERMISSION;
        if (c.protocol() >= NO_JEI_FROM) return Msg.of("reason.forge-no-jei", "protocol", c.protocol());
        if (c.protocol() > 0 && c.protocol() >= serverProtocol) return Msg.of("reason.forge-not-older");
        return null;
    }
}
