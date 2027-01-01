package dev.spiral.opt.mixin;

import dev.spiral.opt.Profile;
import net.minecraft.client.resources.model.ModelBakery;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ModelBakery.class)
abstract class Models {
    @Unique private long opt$start;
    @Inject(method="bakeModels", at=@At("HEAD"))
    private void opt$begin(CallbackInfo ci) { opt$start = System.nanoTime(); }
    @Inject(method="bakeModels", at=@At("RETURN"))
    private void opt$end(CallbackInfo ci) { Profile.phase("bakeModels", opt$start); }
}
