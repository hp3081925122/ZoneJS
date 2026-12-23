package com.hp.zonejs.mixin;

import com.hp.zonejs.ZoneBoundary;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.level.portal.DimensionTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;

@Mixin(ServerPlayer.class)
abstract class PlayerTeleportMixin {
    @Inject(method = "changeDimension", at = @At("HEAD"), cancellable = true)
    private void zonejs$dimension(DimensionTransition transition, CallbackInfoReturnable<Entity> cir) {
        var pos = transition.pos();
        if (ZoneBoundary.teleport((ServerPlayer) (Object) this, transition.newLevel(), pos.x, pos.y, pos.z, true)) {
            cir.setReturnValue(null);
        }
    }

    @Inject(method = "teleportTo(DDD)V", at = @At("HEAD"), cancellable = true)
    private void zonejs$local(double x, double y, double z, CallbackInfo ci) {
        var player = (ServerPlayer) (Object) this;
        if (ZoneBoundary.teleport(player, player.serverLevel(), x, y, z, true)) ci.cancel();
    }

    @Inject(method = "teleportRelative(DDD)V", at = @At("HEAD"), cancellable = true)
    private void zonejs$relative(double dx, double dy, double dz, CallbackInfo ci) {
        var player = (ServerPlayer) (Object) this;
        if (ZoneBoundary.teleport(player, player.serverLevel(),
                player.getX() + dx, player.getY() + dy, player.getZ() + dz, true)) ci.cancel();
    }

    @Inject(method = "teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDLjava/util/Set;FF)Z",
            at = @At("HEAD"), cancellable = true)
    private void zonejs$command(ServerLevel level, double x, double y, double z, Set<RelativeMovement> relative,
                                float yaw, float pitch, CallbackInfoReturnable<Boolean> cir) {
        var player = (ServerPlayer) (Object) this;
        if (ZoneBoundary.teleport(player, level, x, y, z, player.serverLevel() == level)) cir.setReturnValue(false);
    }

    @Inject(method = "teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDFF)V", at = @At("HEAD"), cancellable = true)
    private void zonejs$direct(ServerLevel level, double x, double y, double z, float yaw, float pitch, CallbackInfo ci) {
        var player = (ServerPlayer) (Object) this;
        if (player.serverLevel() == level && ZoneBoundary.teleport(player, level, x, y, z, true)) ci.cancel();
    }
}
