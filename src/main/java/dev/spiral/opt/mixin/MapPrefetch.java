package dev.spiral.opt.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.mojang.blaze3d.vertex.VertexBuffer;
import dev.spiral.opt.TileUpload;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

@Pseudo
@Mixin(targets="org.mtr.MTRClient",remap=false)
abstract class MapPrefetch {
    // Leave lastUpdatePacketMillis and the provider null check intact.
    @WrapOperation(method="lambda$init$62", at=@At(value="INVOKE",
        target="Lorg/mtr/map/MapTileProvider;getTile(Lnet/minecraft/core/BlockPos;)Lcom/mojang/blaze3d/vertex/VertexBuffer;"))
    private static VertexBuffer opt$prefetch(@Coerce Object provider, BlockPos pos, Operation<VertexBuffer> original) {
        var screen=Minecraft.getInstance().screen;
        boolean mtrScreen=screen!=null && screen.getClass().getName().startsWith("org.mtr.");
        if (!mtrScreen && provider instanceof TileUpload.Owner owner) {
            owner.opt$dirty(pos.getX(),pos.getZ());
            return null;
        }
        return original.call(provider,pos);
    }
}
