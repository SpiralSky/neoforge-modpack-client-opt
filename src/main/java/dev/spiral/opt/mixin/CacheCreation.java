package dev.spiral.opt.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.spiral.opt.TileUpload;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.objectweb.asm.Opcodes;

@Pseudo
@Mixin(targets="org.mtr.cache.CachedFileProvider",remap=false)
abstract class CacheCreation {
    @ModifyExpressionValue(method="get",at=@At(value="FIELD",opcode=Opcodes.GETSTATIC,
        target="Lorg/mtr/cache/CachedFileProvider;nextCreationTime:J"))
    private long opt$create(long deadline) { return TileUpload.creation(this,deadline); }
}
