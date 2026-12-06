// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 CaterMaoZi
package harness;

import io.github.slimefuntojei.target.fabric.FabricSplit;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.embedded.EmbeddedChannel;
import net.fabricmc.fabric.impl.networking.GenericPayloadAccessor;
import net.fabricmc.fabric.impl.networking.PayloadTypeRegistryImpl;
import net.fabricmc.fabric.impl.networking.VanillaPacketTypes;
import net.fabricmc.fabric.impl.networking.splitter.FabricPacketMerger;
import net.fabricmc.fabric.impl.networking.splitter.FabricSplitPacketPayload;
import net.fabricmc.fabric.mixin.networking.accessor.PacketDecoderAccessor;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.PacketDecoder;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.VarInt;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketType;
import net.minecraft.network.protocol.common.CommonPacketTypes;
import net.minecraft.network.protocol.common.ClientCommonPacketListener;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.GameProtocols;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

/** Runs the user's actual Fabric networking API merger against the plugin's fragments. No game/UI mock. */
public final class FabricSplitCheck {
    private record SplitPacket(CustomPacketPayload payload) implements Packet<ClientCommonPacketListener>, GenericPayloadAccessor {
        public CustomPacketPayload fabric_payload() { return payload; }
        public PacketType<? extends Packet<ClientCommonPacketListener>> type() { return CommonPacketTypes.CLIENTBOUND_CUSTOM_PAYLOAD; }
        public void handle(ClientCommonPacketListener listener) { throw new UnsupportedOperationException(); }
    }

    private static final class CaptureDecoder extends PacketDecoder<ClientGamePacketListener> implements PacketDecoderAccessor {
        byte[] result;
        CaptureDecoder() {
            super(GameProtocols.CLIENTBOUND_TEMPLATE.bind(RegistryFriendlyByteBuf.decorator(
                    RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY))));
        }
        public void fabric_decode(ChannelHandlerContext ctx, ByteBuf packet, List<Object> out) {
            if (VarInt.read(packet) != FabricSplit.CUSTOM_PAYLOAD_PACKET_777) throw new AssertionError("packet id");
            var buf = new net.minecraft.network.FriendlyByteBuf(packet);
            if (!buf.readIdentifier().toString().equals("fabric:recipe_sync")) throw new AssertionError("channel");
            result = new byte[buf.readableBytes()];
            buf.readBytes(result);
        }
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        final int[] packetId = {-1};
        GameProtocols.CLIENTBOUND_TEMPLATE.details().listPackets((type, id) -> {
            if (type == CommonPacketTypes.CLIENTBOUND_CUSTOM_PAYLOAD) packetId[0] = id;
        });
        if (packetId[0] != FabricSplit.CUSTOM_PAYLOAD_PACKET_777) throw new AssertionError("client packet id changed");
        var type = new CustomPacketPayload.Type<FabricSplitPacketPayload>(Identifier.parse("fabric:recipe_sync"));
        PayloadTypeRegistryImpl.CLIENTBOUND_PLAY.registerLarge(type, FabricSplitPacketPayload.CODEC, 64 * 1024 * 1024);
        byte[] body = Files.readAllBytes(Path.of(args[0]));
        var parts = FabricSplit.frame(777, body, 1_000_000);
        if (parts.size() < 2) throw new AssertionError("expected real split payload");
        var decoder = new CaptureDecoder();
        var merger = new FabricPacketMerger(null, decoder, PayloadTypeRegistryImpl.CLIENTBOUND_PLAY, VanillaPacketTypes.PLAY_S2C);
        var channel = new EmbeddedChannel(merger);
        for (var part : parts) {
            // The actual Fabric split-payload codec owns the fragment buffer read from the wire.
            var wire = Unpooled.wrappedBuffer(part.bytes());
            var decoded = FabricSplitPacketPayload.CODEC.decode(wire);
            if (wire.isReadable()) throw new AssertionError("trailing fragment bytes");
            wire.release();
            channel.writeInbound(new SplitPacket(decoded));
        }
        channel.finishAndReleaseAll();
        if (!Arrays.equals(body, decoder.result)) throw new AssertionError("reassembled payload differs");
        System.out.println("FABRIC MERGER OK: protocol 777, " + parts.size() + " fragments, " + body.length + " bytes");
    }
}
