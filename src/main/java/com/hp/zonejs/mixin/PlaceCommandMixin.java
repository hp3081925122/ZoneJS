package com.hp.zonejs.mixin;

import com.hp.zonejs.ZoneGeneration;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.commands.PlaceCommand;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PlaceCommand.class)
abstract class PlaceCommandMixin {
    @Inject(method = "placeFeature", at = @At("RETURN"))
    private static void zonejs$placed(CommandSourceStack source, Holder.Reference<ConfiguredFeature<?, ?>> feature,
                                      BlockPos pos, CallbackInfoReturnable<Integer> cir) {
        if (ZoneGeneration.enabled() && cir.getReturnValue() > 0) {
            ZoneGeneration.feature(source.getLevel(), feature.key().identifier(), pos);
        }
    }
}
