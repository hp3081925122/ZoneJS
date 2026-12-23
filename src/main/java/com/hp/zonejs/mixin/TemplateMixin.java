package com.hp.zonejs.mixin;

import com.hp.zonejs.ZoneGeneration;
import com.hp.zonejs.ZoneTemplate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(StructureTemplate.class)
abstract class TemplateMixin implements ZoneGeneration.NamedTemplate {
    @Unique private volatile ResourceLocation zonejs$id;
    @Unique private volatile ZoneTemplate zonejs$snapshot;

    @Override
    public void zonejs$identify(ResourceLocation name) { zonejs$id = name; }

    @Inject(method = "fillFromWorld", at = @At("RETURN"))
    private void zonejs$capture(Level level, BlockPos pos, Vec3i size, boolean entities, Block ignored, CallbackInfo ci) {
        if (size.getX() <= 0 || size.getY() <= 0 || size.getZ() <= 0) return;
        zonejs$snapshot = level instanceof ServerLevel server ? ZoneTemplate.capture(server,pos,size) : null;
    }

    @Inject(method = "save", at = @At("RETURN"))
    private void zonejs$save(CompoundTag tag, CallbackInfoReturnable<CompoundTag> cir) {
        ZoneTemplate.write(zonejs$snapshot,cir.getReturnValue());
    }

    @Inject(method = "load", at = @At("RETURN"))
    private void zonejs$read(HolderGetter<Block> blocks, CompoundTag tag, CallbackInfo ci) {
        zonejs$snapshot = ZoneTemplate.read(tag,((StructureTemplate) (Object) this).getSize());
    }

    @Inject(method = "placeInWorld", at = @At("RETURN"))
    private void zonejs$placed(ServerLevelAccessor world, BlockPos origin, BlockPos pivot, StructurePlaceSettings settings,
                               RandomSource random, int flags, CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValueZ()) return;
        var snapshot = zonejs$snapshot;
        if (snapshot != null) snapshot.placed(world.getLevel(), zonejs$id, origin, settings);
        if (zonejs$id != null && ZoneGeneration.tracksTemplate(zonejs$id)) {
            var template = (StructureTemplate) (Object) this;
            ZoneGeneration.template(world.getLevel(), zonejs$id, template.getBoundingBox(settings, origin), origin, settings);
        }
    }
}
