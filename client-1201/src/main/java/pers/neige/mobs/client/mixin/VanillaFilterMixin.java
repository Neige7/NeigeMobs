package pers.neige.mobs.client.mixin;

import lombok.NonNull;
import lombok.val;
import net.minecraft.network.Connection;
import net.minecraftforge.network.filters.VanillaConnectionNetworkFilter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Velocity 切服复用同一连接。Forge 47 第二次处理登录包时不能再次插入原有过滤器。 */
@Mixin(value = VanillaConnectionNetworkFilter.class, remap = false)
abstract class VanillaFilterMixin {
    @Inject(method = "isNecessary", at = @At("RETURN"), cancellable = true)
    private void neigemobs$checkExisting(@NonNull Connection connection, @NonNull CallbackInfoReturnable<Boolean> result) {
        if (!result.getReturnValueZ()) return;
        val handler = connection.channel().pipeline().get("forge:vanilla_filter");
        if (handler instanceof VanillaConnectionNetworkFilter) result.setReturnValue(false);
    }
}
