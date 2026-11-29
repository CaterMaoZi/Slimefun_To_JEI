// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.target.neoforge;

import io.github.slimefuntojei.config.Lang;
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
import io.github.slimefuntojei.platform.Nms;
import io.github.slimefuntojei.platform.ServerShape;
import io.github.slimefuntojei.sync.Generation;
import io.github.slimefuntojei.target.ClientTarget;
import io.github.slimefuntojei.target.Notes;
import io.github.slimefuntojei.target.Refresh;
import io.github.slimefuntojei.target.fabric.PayloadNotes;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * JEI on NeoForge (1.21.4+ / NeoForge 21.4+): {@code neoforge:recipe_content} written immediately before <b>and</b>
 * immediately after every {@code ClientboundUpdateRecipesPacket} (docs/DESIGN.md §4.8.1, research loaders-jei §4.4).
 * A NeoForge client on a non-NeoForge server fires an <i>empty</i> {@code RecipesReceivedEvent} for every vanilla recipe
 * update; the copy before starts JEI with our recipes, the copy after restores them on every JEI start model
 * (N-0, N-1, N-2a, N-2b). New builds (N-2b) still print one "server does not provide recipes" line per login; players
 * are told once that it can be ignored ({@code hints.neoforge-sync-warning}).
 *
 * <p>Before configuration ends, NeoForge clients get a {@code minecraft:register} with the JEI channels this server
 * listens on ({@code targets.neoforge-jei.config-phase-register}), so new JEI builds wait for our recipes at login.
 * A refresh (research, permissions, rebuild) sends the payload followed by a fresh {@code ClientboundUpdateTagsPacket}:
 * N-1 restarts on tags + recipes, N-2 on the payload alone. 1.21.4 clients (only N-0 builds exist) and, unless
 * {@code refresh-protocol-770} is set, 1.21.5 clients are never refreshed live, because N-0 clears its synced recipes
 * on every restart; for them the newest view is remembered and sent at their next login.
 *
 * <p>Bytes go only to verified client protocols ({@code compat/verified.yml: neoforge-jei}); numeric item and
 * component ids are the client's (server registry or Via mapping), recipe serializer and type ids come from
 * {@code encode.NeoForgeTables}. Ingredients are plain item lists: names appear on results, and a locked recipe shows
 * plain black wool plus the "Recipe locked" line under the result name.
 */
public final class NeoForgeJeiTarget implements ClientTarget {

    public static final String ID = "neoforge-jei";
    static final String STATE = "neoforge-jei";
    static final String REGISTER = "minecraft:register";
    /** Lowest protocol whose JEI builds can print the sync warning (1.21.11, JEI 27.38+). */
    static final int WARNING_PROTOCOL = 774;
    /** Remembered lock views of players that cannot be refreshed live (bounded). */
    static final int MAX_REMEMBERED = 4096;
    /** {@link ClientInfo#firstOnConnection} key of the sync-warning hint. */
    static final String HINT_KEY = "neoforge-jei:sync-warning-hint";

    /**
     * A built payload for one client protocol. {@code enchantments}: the client's enchantment registry keys in id order
     * when the payload uses search markers (for dumps), else empty.
     */
    public record Built(CompiledPayload compiled, byte[] loginBytes, String idSource, String markers, boolean named,
                        List<String> enchantments) {
    }

    static final class State {
        /** What the next recipe update (or, for login-only versions, the next login) carries. */
        volatile byte[] bytes;
        /** What the client last received. */
        volatile byte[] delivered;
        volatile long sentAt;
        volatile int refreshes;
    }

    private final Settings settings;
    private final Settings.NeoForgeJei cfg;
    private final Verified verified;
    private final Lang lang;
    private final Logger log;
    private final boolean proxyBlocked;
    private final int serverProtocol;
    private final Set<Integer> allowed;
    private final TagsPacket tags;
    private final String tagsProblem;
    private volatile Map<Integer, Built> active = Map.of();
    private volatile Map<Integer, String> unavailable = Map.of();
    private Map<Integer, Built> pending;
    private Map<Integer, String> pendingOff;
    private volatile Set<String> lockKeys = Set.of();
    private volatile byte[] registerBytes;
    private volatile List<String> registerChannels = List.of();
    private volatile Msg status = Notes.NOT_BUILT;
    private final Map<UUID, Set<String>> remembered = new ConcurrentHashMap<>();

