package pers.neige.mobs.client;

import lombok.NonNull;
import lombok.Value;
import lombok.val;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import pers.neige.mobs.common.network.ClientViews;
import pers.neige.mobs.common.network.HelloPacket;
import pers.neige.mobs.common.network.ViewPacket;

@Mod(value = HelloPacket.MOD_ID, dist = Dist.CLIENT)
public final class NeigeMobsMod {
    public NeigeMobsMod(@NonNull IEventBus bus) {
        bus.addListener(NeigeMobsMod::register);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> ClientViews.INSTANCE.disconnect());
    }

    private static void register(@NonNull RegisterPayloadHandlersEvent event) {
        // NeoForge 的双向注册先接收服务端处理器，客户端处理器是第四个参数。
        event.registrar(Integer.toString(HelloPacket.VERSION)).optional()
                .playBidirectional(Payload.TYPE, Payload.CODEC, (payload, context) -> {}, (payload, context) -> {
                    val reply = HelloPacket.replyTo(payload.getData());
                    if (reply != null) context.reply(new Payload(reply));
                    val response = ClientViews.INSTANCE.receive(payload.getData());
                    if (response != null) context.reply(new Payload(response));
                });
    }

    @Value
    private static class Payload implements CustomPacketPayload {
        static final @NonNull Type<Payload> TYPE = new Type<>(Identifier.parse(HelloPacket.CHANNEL));
        static final @NonNull StreamCodec<RegistryFriendlyByteBuf, Payload> CODEC = StreamCodec.of(
                (buffer, packet) -> buffer.writeBytes(packet.getData()), buffer -> {
                    if (buffer.readableBytes() > ViewPacket.MAX) {
                        buffer.skipBytes(buffer.readableBytes());
                        return new Payload(new byte[0]);
                    }
                    val bytes = new byte[buffer.readableBytes()];
                    buffer.readBytes(bytes);
                    return new Payload(bytes);
                });

        byte @NonNull [] data;

        @Override
        public @NonNull Type<Payload> type() {
            return TYPE;
        }
    }
}
