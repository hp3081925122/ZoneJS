package com.hp.zonejs.mixin;

import com.hp.zonejs.ZoneBoundary;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.level.portal.TeleportTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;

@Mixin(ServerPlayer.class)
abstract class PlayerTeleportMixin {
    // 指令、跨维度、传送门和珍珠都从这里结算，按原版规则还原相对坐标，避免回调两次。
    @Inject(method = "teleport(Lnet/minecraft/world/level/portal/TeleportTransition;)Lnet/minecraft/server/level/ServerPlayer;", at = @At("HEAD"), cancellable = true)
    private void zonejs$dimension(TeleportTransition transition, CallbackInfoReturnable<ServerPlayer> cir) {
        var player = (ServerPlayer) (Object) this;
        var pos = PositionMoveRotation.calculateAbsolute(PositionMoveRotation.of(player),
                PositionMoveRotation.of(transition), transition.relatives()).position();
        if (ZoneBoundary.teleport(player, transition.newLevel(), pos.x, pos.y, pos.z, true)) {
            cir.setReturnValue(null);
        }
    }

    @Inject(method = "teleportTo(DDD)V", at = @At("HEAD"), cancellable = true)
    private void zonejs$local(double x, double y, double z, CallbackInfo ci) {
        var player = (ServerPlayer) (Object) this;
        if (ZoneBoundary.teleport(player, player.level(), x, y, z, true)) ci.cancel();
    }

    @Inject(method = "teleportRelative(DDD)V", at = @At("HEAD"), cancellable = true)
    private void zonejs$relative(double dx, double dy, double dz, CallbackInfo ci) {
        var player = (ServerPlayer) (Object) this;
        if (ZoneBoundary.teleport(player, player.level(),
                player.getX() + dx, player.getY() + dy, player.getZ() + dz, true)) ci.cancel();
    }

    // 在唤醒玩家或重置视角前先检查静态限制。事件仍在实际传送入口触发。
    @Inject(method = "teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDLjava/util/Set;FFZ)Z",
            at = @At("HEAD"), cancellable = true)
    private void zonejs$command(ServerLevel level, double x, double y, double z, Set<Relative> relative,
                                float yaw, float pitch, boolean resetCamera, CallbackInfoReturnable<Boolean> cir) {
        var player = (ServerPlayer) (Object) this;
        if (ZoneBoundary.teleport(player, level,
                relative.contains(Relative.X) ? player.getX() + x : x,
                relative.contains(Relative.Y) ? player.getY() + y : y,
                relative.contains(Relative.Z) ? player.getZ() + z : z, false)) cir.setReturnValue(false);
    }
}
