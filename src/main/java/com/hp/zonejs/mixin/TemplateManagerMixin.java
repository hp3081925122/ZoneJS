package com.hp.zonejs.mixin;

import com.hp.zonejs.ZoneGeneration;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;

@Mixin(StructureTemplateManager.class)
abstract class TemplateManagerMixin {
    @Inject(method = "get", at = @At("RETURN"))
    private void zonejs$loaded(ResourceLocation id, CallbackInfoReturnable<Optional<StructureTemplate>> cir) {
        var template = cir.getReturnValue().orElse(null);
        if (template != null) ((ZoneGeneration.NamedTemplate) template).zonejs$identify(id);
    }

    @Inject(method = "getOrCreate", at = @At("RETURN"))
    private void zonejs$created(ResourceLocation id, CallbackInfoReturnable<StructureTemplate> cir) {
        ((ZoneGeneration.NamedTemplate) cir.getReturnValue()).zonejs$identify(id);
    }
}
