package pers.neige.mobs.entity;

import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import lombok.Getter;
import lombok.NonNull;
import lombok.val;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import pers.neige.mobs.NeigeMobsPlugin;
import pers.neige.mobs.definition.DefinitionSet.Rule;

/** 每次登录独立一条显示实例。跨区离开时只把旧条交给玩家所属区域撤销。 */
final class MobBar {
    private final @NonNull Map<Player, BossBar> viewers = new IdentityHashMap<>();
    @Getter private @NonNull String title;
    @Getter private double progress;
    private @NonNull Component name;
    private @NonNull BossBar.Color color;
    private @NonNull BossBar.Overlay style;
    private boolean visible;

    MobBar(@NonNull Rule rule) {
        update(rule);
    }

    void update(@NonNull Rule rule) {
        val params = rule.getParams();
        if (params.containsKey("title")) {
            title = rule.text("title");
            name = LegacyComponentSerializer.legacySection().deserialize(title);
        }
        if (params.containsKey("progress")) progress = rule.number("progress");
        if (params.containsKey("color")) color = BossBar.Color.valueOf(rule.text("color").toUpperCase(Locale.ROOT));
        if (params.containsKey("style")) style = BossBar.Overlay.valueOf(rule.text("style").replace('-', '_').toUpperCase(Locale.ROOT));
        if (params.containsKey("visible")) visible = Boolean.TRUE.equals(params.get("visible"));
        if (!visible) clear();
        else viewers.forEach((player, bar) -> {
            if (Bukkit.isOwnedByCurrentRegion(player)) bar.name(name).progress((float) progress).color(color).overlay(style);
        });
    }

    void sync(@NonNull Set<Player> nearby) {
        if (!visible) return;
        viewers.entrySet().removeIf(entry -> {
            if (nearby.contains(entry.getKey())) return false;
            hide(entry.getKey(), entry.getValue());
            return true;
        });
        for (val player : nearby) {
            if (viewers.containsKey(player)) continue;
            val bar = BossBar.bossBar(name, (float) progress, color, style);
            player.showBossBar(bar);
            viewers.put(player, bar);
        }
    }

    void clear() {
        viewers.forEach(MobBar::hide);
        viewers.clear();
    }

    private static void hide(@NonNull Player player, @NonNull BossBar bar) {
        if (Bukkit.isOwnedByCurrentRegion(player)) player.hideBossBar(bar);
        else player.getScheduler().run(NeigeMobsPlugin.getInstance(), task -> player.hideBossBar(bar), null);
    }
}
