package com.hp.zonejs.mixin;

import com.hp.zonejs.ZoneBoundary;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ThrownEnderpearl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(ThrownEnderpearl.class)
abstract class EnderPearlMixin {
    // Forge 先移动到珍珠位置，再移动到事件目标。玩家只应经过已审核的最终落点。
    @Redirect(method = "onHit", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/world/entity/Entity;teleportTo(DDD)V"))
    private void zonejs$skipIntermediate(Entity entity, double x, double y, double z) {
        if (!(entity instanceof ServerPlayer)) entity.teleportTo(x, y, z);
    }

    @Redirect(method = "onHit", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerPlayer;dismountTo(DDD)V"))
    private void zonejs$dismount(ServerPlayer player, double x, double y, double z) {
        player.removeVehicle();
    }

    @Redirect(method = "onHit", at = @At(value = "INVOKE", ordinal = 1,
            target = "Lnet/minecraft/world/entity/Entity;teleportTo(DDD)V"))
    private void zonejs$land(Entity entity, double x, double y, double z) {
        ZoneBoundary.checkedTeleport((ServerPlayer) entity, () -> entity.teleportTo(x, y, z));
    }
}
