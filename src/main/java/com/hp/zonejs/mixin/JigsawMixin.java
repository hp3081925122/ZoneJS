package com.hp.zonejs.mixin;

import com.hp.zonejs.ZoneGeneration;
import java.util.Optional;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;
import net.minecraft.world.level.levelgen.structure.pools.JigsawPlacement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(JigsawPlacement.class)
abstract class JigsawMixin {
    // 1.20.1 成功分支返回时部件构建器仍在作用域内，仅在成功放置后取快照。
    @Inject(method = "generateJigsaw", at = @At(value = "RETURN", ordinal = 0), locals = LocalCapture.CAPTURE_FAILHARD)
    private static void zonejs$placed(ServerLevel level, Holder<StructureTemplatePool> pool, ResourceLocation target,
                                      int depth, BlockPos pos, boolean keep, CallbackInfoReturnable<Boolean> cir,
                                      ChunkGenerator generator, StructureTemplateManager templates, StructureManager structures,
                                      RandomSource random, Structure.GenerationContext context,
                                      Optional<Structure.GenerationStub> stub, StructurePiecesBuilder builder) {
        if (!cir.getReturnValueZ() || !ZoneGeneration.enabled()) return;
        var key = pool.unwrapKey().orElse(null);
        if (key != null) ZoneGeneration.jigsaw(level, key.location(), pos, builder.build());
    }
}
