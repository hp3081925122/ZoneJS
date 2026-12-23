package com.hp.zonejs.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Cancellable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ThrownEnderpearl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ThrownEnderpearl.class)
abstract class EnderPearlMixin {
    // 只处理玩家分支。脚本在实际传送时取消，原版仍会忽略空返回值并继续结算摔落伤害。
    @ModifyExpressionValue(method = "onHit", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/world/entity/Entity;changeDimension(Lnet/minecraft/world/level/portal/DimensionTransition;)Lnet/minecraft/world/entity/Entity;"))
    private Entity zonejs$checkArrival(Entity result, @Cancellable CallbackInfo ci) {
        if (result == null) {
            ((ThrownEnderpearl) (Object) this).discard();
            ci.cancel();
        }
        return result;
    }
}
