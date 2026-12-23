package com.hp.zonejs.mixin;

import com.hp.zonejs.ZoneRuntime;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerLevel.class)
abstract class EntityTickMixin {
    // Forge 1.20.1 没有通用的实体刻末事件，在载具及其乘客全部更新后统一采样。
    @Inject(method = "tickNonPassenger", at = @At("RETURN"))
    private void zonejs$afterEntityTick(Entity entity, CallbackInfo ci) {
        ZoneRuntime.entityTick(entity);
    }
}