    /** {@code proxyBlocked}: proxy mode without Via on this server and {@code network.proxy-without-backend-via: block}. */
    public NeoForgeJeiTarget(Settings settings, Verified verified, Lang lang, Logger log, boolean proxyBlocked, int serverProtocol) {
        this.settings = settings;
        this.cfg = settings.targets().neoforgeJei();
        this.verified = verified;
        this.lang = lang;
        this.log = log;
        this.proxyBlocked = proxyBlocked;
        this.serverProtocol = serverProtocol;
        this.allowed = Collections.unmodifiableSortedSet(new TreeSet<>(computeAllowed()));
        TagsPacket t = null;
        String why = null;
        if (cfg.target().enabled()) {
            try {
                t = new TagsPacket();
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
                why = Nms.describe(ex);
            }
        }
        tags = t;
        tagsProblem = why;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public boolean enabled() {
        return cfg.target().enabled() && !proxyBlocked;
    }

    /** Client protocols this target may send to: verified (or every encodable one with the unsafe override) ∩ configured. */
    public Set<Integer> allowedProtocols() {
        return allowed;
    }

    private Set<Integer> computeAllowed() {
        Set<Integer> base = new TreeSet<>();
        if (settings.targets().allowUnverifiedProtocols()) {
            for (int p = 700; p < 1000; p++) if (PayloadFormat.NEOFORGE_RECIPE_CONTENT.supports(p)) base.add(p);
        } else {
            for (int p : verified.neoforgeJei()) if (PayloadFormat.NEOFORGE_RECIPE_CONTENT.supports(p)) base.add(p);
        }
        return cfg.target().select(base);
    }

    /**
     * Named ingredients ({@code neoforge:components} custom ingredients) for {@code protocol}. Not available in this
     * build: the encoding needs the client's ingredient-type registry id, which depends on the client's other mods, and
     * cannot be proven offline without a NeoForge runtime. Plain items are always used; the setting is reported.
     */
    boolean named(int protocol) {
        return false;
    }

    /** Live refresh possible for this protocol (N-0 builds clear their recipes on every restart). */
    boolean refreshable(int protocol) {
        if (protocol <= 769) return false;
        return protocol != 770 || cfg.refreshProtocol770();
    }

    @Override
    public Msg status() {
        if (!cfg.target().enabled()) return Notes.configOff("targets.neoforge-jei.enabled");
        if (proxyBlocked) return Notes.PROXY_BLOCKED;
        return status;
    }

    @Override
    public Msg skipReason(ClientInfo c) {
        if (!enabled()) return Notes.TARGET_OFF;
        if (!c.syncAllowed) return Notes.NO_PERMISSION;
        if (c.bedrock()) return Notes.BEDROCK;
        if (!cfg.target().brandMatches(c.brand())) return Notes.brand(c.brand());
        if (!allowedProtocols().contains(c.protocol())) {
            if (c.protocol() > 0 && c.protocol() < io.github.slimefuntojei.encode.NeoForgeTables.MIN_PROTOCOL) {
                return Msg.of("reason.neoforge-legacy", "protocol", c.protocol());
            }
            return Notes.protocolNotVerified(c.protocol());
        }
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
                    boolean named = named(proto);
                    CompiledPayload c = PayloadFormat.NEOFORGE_RECIPE_CONTENT.compileWithin(g.set, ids, search, g.placeholders,
                            named, settings.payload().maxBytes());
                    byte[] login = c.assemble(g.login);
                    out.put(proto, new Built(c, login, ids.source(), markers, named, "on".equals(markers) ? g.enchantments : List.of()));
                    String line = String.format(Locale.ROOT,
                            "neoforge-jei protocol %d (%s): %d recipes %s, detail %d, %d bytes per copy for a new player (max %d), "
                                    + "%d skipped, ingredients %s, markers %s (%d results)%s",
                            proto, ids.source(), c.recipes(), c.counts(), c.detail().level(), login.length, c.worstCaseSize(),
                            c.skipped(), named ? "named" : "plain", markers, c.markedResults(),
                            refreshable(proto) ? "" : ", no live refresh (new data at the next login)");
                    g.line(line);
                    log.info(line);
                    if (c.skipped() > 0) log.info("neoforge-jei protocol " + proto + " first skipped: "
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
                String line = "neoforge-jei protocol " + e.getKey() + ": no payload (" + e.getValue() + ")";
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
                active = Collections.unmodifiableMap(new TreeMap<>(pending));
                unavailable = Collections.unmodifiableMap(new TreeMap<>(pendingOff));
                lockKeys = g.lockKeys;
                remembered.clear();                       // lock keys of the old generation
            }
            pending = null;
            pendingOff = null;
        }
        if (!enabled()) return;
        try {
            List<String> ch = ConfigRegister.jeiChannels(org.bukkit.Bukkit.getMessenger().getIncomingChannels());
            registerChannels = ch;
            registerBytes = ConfigRegister.payload(ch);
        } catch (RuntimeException | LinkageError ex) {
            registerChannels = List.of();
            registerBytes = null;
        }
        List<Msg> s = new ArrayList<>();
        if (active.isEmpty()) {
            s.add(allowedProtocols().isEmpty() ? Notes.NO_VERIFIED_PROTOCOL : Notes.noPayload(unavailable));
        } else {
            s.add(Notes.protocols(active.keySet()));
            if (!unavailable.isEmpty()) s.add(Notes.unavailable(unavailable.keySet()));
            Map<Integer, CompiledPayload> compiled = new TreeMap<>();
            for (Map.Entry<Integer, Built> e : active.entrySet()) compiled.put(e.getKey(), e.getValue().compiled());
            s.addAll(PayloadNotes.machineWorkStatus(compiled));
            List<Integer> loginOnly = new ArrayList<>();
            for (int p : active.keySet()) if (!refreshable(p)) loginOnly.add(p);
            if (!loginOnly.isEmpty()) s.add(Msg.of("detail.neo-login-only", "protocols", loginOnly));
        }
        if (tags == null) s.add(Msg.of("detail.neo-no-refresh", "reason", Msg.raw(tagsProblem)));
        if (cfg.namedIngredients()) s.add(Msg.of("detail.neo-named-unavailable"));
        if (cfg.configPhaseRegister()) {
            s.add(registerBytes == null ? Msg.of("detail.neo-no-channels")
                    : Msg.of("detail.neo-channels", "count", registerChannels.size()));
        }
        status = Msg.join(s);
    }

