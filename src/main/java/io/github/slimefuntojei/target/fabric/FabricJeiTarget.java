// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 CaterMaoZi
package io.github.slimefuntojei.target.fabric;

import io.github.slimefuntojei.config.Msg;
import io.github.slimefuntojei.config.Settings;
import io.github.slimefuntojei.encode.CompiledPayload;
import io.github.slimefuntojei.encode.PayloadFormat;
import io.github.slimefuntojei.encode.SearchOptions;
import io.github.slimefuntojei.ids.IdTable;
import io.github.slimefuntojei.ids.IdTables;
import io.github.slimefuntojei.ids.Verified;
import io.github.slimefuntojei.model.LockView;
import io.github.slimefuntojei.net.ClientInfo;
import io.github.slimefuntojei.platform.ServerShape;
import io.github.slimefuntojei.sync.Generation;
import io.github.slimefuntojei.target.ClientTarget;
import io.github.slimefuntojei.target.Notes;
import io.github.slimefuntojei.target.Refresh;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.logging.Logger;

/**
 * JEI on Fabric (1.21.10+ with Fabric API's recipe sync): {@code fabric:recipe_sync} written immediately before every
 * {@code ClientboundUpdateRecipesPacket}. That satisfies every JEI Fabric start model: F-A starts on the payload,
 * F-B1/F-B2 on the next recipe update and F-B2 only counts a sync received since the previous update. A refresh swaps
 * the payload and, when JEI announced its channels, resends the last recipe update. Before that (Fabric registers the
 * channels only after it handled the login packet) the new view is kept as {@link Refresh#PENDING}: it goes with the
 * next recipe update, and the sync service refreshes again when the {@code jei:*} channels arrive. Payloads go only to
 * verified (protocol) pairs; ids are per client protocol (server registry or Via mapping).
 */
public final class FabricJeiTarget implements ClientTarget {

    public static final String ID = "fabric-jei";
    static final String STATE = "fabric-jei";

    /**
     * A built payload for one client protocol. {@code enchantments}: the client's enchantment registry keys in id order
     * when the payload uses search markers (for dumps), else empty.
     */
    record Built(CompiledPayload compiled, byte[] loginBytes, String idSource, String markers, List<String> enchantments) {
    }

    static final class State {
        /** What the next recipe update carries. */
        volatile byte[] bytes;
        /** What the client last received (written with a recipe update). */
        volatile byte[] delivered;
        volatile long sentAt;
    }

    private final Settings settings;
    private final Verified verified;
    private final Logger log;
    private final boolean proxyBlocked;
    private final int serverProtocol;
    private volatile Map<Integer, Built> active = Map.of();
    private volatile Map<Integer, String> unavailable = Map.of();
    private Map<Integer, Built> pending;
    private Map<Integer, String> pendingOff;
    private volatile Msg status = Notes.NOT_BUILT;
    private final Set<Integer> allowed;

