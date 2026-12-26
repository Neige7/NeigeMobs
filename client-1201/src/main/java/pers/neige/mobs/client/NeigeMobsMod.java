package pers.neige.mobs.client;

import io.netty.buffer.Unpooled;
import lombok.NonNull;
import lombok.val;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ServerboundCustomPayloadPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import pers.neige.mobs.common.network.ClientViews;
import pers.neige.mobs.common.network.HelloPacket;
import pers.neige.mobs.common.network.ViewPacket;

@Mod(HelloPacket.MOD_ID)
public final class NeigeMobsMod {
    // Forge 47.3.0 没有 ResourceLocation.parse，47.4.1 的实现也调用这个构造器。
    @SuppressWarnings("removal")
    private static final @NonNull ResourceLocation HELLO = new ResourceLocation(HelloPacket.CHANNEL);

    public NeigeMobsMod() {
        if (FMLEnvironment.dist != Dist.CLIENT) return;
        MinecraftForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> ClientViews.INSTANCE.disconnect());
        val channel = NetworkRegistry.ChannelBuilder.named(HELLO)
                .networkProtocolVersion(() -> Integer.toString(HelloPacket.VERSION))
                .clientAcceptedVersions(version -> true)
                .serverAcceptedVersions(version -> true)
                .eventNetworkChannel();
        channel.addListener(NeigeMobsMod::receive);
    }

    private static void receive(@NonNull NetworkEvent.ServerCustomPayloadEvent event) {
        val context = event.getSource().get();
        context.setPacketHandled(true);
        val buffer = event.getPayload();
        if (buffer == null || buffer.readableBytes() > ViewPacket.MAX) return;
        val bytes = new byte[buffer.readableBytes()];
        buffer.readBytes(bytes);
        send(context, HelloPacket.replyTo(bytes));
        send(context, ClientViews.INSTANCE.receive(bytes));
    }

    private static void send(@NonNull NetworkEvent.Context context, byte @org.jetbrains.annotations.Nullable [] bytes) {
        if (bytes == null) return;
        val payload = new FriendlyByteBuf(Unpooled.wrappedBuffer(bytes));
        context.getNetworkManager().send(new ServerboundCustomPayloadPacket(HELLO, payload));
    }
}