    // ------------------------------------------------------------------ netty

    @Override
    public List<Object> configEnd(ClientInfo c) {
        if (!enabled() || !cfg.configPhaseRegister()) return List.of();
        byte[] reg = registerBytes;
        if (reg == null || c.bedrock() || !cfg.target().brandMatches(c.brand())) return List.of();
        if (!active.containsKey(c.protocol())) return List.of();   // nothing will be sent to this client version
        try {
            return List.of(ServerShape.get().customPayload(REGISTER, reg));
        } catch (ReflectiveOperationException ex) {
            return List.of();
        }
    }

    @Override
    public List<Object> beforeRecipes(ClientInfo c, boolean first) {
        return payload(c);
    }

    @Override
    public List<Object> afterRecipes(ClientInfo c, boolean first) {
        return payload(c);
    }

    /** The current bytes of this connection as a fresh packet (Netty thread; also used before the first refresh). */
    private List<Object> payload(ClientInfo c) {
        if (skipReason(c) != null) return List.of();
        Built b = active.get(c.protocol());
        if (b == null) return List.of();
        State st = c.state(STATE, State::new);
        byte[] bytes = st.bytes;
        if (bytes == null) {
            bytes = loginBytes(c, b);
            st.bytes = bytes;
        }
        try {
            List<Object> out = List.of(ServerShape.get().customPayload(PayloadFormat.NEOFORGE_RECIPE_CONTENT.channel(), bytes));
            st.delivered = bytes;
            return out;
        } catch (ReflectiveOperationException ex) {
            return List.of();
        }
    }

