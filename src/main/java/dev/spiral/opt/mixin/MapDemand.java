package dev.spiral.opt.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.VertexBuffer;
import dev.spiral.opt.TileUpload;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.*;

@Pseudo
@Mixin(targets="org.mtr.map.MapTileProvider",remap=false)
abstract class MapDemand implements TileUpload.Owner {
    @Unique private final TileUpload opt$tiles=new TileUpload();

    public void opt$dirty(int x,int z) { opt$tiles.mark(x,z); }

    @WrapMethod(method="getTile")
    private VertexBuffer opt$read(BlockPos pos, Operation<VertexBuffer> original) {
        return opt$tiles.read(this,pos.getX(),pos.getZ(),()->original.call(pos));
    }
}
