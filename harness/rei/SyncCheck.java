// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package harness.rei;

import io.github.slimefuntojei.target.rei.ReiPackets;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import java.io.PrintStream;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.ToIntFunction;

/**
 * Offline proof of the REI display-sync switch on one client version: the plugin's
 * {@link ReiPackets#emptyDisplaySync()} written as Paper writes a custom payload (identifier + raw bytes), then read by
 * that version's real codecs, both ways a client can see it:
 * <ol>
 *   <li><b>client without REI</b>: the vanilla {@code ClientboundCustomPayloadPacket.GAMEPLAY_STREAM_CODEC} turns the
 *   unknown channel into a {@code DiscardedPayload} and consumes the body (nothing else happens);</li>
 *   <li><b>client with REI</b>: a payload codec with the channel registered the way Architectury 12+ registers every REI
 *   payload ({@code BufCustomPacketPayload} = {@code ByteBufCodecs.BYTE_ARRAY}), the {@code SplitPacketTransformer}
 *   header, and REI's {@code DisplaySyncPacket.STREAM_CODEC} (rebuilt from the decompiled source with the version's own
 *   {@code ByteBufCodecs.idMapper}, {@code ByIdMap.continuous(…, ZERO)}, {@code ByteBufCodecs.collection}, {@code LONG}
 *   and {@code StreamCodec.composite}): SET, no displays, version 0, every byte consumed;</li>
 *   <li><b>byte identity</b>: REI's encode path ({@code DisplaySyncPacket(SET, [], 0)} → transformer → byte array) with
 *   the same codecs produces exactly the plugin's 12 bytes.</li>
 * </ol>
 * REI and Architectury are never executed (only their framing, transcribed); the Mojang classes are the official server
 * jar of the client version (identical network codecs), obfuscated 1.21.x jars are called through Mojang's published
 * mapping file.
 *
 * <pre>SyncCheck &lt;label&gt; [mapping.txt]</pre>
 */
public final class SyncCheck {