    /** Login bytes: the "before profile" view, or the remembered view of a player that cannot be refreshed live. */
    private byte[] loginBytes(ClientInfo c, Built b) {
        UUID id = c.uuid();
        Set<String> locked = id == null || refreshable(c.protocol()) ? null : remembered.get(id);
        if (locked == null) return b.loginBytes();
        byte[] bytes = b.compiled().assemble(LockView.of(locked));
        return bytes.length <= settings.payload().maxBytes() ? bytes : b.loginBytes();
    }

    // ------------------------------------------------------------------ refresh

    @Override
    public Refresh refresh(Player p, ClientInfo c, LockView locks, boolean force) {
        if (skipReason(c) != null) return Refresh.SKIPPED;
        Built b = active.get(c.protocol());
        if (b == null) return Refresh.SKIPPED;
        State st = c.state(STATE, State::new);
        hint(p, c);
        byte[] bytes = b.compiled().assemble(locks);
        if (bytes.length > settings.payload().maxBytes()) {
            log.warning("neoforge-jei payload of " + bytes.length + " bytes exceeds payload.max-bytes; not sent to " + p.getName());
            return Refresh.FAILED;
        }
        if (!refreshable(c.protocol())) {                // login only: remembered for the next login
            if (!force && Arrays.equals(bytes, st.bytes)) return Refresh.UNCHANGED;
            st.bytes = bytes;
            remember(p.getUniqueId(), locks);
            return Refresh.STORED;
        }
        if (!force && Arrays.equals(bytes, st.delivered)) {
            st.bytes = bytes;
            return Refresh.UNCHANGED;
        }
        st.bytes = bytes;                                  // the next recipe update carries it in any case
        if (tags == null) return Refresh.STORED;
        // NeoForge clients announce their play channels at the end of configuration; one that registers in play is
        // refreshed again by the sync service when its jei:* channels arrive
        if (!force && !jeiMaybePresent(p)) return Refresh.PENDING;
        try {
            Object payload = ServerShape.get().customPayload(PayloadFormat.NEOFORGE_RECIPE_CONTENT.channel(), bytes);
            c.write(List.of(payload, tags.fresh()));
        } catch (ReflectiveOperationException | RuntimeException ex) {
            log.warning("neoforge-jei refresh for " + p.getName() + " failed: " + Nms.describe(ex));
            return Refresh.FAILED;
        }
        st.delivered = bytes;
        st.sentAt = System.currentTimeMillis();
        st.refreshes++;
        if (settings.debug()) log.info("neoforge-jei refresh for " + p.getName() + " (" + bytes.length + " bytes + tags)");
        return Refresh.SENT;
    }

    private void remember(UUID id, LockView locks) {
        Set<String> locked = new HashSet<>();
        for (String k : lockKeys) if (locks.locked(k)) locked.add(k);
        if (remembered.size() >= MAX_REMEMBERED && !remembered.containsKey(id)) {
            var it = remembered.keySet().iterator();
            if (it.hasNext()) {
                it.next();
                it.remove();
            }
        }
        remembered.put(id, Set.copyOf(locked));
    }

    /**
     * One chat line per login for NeoForge clients whose JEI build may print the sync warning. Claimed on the connection
     * ({@link ClientInfo#firstOnConnection}), so the refreshes after {@code /slimefuntojei reload} or a rebuild, which
     * start with fresh target state, do not repeat it.
     */
    private void hint(Player p, ClientInfo c) {
        if (!settings.hints().neoforgeSyncWarning() || c.protocol() < WARNING_PROTOCOL) return;
        if (!jeiKnownPresent(p)) return;
        if (!c.firstOnConnection(HINT_KEY)) return;
        try {
            lang.send(p, "hint.neoforge-sync-warning");
        } catch (RuntimeException ex) {
            log.fine("hint not sent: " + ex);
        }
    }

