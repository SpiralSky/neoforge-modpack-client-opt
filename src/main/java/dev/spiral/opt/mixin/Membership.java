package dev.spiral.opt.mixin;

import dev.spiral.opt.Pipeline;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityLookup.class)
abstract class Membership {
    @Inject(method={"add","remove"}, at=@At("RETURN"))
    private void opt$changed(EntityAccess value, CallbackInfo ci) {
        if (value instanceof Entity entity && entity.level() instanceof Pipeline.Indexed index)
            index.opt$presence().invalidate();
    }
}
