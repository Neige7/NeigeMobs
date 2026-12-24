package pers.neige.mobs.proxy;

import com.google.inject.Inject;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import pers.neige.mobs.common.network.HelloPacket;

/** Velocity 负责转发已注册通道，握手状态由玩家当前所在的后端管理。 */
@RequiredArgsConstructor(onConstructor_ = @Inject)
public final class NeigeMobsProxyPlugin {
    private static final @NonNull MinecraftChannelIdentifier HELLO =
            MinecraftChannelIdentifier.from(HelloPacket.CHANNEL);
    private final @NonNull ProxyServer proxy;

    @Subscribe
    public void onInitialize(@NonNull ProxyInitializeEvent event) {
        proxy.getChannelRegistrar().register(HELLO);
    }

    @Subscribe
    public void onShutdown(@NonNull ProxyShutdownEvent event) {
        proxy.getChannelRegistrar().unregister(HELLO);
    }
}
