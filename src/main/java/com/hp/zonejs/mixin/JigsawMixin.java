package com.hp.zonejs.mixin;

import com.hp.zonejs.ZoneGeneration;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pools.JigsawPlacement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(JigsawPlacement.class)
abstract class JigsawMixin {
    // 捕获原版实际遍历的容器，避免在返回点依赖已经离开作用域的局部变量。
    @ModifyExpressionValue(method = "generateJigsaw", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/levelgen/structure/pieces/StructurePiecesBuilder;build()Lnet/minecraft/world/level/levelgen/structure/pieces/PiecesContainer;"))
    private static PiecesContainer zonejs$capture(PiecesContainer pieces,
                                                   @Share("zonejsPieces") LocalRef<PiecesContainer> saved) {
        saved.set(pieces);
        return pieces;
    }

    @Inject(method = "generateJigsaw", at = @At("RETURN"))
    private static void zonejs$placed(ServerLevel level, Holder<StructureTemplatePool> pool, ResourceLocation target,
                                      int depth, BlockPos pos, boolean keep, CallbackInfoReturnable<Boolean> cir,
                                      @Share("zonejsPieces") LocalRef<PiecesContainer> saved) {
        if (!cir.getReturnValueZ() || !ZoneGeneration.enabled() || saved.get() == null) return;
        var key = pool.unwrapKey().orElse(null);
        if (key != null) ZoneGeneration.jigsaw(level, key.location(), pos, saved.get());
    }
}
