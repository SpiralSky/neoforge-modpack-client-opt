package dev.spiral.opt;

import com.mojang.blaze3d.vertex.*;
import mekanism.common.tile.TileEntityEnergyCube;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.*;
import net.minecraft.client.renderer.*;
import net.neoforged.neoforge.client.model.data.ModelData;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import static dev.spiral.opt.Retained.*;

/** Only the basic cube's deterministic one-material block item. The caller
 * still selects ModelData and draws the live charge core on every invocation. */
public final class CubeShell {
    public static void emit(Object owner,ItemStack item,ItemDisplayContext ctx,PoseStack pose,
            MultiBufferSource src,int light,int overlay,ModelData data,Operation<Void> original) {
        cubeCalls++;
        var sides=data.get(TileEntityEnergyCube.SIDE_STATE_PROPERTY);
        if (sides!=null && sides.length==6 && !item.hasFoil() && item.getItem() instanceof BlockItem block &&
                BuiltInRegistries.ITEM.getKey(block).getPath().equals("basic_energy_cube")) {
            var model=Minecraft.getInstance().getModelManager().getBlockModelShaper()
                .getBlockModel(block.getBlock().defaultBlockState());
            if (model.getClass().getName().equals("mekanism.client.model.energycube.EnergyCubeBakedModel")) {
                var types=model.getRenderTypes(item,true);
                if (types.size()==1) {
                    RenderType type=types.getFirst();
                    int variant=0;
                    for (var side:sides) variant=(variant<<2)|side.ordinal();
                    int slot=lookup(model,type,pose.last(),light,overlay,variant,ctx.ordinal());
                    if (slot>=0) {
                        var out=ItemRenderer.getFoilBufferDirect(src,type,true,false);
                        if (draw(out,slot)) { cubeHits++; return; }
                    } else if (slot==-1) {
                        // Only on misses. Observe the real pass without pre-registering a buffer.
                        int[] saved=key.clone();
                        Capture capture=new Capture(src,type);
                        original.call(owner,item,ctx,pose,capture,light,overlay,data);
                        if (capture.calls==1 && capture.writer!=null)
                            capture(model,type,capture.writer,capture.first,capture.start,saved);
                        return;
                    }
                }
            }
        }
        original.call(owner,item,ctx,pose,src,light,overlay,data);
    }
    private static final class Capture implements MultiBufferSource {
        final MultiBufferSource source;
        final RenderType expected;
        Writer writer;
        int first,start,calls;
        Capture(MultiBufferSource source,RenderType expected) { this.source=source; this.expected=expected; }
        public VertexConsumer getBuffer(RenderType type) {
            VertexConsumer out=source.getBuffer(type);
            if (++calls==1 && type==expected && (writer=Retained.writer(out))!=null) {
                first=writer.opt$count();
                start=writer.opt$storage().opt$end();
            }
            return out;
        }
    }
}
