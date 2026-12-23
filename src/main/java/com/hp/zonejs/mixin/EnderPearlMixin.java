package com.hp.zonejs.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Cancellable;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ThrownEnderpearl.class)
abstract class EnderPearlMixin {
    // 仅处理玩家分支。传送取消时回收珍珠，跳过后续音效和命中结算。
    @ModifyExpressionValue(method = "onHit", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/server/level/ServerPlayer;teleport(Lnet/minecraft/world/level/portal/TeleportTransition;)Lnet/minecraft/server/level/ServerPlayer;"))
    private ServerPlayer zonejs$checkArrival(ServerPlayer result, @Cancellable CallbackInfo ci) {
        if (result == null) {
            ((ThrownEnderpearl) (Object) this).discard();
            ci.cancel();
        }
        return result;
    }
}