    /**
     * False only when the client announced its own play channels and none is JEI's. NeoForge announces them at the end
     * of configuration; if the server did not keep that list (unknown = empty, or only channels other plugins announce
     * for the client, such as ViaVersion's {@code vv:*}) a refresh is sent anyway: it costs one payload, and a NeoForge
     * client without JEI just stores it.
     */
    static boolean jeiMaybePresent(Player p) {
        try {
            Set<String> ch = p.getListeningPluginChannels();
            boolean own = false;
            for (String s : ch) {
                if (s.startsWith("jei:")) return true;
                if (!s.startsWith("vv:")) own = true;
            }
            return !own;
        } catch (RuntimeException ex) {
            return true;
        }
    }

    /** The client announced a JEI channel. */
    static boolean jeiKnownPresent(Player p) {
        try {
            for (String s : p.getListeningPluginChannels()) if (s.startsWith("jei:")) return true;
        } catch (RuntimeException ignored) {
            // unknown
        }
        return false;
    }

    /** Size of the payload this client last received (0 = none). */
    public int sentBytes(ClientInfo c) {
        State st = c.stateOrNull(STATE);
        return st == null || st.delivered == null ? 0 : st.delivered.length;
    }

    @Override
    public Msg playerStatus(ClientInfo c) {
        Built b = active.get(c.protocol());
        if (b == null) {
            String why = unavailable.get(c.protocol());
            return why == null ? Notes.NOT_BUILT : Notes.noPayload(Map.of(c.protocol(), why));
        }
        State st = c.stateOrNull(STATE);
        boolean newer = st != null && st.bytes != null && st.delivered != null && !Arrays.equals(st.bytes, st.delivered);
        List<Msg> extra = new ArrayList<>(1);
        if (!refreshable(c.protocol())) {
            extra.add(newer ? Msg.of("detail.login-only-newer", "bytes", st.bytes.length) : Msg.of("detail.login-only"));
        } else if (newer) {
            extra.add(Msg.of("detail.pending", "bytes", st.bytes.length));
        }
        return PayloadNotes.player(c.protocol(), b.compiled(), b.markers(), sentBytes(c), extra);
    }

    @Override
    public Dump dump(int protocol, LockView locks) {
        Built b = active.get(protocol);
        if (b == null) return null;
        byte[] bytes = b.compiled().assemble(locks);
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("target", ID);
        meta.put("channel", PayloadFormat.NEOFORGE_RECIPE_CONTENT.channel());
        meta.put("clientProtocol", protocol);
        meta.put("serverProtocol", serverProtocol);
        meta.put("idSource", b.idSource());
        meta.put("detail", b.compiled().detail().level());
        meta.put("recipes", b.compiled().recipes());
        meta.put("skipped", b.compiled().skipped());
        meta.put("counts", b.compiled().counts());
        meta.put("ingredients", b.named() ? "named" : "plain");
        meta.put("markers", b.markers());
        meta.put("markedResults", b.compiled().markedResults());
        PayloadNotes.dumpMeta(meta, b.compiled());
        meta.put("liveRefresh", refreshable(protocol));
        if (!b.enchantments().isEmpty()) {
            // decode with: harness/neoforge/run.sh <version> … --pack <world>/datapacks/slimefuntojei_index <this .bin>
            meta.put("markerPack", "<world>/datapacks/slimefuntojei_index");
            meta.put("enchantments", b.enchantments());
        }
        return new Dump(PayloadFormat.NEOFORGE_RECIPE_CONTENT.channel(), bytes, meta);
    }

    public Map<Integer, Built> active() {
        return active;
    }

    /** Channels announced in the configuration phase (for the status / player commands). */
    public List<String> registerChannels() {
        return new ArrayList<>(registerChannels);
    }
}
