package com.hp.zonejs.mixin;

import com.hp.zonejs.ZoneGeneration;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(StructureStart.class)
abstract class StructureStartMixin {
    // 同一实例按区块反复放置，跨线程或重载产生的重复提交由存档索引兜底。
    @Unique private volatile boolean zonejs$submitted;

    @Inject(method = "placeInChunk", at = @At("RETURN"))
    private void zonejs$placed(WorldGenLevel world, StructureManager manager, ChunkGenerator generator,
                               RandomSource random, BoundingBox clip, ChunkPos pos, CallbackInfo ci) {
        if (!zonejs$submitted && ZoneGeneration.structure(world, (StructureStart) (Object) this)) {
            zonejs$submitted = true;
        }
    }
}