    static final PrintStream OUT = new PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.out), true, StandardCharsets.UTF_8);
    static int failures;
    static Names n;

    static void check(boolean ok, String what) {
        OUT.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) failures++;
    }

    /** Transcribed {@code DisplaySyncPacket.SyncType}. */
    enum SyncType { APPEND, SET }

    /** Decoded {@code DisplaySyncPacket}. */
    record Sync(SyncType type, Collection<?> displays, long version) {
    }

    public static void main(String[] args) throws Exception {
        String label = args[0];
        ClassLoader cl = SyncCheck.class.getClassLoader();
        n = args.length > 1 ? Names.proguard(cl, Path.of(args[1])) : Names.identity(cl);
        int protocol = -1;
        try {
            n.method("net.minecraft.SharedConstants", "tryDetectVersion").invoke(null);
            n.method("net.minecraft.server.Bootstrap", "bootStrap").invoke(null);
            protocol = (int) n.method("net.minecraft.SharedConstants", "getProtocolVersion").invoke(null);
            OUT.println("Minecraft " + label + " protocol " + protocol + (args.length > 1 ? " (obfuscated, Mojang mappings)" : ""));
            run();
        } catch (Throwable t) {
            t.printStackTrace(OUT);
            failures++;
        }
        OUT.println(failures == 0 ? "SYNC OK protocol " + protocol : "SYNC FAILED " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    static String idClass() {
        try {
            n.cls("net.minecraft.resources.Identifier");
            return "net.minecraft.resources.Identifier";
        } catch (ClassNotFoundException ex) {
            return "net.minecraft.resources.ResourceLocation";
        }
    }

    static void run() throws Exception {
        String idc = idClass();
        Object access = n.method("net.minecraft.core.RegistryAccess", "fromRegistryOfRegistries", "net.minecraft.core.Registry")
                .invoke(null, n.staticField("net.minecraft.core.registries.BuiltInRegistries", "REGISTRY"));
        Object id = n.method(idc, "parse", "java.lang.String").invoke(null, ReiPackets.SYNC_DISPLAYS);
        byte[] data = ReiPackets.emptyDisplaySync();
        OUT.println("payload " + HexFormat.ofDelimiter(" ").formatHex(data) + " on " + id);

        // ---- server side: what Paper's DiscardedPayload(id, data) codec writes after the packet id
        Object out = buf(Unpooled.buffer(), access);
        String writeId = idc.endsWith("Identifier") ? "writeIdentifier" : "writeResourceLocation";
        n.method("net.minecraft.network.FriendlyByteBuf", writeId, idc).invoke(out, id);
        ((ByteBuf) out).writeBytes(data);
        byte[] body = new byte[((ByteBuf) out).readableBytes()];
        ((ByteBuf) out).readBytes(body);

        // ---- 1. vanilla client (no REI): unknown channel -> DiscardedPayload, body consumed
        Object gameplay = n.staticField("net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket", "GAMEPLAY_STREAM_CODEC");
        Object in = buf(Unpooled.wrappedBuffer(body), access);
        Object packet = decode(gameplay, in);
        Object payload = n.method("net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket", "payload").invoke(packet);
        boolean discarded = n.named(payload.getClass()).equals("net.minecraft.network.protocol.common.custom.DiscardedPayload");
        Object pid = n.method("net.minecraft.network.protocol.common.custom.DiscardedPayload", "id").invoke(payload);
        check(discarded && id.equals(pid) && ((ByteBuf) in).readableBytes() == 0,
                "client without REI: vanilla codec reads it as DiscardedPayload(" + pid + "), " + ((ByteBuf) in).readableBytes() + " bytes left");

        // ---- 2. client with REI: channel registered as Architectury does, REI's DisplaySyncPacket codec
        Object type = n.ctor("net.minecraft.network.protocol.common.custom.CustomPacketPayload$Type", idc).newInstance(id);
        Object byteArray = n.staticField("net.minecraft.network.codec.ByteBufCodecs", "BYTE_ARRAY");
        Class<?> payloadIface = n.cls("net.minecraft.network.protocol.common.custom.CustomPacketPayload");
        String typeMethod = n.methodName("net.minecraft.network.protocol.common.custom.CustomPacketPayload", "type");
        Function<byte[], Object> wrap = bytes -> Proxy.newProxyInstance(payloadIface.getClassLoader(), new Class<?>[]{payloadIface},
                new BufPayload(type, bytes, typeMethod));
        Function<Object, byte[]> unwrap = p -> ((BufPayload) Proxy.getInvocationHandler(p)).bytes;
        Object archCodec = map(byteArray, wrap, unwrap);              // BufCustomPacketPayload.streamCodec(type)
        Object typeAndCodec = n.ctor("net.minecraft.network.protocol.common.custom.CustomPacketPayload$TypeAndCodec",
                "net.minecraft.network.protocol.common.custom.CustomPacketPayload$Type", "net.minecraft.network.codec.StreamCodec")
                .newInstance(type, archCodec);
        Class<?> fallbackIface = n.cls("net.minecraft.network.protocol.common.custom.CustomPacketPayload$FallbackProvider");
        Method discardedCodec = n.method("net.minecraft.network.protocol.common.custom.DiscardedPayload", "codec", idc, "int");
        Object fallback = Proxy.newProxyInstance(fallbackIface.getClassLoader(), new Class<?>[]{fallbackIface}, (proxy, m, a) -> {
            if (m.getDeclaringClass() == Object.class) return objectMethod(proxy, m, a);
            if (m.isDefault()) return InvocationHandler.invokeDefault(proxy, m, a);
            return discardedCodec.invoke(null, a[0], 1048576);
        });
        Object reiClientCodec = n.method("net.minecraft.network.protocol.common.custom.CustomPacketPayload", "codec",
                "net.minecraft.network.protocol.common.custom.CustomPacketPayload$FallbackProvider", "java.util.List")
                .invoke(null, fallback, List.of(typeAndCodec));
        Object in2 = buf(Unpooled.wrappedBuffer(body), access);
        Object got = decode(reiClientCodec, in2);
        check(Proxy.isProxyClass(got.getClass()) && ((ByteBuf) in2).readableBytes() == 0,
                "client with REI: payload decoded by the registered channel codec, body consumed");
        byte[] arch = unwrap.apply(got);
        Object reiCodec = displaySyncCodec();
        // SplitPacketTransformer.inbound: header byte 3 = ONLY -> the rest is the packet
        Object pbuf = buf(Unpooled.wrappedBuffer(arch), access);
        int header = ((ByteBuf) pbuf).readByte();
        check(header == 3, "SplitPacketTransformer header " + header + " = ONLY (whole payload in one packet)");
        Sync s = (Sync) decode(reiCodec, pbuf);
        check(s.type() == SyncType.SET && s.displays().isEmpty() && s.version() == 0L,
                "DisplaySyncPacket decoded: " + s.type() + ", " + s.displays().size() + " displays, version " + s.version());
        check(((ByteBuf) pbuf).readableBytes() == 0, "DisplaySyncPacket consumed every byte");

        // ---- 3. REI's own encode path gives the same bytes
        Object enc = buf(Unpooled.buffer(), access);
        encode(reiCodec, enc, new Sync(SyncType.SET, List.of(), 0L));
        byte[] packetBytes = new byte[((ByteBuf) enc).readableBytes()];
        ((ByteBuf) enc).readBytes(packetBytes);
        int maxSize = 1048576 - 1 - 20 - ReiPackets.SYNC_DISPLAYS.getBytes(StandardCharsets.UTF_8).length;
        check(packetBytes.length <= maxSize, "fits one unsplit packet (" + packetBytes.length + " <= " + maxSize + ")");
        byte[] transformed = new byte[packetBytes.length + 1];
        transformed[0] = 3;
        System.arraycopy(packetBytes, 0, transformed, 1, packetBytes.length);
        Object framed = buf(Unpooled.buffer(), access);
        encode(archCodec, framed, wrap.apply(transformed));
        byte[] expect = new byte[((ByteBuf) framed).readableBytes()];
        ((ByteBuf) framed).readBytes(expect);
        check(Arrays.equals(expect, data), "REI's encoder with this version's codecs writes exactly the plugin's bytes ("
                + HexFormat.ofDelimiter(" ").formatHex(expect) + ")");
    }

    /** REI's {@code DisplaySyncPacket.STREAM_CODEC}, rebuilt on this version's codecs. */
    static Object displaySyncCodec() throws Exception {
        Class<?> strategy = n.cls("net.minecraft.util.ByIdMap$OutOfBoundsStrategy");
        Object zero = n.staticField("net.minecraft.util.ByIdMap$OutOfBoundsStrategy", "ZERO");
        IntFunction<?> byId = (IntFunction<?>) n.method("net.minecraft.util.ByIdMap", "continuous",
                "java.util.function.ToIntFunction", "java.lang.Object[]", "net.minecraft.util.ByIdMap$OutOfBoundsStrategy")
                .invoke(null, (ToIntFunction<SyncType>) Enum::ordinal, SyncType.values(), strategy.cast(zero));
        Object syncTypeCodec = n.method("net.minecraft.network.codec.ByteBufCodecs", "idMapper",
                "java.util.function.IntFunction", "java.util.function.ToIntFunction")
                .invoke(null, byId, (ToIntFunction<SyncType>) Enum::ordinal);
        Object display = displayCodec();
        Object collectionOp = n.method("net.minecraft.network.codec.ByteBufCodecs", "collection", "java.util.function.IntFunction")
                .invoke(null, (IntFunction<ArrayList<Object>>) ArrayList::new);
        Object list = n.method("net.minecraft.network.codec.StreamCodec", "apply", "net.minecraft.network.codec.StreamCodec$CodecOperation")
                .invoke(display, collectionOp);
        Object nonNull = map(list, (Function<List<?>, List<?>>) l -> l.stream().filter(java.util.Objects::nonNull).toList(),
                (Function<List<?>, List<?>>) l -> l);
        Object longCodec = n.staticField("net.minecraft.network.codec.ByteBufCodecs", "LONG");
        com.mojang.datafixers.util.Function3<SyncType, Collection<?>, Long, Sync> ctor = Sync::new;
        Function<Sync, SyncType> f1 = Sync::type;
        Function<Sync, Collection<?>> f2 = Sync::displays;
        Function<Sync, Long> f3 = Sync::version;
        String sc = "net.minecraft.network.codec.StreamCodec";
        return n.method(sc, "composite", sc, "java.util.function.Function", sc, "java.util.function.Function", sc,
                "java.util.function.Function", "com.mojang.datafixers.util.Function3")
                .invoke(null, syncTypeCodec, f1, nonNull, f2, longCodec, f3, ctor);
    }

    /**
     * The per-display wrapper REI puts around {@code Display.streamCodec()}: bool ok, then a byte array. An empty sync
     * never reaches it; any call is a failure.
     */
    static Object displayCodec() throws Exception {
        Class<?> sc = n.cls("net.minecraft.network.codec.StreamCodec");
        String dec = n.methodName("net.minecraft.network.codec.StreamDecoder", "decode", "java.lang.Object");
        String enc = n.methodName("net.minecraft.network.codec.StreamEncoder", "encode", "java.lang.Object", "java.lang.Object");
        return Proxy.newProxyInstance(sc.getClassLoader(), new Class<?>[]{sc}, (proxy, m, a) -> {
            if (m.getDeclaringClass() == Object.class) return objectMethod(proxy, m, a);
            if (m.getName().equals(dec) && a != null && a.length == 1) {
                failures++;
                throw new IllegalStateException("an empty display sync must not contain a display");
            }
            if (m.getName().equals(enc) && a != null && a.length == 2) throw new IllegalStateException("no display to encode");
            return InvocationHandler.invokeDefault(proxy, m, a);
        });
    }

    /** Architectury's {@code BufCustomPacketPayload}. */
    static final class BufPayload implements InvocationHandler {
        final Object type;
        final byte[] bytes;
        final String typeMethod;

        BufPayload(Object type, byte[] bytes, String typeMethod) {
            this.type = type;
            this.bytes = bytes;
            this.typeMethod = typeMethod;
        }

        @Override
        public Object invoke(Object proxy, Method m, Object[] a) throws Throwable {
            if (m.getDeclaringClass() == Object.class) return objectMethod(proxy, m, a);
            if (m.getName().equals(typeMethod) && (a == null || a.length == 0)) return type;
            return InvocationHandler.invokeDefault(proxy, m, a);
        }
    }

    static Object objectMethod(Object proxy, Method m, Object[] a) {
        return switch (m.getName()) {
            case "equals" -> proxy == a[0];
            case "hashCode" -> System.identityHashCode(proxy);
            default -> "proxy";
        };
    }

    static Object buf(ByteBuf b, Object access) throws ReflectiveOperationException {
        return n.ctor("net.minecraft.network.RegistryFriendlyByteBuf", "io.netty.buffer.ByteBuf", "net.minecraft.core.RegistryAccess")
                .newInstance(b, access);
    }

    static Object decode(Object codec, Object buf) throws ReflectiveOperationException {
        return n.method("net.minecraft.network.codec.StreamDecoder", "decode", "java.lang.Object").invoke(codec, buf);
    }

    static void encode(Object codec, Object buf, Object value) throws ReflectiveOperationException {
        n.method("net.minecraft.network.codec.StreamEncoder", "encode", "java.lang.Object", "java.lang.Object").invoke(codec, buf, value);
    }

    static Object map(Object codec, Function<?, ?> to, Function<?, ?> from) throws ReflectiveOperationException {
        return n.method("net.minecraft.network.codec.StreamCodec", "map", "java.util.function.Function", "java.util.function.Function")
                .invoke(codec, to, from);
    }
}
