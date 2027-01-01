package dev.spiral.opt.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.spiral.opt.TileUpload;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.objectweb.asm.Opcodes;

@Pseudo
@Mixin(targets="org.mtr.cache.CachedFileResource",remap=false)
abstract class CacheGeneration {
    @ModifyExpressionValue(method="get",require=2,at={
        @At(value="FIELD",opcode=Opcodes.GETFIELD,target="Lorg/mtr/cache/CachedFileResource;regenerateTimeout:J"),
        @At(value="FIELD",opcode=Opcodes.GETSTATIC,target="Lorg/mtr/cache/CachedFileResource;nextGenerationTime:J")})
    private long opt$generate(long deadline) {
        return getClass().getName().equals("org.mtr.map.MapTileResource") ? TileUpload.generation(deadline) : deadline;
    }
}