    /** {@code proxyBlocked}: proxy mode without Via on this server and {@code network.proxy-without-backend-via: block}. */
    public FabricJeiTarget(Settings settings, Verified verified, Logger log, boolean proxyBlocked, int serverProtocol) {
        this.settings = settings;
        this.verified = verified;
        this.log = log;
        this.proxyBlocked = proxyBlocked;
        this.serverProtocol = serverProtocol;
        this.allowed = java.util.Collections.unmodifiableSortedSet(new TreeSet<>(computeAllowed()));
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public boolean enabled() {
        return settings.targets().fabricJei().enabled() && !proxyBlocked;
    }

    /** Client protocols this target may send to: verified (or all known with the unsafe override) ∩ configured. */
    public Set<Integer> allowedProtocols() {
        return allowed;
    }

    private Set<Integer> computeAllowed() {
        Set<Integer> base = new TreeSet<>();
        if (settings.targets().allowUnverifiedProtocols()) {
            for (int p = 700; p < 1000; p++) if (PayloadFormat.FABRIC_RECIPE_SYNC.supports(p)) base.add(p);
        } else {
            for (int p : verified.fabricJei()) if (PayloadFormat.FABRIC_RECIPE_SYNC.supports(p)) base.add(p);
        }
        return settings.targets().fabricJei().select(base);
    }

    @Override
    public Msg status() {
        if (!settings.targets().fabricJei().enabled()) return Notes.configOff("targets.fabric-jei.enabled");
        if (proxyBlocked) return Notes.PROXY_BLOCKED;
        return status;
    }

    @Override
    public Msg skipReason(ClientInfo c) {
        if (!enabled()) return Notes.TARGET_OFF;
        if (!c.syncAllowed) return Notes.NO_PERMISSION;
        if (c.bedrock()) return Notes.BEDROCK;
        if (!settings.targets().fabricJei().brandMatches(c.brand())) return Notes.brand(c.brand());
        if (!allowedProtocols().contains(c.protocol())) return Notes.protocolNotVerified(c.protocol());
        return null;
    }

    // ------------------------------------------------------------------ build

    @Override
    public void prepareAsync(Generation g) {
        Map<Integer, Built> out = new LinkedHashMap<>();
        Map<Integer, String> off = new LinkedHashMap<>();
        if (enabled()) {
            boolean unsafe = settings.targets().allowUnverifiedProtocols();
            SearchOptions search = new SearchOptions(settings.searchIndex().realResults());
            for (int proto : allowedProtocols()) {
                try {
                    IdTables.Result r = IdTables.forClient(proto, g.nativeIds, settings.network().maxViaSteps(),
                            verified.viaSteps(), unsafe);
                    if (r.table() == null) {
                        off.put(proto, r.reason());
                        continue;
                    }
                    IdTable ids = r.table();
                    String markers = "none";
                    if (!g.markers.isEmpty()) {
                        String problem = !unsafe && !verified.searchMarkers().contains(proto) ? "markers not verified for " + proto
                                : IdTables.markerOrderProblem(serverProtocol, proto);
                        if (problem == null) {
                            ids = ids.withEnchantments(g.markers);
                            markers = "on";
                        } else {
                            markers = "off (" + problem + ")";
                        }
                    }
                    CompiledPayload c = PayloadFormat.FABRIC_RECIPE_SYNC.compileWithin(g.set, ids, search, g.placeholders,
                            false, FabricSplit.budget(proto, settings.payload().maxBytes()));
                    byte[] login = c.assemble(g.login);
                    out.put(proto, new Built(c, login, ids.source(), markers, "on".equals(markers) ? g.enchantments : List.of()));
                    String line = String.format(Locale.ROOT,
                            "fabric-jei protocol %d (%s): %d recipes %s, detail %d, %d bytes for a new player (max %d), %d skipped, markers %s (%d results)",
                            proto, ids.source(), c.recipes(), c.counts(), c.detail().level(), login.length, c.worstCaseSize(),
                            c.skipped(), markers, c.markedResults());
                    g.line(line);
                    log.info(line);
                    if (c.skipped() > 0) log.info("fabric-jei protocol " + proto + " first skipped: "
                            + c.problems().subList(0, Math.min(5, c.problems().size())));
                    String lacks = PayloadNotes.machineWorkUnencodable(ID, proto, c);
                    if (lacks != null) log.info(lacks);
                    String copies = PayloadNotes.markerCopiesCut(ID, proto, c);
                    if (copies != null) {
                        g.line(copies);
                        log.info(copies);
                    }
                    String cut = PayloadNotes.machineWorkCut(ID, proto, c);
                    if (cut != null) {
                        g.line(cut);
                        log.warning(cut);
                    }
                } catch (RuntimeException | LinkageError ex) {
                    off.put(proto, ex.toString());
                }
            }
            for (Map.Entry<Integer, String> e : off.entrySet()) {
                String line = "fabric-jei protocol " + e.getKey() + ": no payload (" + e.getValue() + ")";
                g.line(line);
                log.info(line);
            }
        }
        synchronized (this) {
            pending = out;
            pendingOff = off;
        }
    }

    @Override
    public void activate(Generation g) {
        synchronized (this) {
            if (pending != null) {                        // sorted: status lists protocols in order
                active = java.util.Collections.unmodifiableMap(new java.util.TreeMap<>(pending));
                unavailable = java.util.Collections.unmodifiableMap(new java.util.TreeMap<>(pendingOff));
            }
            pending = null;
            pendingOff = null;
        }
        if (!enabled()) return;
        if (active.isEmpty()) {
            status = allowedProtocols().isEmpty() ? Notes.NO_VERIFIED_PROTOCOL : Notes.noPayload(unavailable);
        } else {
            List<Msg> parts = new ArrayList<>();
            parts.add(Notes.protocols(active.keySet()));
            if (!unavailable.isEmpty()) parts.add(Notes.unavailable(unavailable.keySet()));
            parts.addAll(PayloadNotes.machineWorkStatus(compiled(active)));
            status = Msg.join(parts);
        }
    }

    static Map<Integer, CompiledPayload> compiled(Map<Integer, Built> built) {
        Map<Integer, CompiledPayload> out = new java.util.TreeMap<>();
        for (Map.Entry<Integer, Built> e : built.entrySet()) out.put(e.getKey(), e.getValue().compiled());
        return out;
    }

    @Override
    public Msg playerStatus(ClientInfo c) {
        Built b = active.get(c.protocol());
        if (b == null) {
            String why = unavailable.get(c.protocol());
            return why == null ? Notes.NOT_BUILT : Notes.noPayload(Map.of(c.protocol(), why));
        }
        boolean jei = c.player() == null || jeiPresent(c.player());
        return PayloadNotes.player(c.protocol(), b.compiled(), b.markers(), sentBytes(c), pendingNote(c, jei));
    }

    /**
     * Notes on what the client does not have yet: a newer view waiting for the next recipe update, or (no {@code jei:*}
     * channel announced) for JEI's channels; without any JEI channel the client most likely has no JEI at all.
     */
    static List<Msg> pendingNote(ClientInfo c, boolean jeiPresent) {
        State st = c.stateOrNull(STATE);
        boolean newer = st != null && st.bytes != null && st.delivered != null && !Arrays.equals(st.bytes, st.delivered);
        List<Msg> out = new ArrayList<>(1);
        if (!jeiPresent) out.add(newer ? Msg.of("detail.waiting-jei-newer", "bytes", st.bytes.length) : Msg.of("detail.no-jei-channels"));
        else if (newer) out.add(Msg.of("detail.pending", "bytes", st.bytes.length));
        return out;
    }

    // ------------------------------------------------------------------ netty

    @Override
    public List<Object> beforeRecipes(ClientInfo c, boolean first) {
        if (skipReason(c) != null) return List.of();
        Built b = active.get(c.protocol());
        if (b == null) return List.of();
        State st = c.state(STATE, State::new);
        byte[] bytes = forRecipeUpdate(st, b.loginBytes());
        try {
            List<Object> packets = new ArrayList<>();
            for (FabricSplit.Part part : FabricSplit.frame(c.protocol(), bytes, settings.payload().maxBytes())) {
                packets.add(ServerShape.get().customPayload(part.channel(), part.bytes()));
            }
            return packets;
        } catch (ReflectiveOperationException ex) {
            st.delivered = null;
            return List.of();
        }
    }

    // ------------------------------------------------------------------ refresh

    @Override
    public Refresh refresh(Player p, ClientInfo c, LockView locks, boolean force) {
        if (skipReason(c) != null) return Refresh.SKIPPED;
        Built b = active.get(c.protocol());
        if (b == null) return Refresh.SKIPPED;
        byte[] bytes = b.compiled().assemble(locks);
        if (bytes.length > FabricSplit.budget(c.protocol(), settings.payload().maxBytes())) {
            log.warning("fabric-jei payload of " + bytes.length + " bytes exceeds payload.max-bytes; not sent to " + p.getName());
            return Refresh.FAILED;
        }
        State st = c.state(STATE, State::new);
        Refresh d = decide(st, bytes, force, jeiPresent(p));
        if (d != Refresh.SENT) return d;
        st.sentAt = System.currentTimeMillis();
        boolean ok = c.resendRecipes(() -> {
            try {
                return ServerShape.get().freshUpdateRecipes();
            } catch (ReflectiveOperationException ex) {
                return null;
            }
        });
        if (ok) st.delivered = bytes;                      // the resend writes st.bytes (this view, or a newer one)
        if (ok && settings.debug()) log.info("fabric-jei refresh for " + p.getName() + " (" + bytes.length + " bytes)");
        return ok ? Refresh.SENT : Refresh.FAILED;
    }

    /** The bytes the recipe update being written carries (the stored view, else the login view); now delivered. */
    static byte[] forRecipeUpdate(State st, byte[] login) {
        byte[] bytes = st.bytes;
        if (bytes == null) {
            bytes = login;
            st.bytes = bytes;
        }
        st.delivered = bytes;
        return bytes;
    }

    /**
     * What a refresh to {@code bytes} does: UNCHANGED when the client already received exactly these bytes; else they
     * become what the next recipe update carries, and the refresh is SENT now (a recipe update is resent) or, while JEI
     * has not announced its channels, PENDING (the sync service tries again; a recipe update meanwhile carries them).
     */
    static Refresh decide(State st, byte[] bytes, boolean force, boolean jeiPresent) {
        if (!force && Arrays.equals(bytes, st.delivered)) {
            st.bytes = bytes;
            return Refresh.UNCHANGED;
        }
        st.bytes = bytes;
        if (!force && !jeiPresent) return Refresh.PENDING;
        return Refresh.SENT;
    }

    /** JEI announced its play channels (Fabric registers receivers about one round trip after login). */
    static boolean jeiPresent(Player p) {
        try {
            for (String ch : p.getListeningPluginChannels()) if (ch.startsWith("jei:")) return true;
        } catch (RuntimeException ignored) {
            // unknown: treat as present
            return true;
        }
        return false;
    }

    /** Size of the payload this client last received (0 = none). */
    public int sentBytes(ClientInfo c) {
        State st = c.stateOrNull(STATE);
        return st == null || st.delivered == null ? 0 : st.delivered.length;
    }

    @Override
    public Dump dump(int protocol, LockView locks) {
        Built b = active.get(protocol);
        if (b == null) return null;
        byte[] bytes = b.compiled().assemble(locks);
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("target", ID);
        meta.put("channel", PayloadFormat.FABRIC_RECIPE_SYNC.channel());
        meta.put("clientProtocol", protocol);
        meta.put("serverProtocol", serverProtocol);
        meta.put("idSource", b.idSource());
        meta.put("detail", b.compiled().detail().level());
        meta.put("recipes", b.compiled().recipes());
        meta.put("skipped", b.compiled().skipped());
        meta.put("counts", b.compiled().counts());
        meta.put("markers", b.markers());
        meta.put("markedResults", b.compiled().markedResults());
        PayloadNotes.dumpMeta(meta, b.compiled());
        if (!b.enchantments().isEmpty()) {
            // decode with: tools/harness/client/run.sh … --pack <world>/datapacks/slimefuntojei_index <this .bin>
            meta.put("markerPack", "<world>/datapacks/slimefuntojei_index");
            meta.put("enchantments", b.enchantments());
        }
        return new Dump(PayloadFormat.FABRIC_RECIPE_SYNC.channel(), bytes, meta);
    }

    public Map<Integer, Built> active() {
        return active;
    }
}
