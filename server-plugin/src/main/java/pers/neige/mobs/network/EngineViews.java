package pers.neige.mobs.network;

import java.util.Objects;
import java.util.UUID;
import lombok.NonNull;
import lombok.val;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Nullable;
import pers.neige.engine.NeigeEnginePlugin;

/** 仅在 NeigeEngine 就绪时加载此类。模型有效性与能力检查交给引擎当前的资源目录。 */
final class EngineViews {
    static @Nullable Object link(@NonNull Player viewer) {
        val link = NeigeEnginePlugin.getInstance().getApi().player(viewer).link();
        return link != null && link.ready() ? link : null;
    }

    static @Nullable String update(@NonNull Player viewer, @NonNull UUID id, @Nullable String previous,
                                    @Nullable String desired, @Nullable String clip) {
        val player = NeigeEnginePlugin.getInstance().getApi().player(viewer);
        if (!Objects.equals(previous, desired)) {
            if (desired == null || !player.setModel(id, desired)) {
                if (previous != null) player.restoreModel(id);
                return null;
            }
        }
        if (desired != null && clip != null) player.animateEntity(id, clip);
        return desired;
    }
}
