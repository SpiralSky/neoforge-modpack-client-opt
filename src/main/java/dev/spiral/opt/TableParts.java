package dev.spiral.opt;

import com.mojang.blaze3d.vertex.*;
import com.tacz.guns.client.model.bedrock.*;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.item.ItemDisplayContext;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import static dev.spiral.opt.Retained.*;

/** Loaded only by the TACZ binding. Reject changed hierarchy or local pose. */
public final class TableParts {
    private final BedrockPart part;
    private final Object[] cubes;
    private final TableParts[] children;
    private final float[] values;
    private final boolean illuminated;

    private TableParts(BedrockPart p) {
        part=p;
        illuminated=p.illuminated;
        values=new float[]{p.x,p.y,p.z,p.xRot,p.yRot,p.zRot,p.offsetX,p.offsetY,p.offsetZ,p.xScale,p.yScale,p.zScale};
        cubes=p.cubes.toArray();
        children=new TableParts[p.children.size()];
        for (int i=0;i<children.length;i++) children[i]=new TableParts(p.children.get(i));
    }
    private boolean matches(BedrockPart p) {
        if (p!=part || p.getClass()!=BedrockPart.class || !p.visible || illuminated!=p.illuminated
                || p.additionalQuaternion==null || !RetainedScene.identity(p.additionalQuaternion.x,p.additionalQuaternion.y,p.additionalQuaternion.z,p.additionalQuaternion.w) || p.cubes.size()!=cubes.length || p.children.size()!=children.length
                || p.x!=values[0] || p.y!=values[1] || p.z!=values[2] || p.xRot!=values[3] ||
                p.yRot!=values[4] || p.zRot!=values[5] || p.offsetX!=values[6] || p.offsetY!=values[7]
                || p.offsetZ!=values[8] || p.xScale!=values[9] || p.yScale!=values[10] || p.zScale!=values[11])
            return false;
        for (int i=0;i<cubes.length;i++) if (p.cubes.get(i)!=cubes[i]) return false;
        for (int i=0;i<children.length;i++) if (!children[i].matches(p.children.get(i))) return false;
        return true;
    }

    public static void emit(BedrockPart p,PoseStack pose,ItemDisplayContext ctx,VertexConsumer out,
            int light,int overlay,float r,float g,float b,float a,MultiBufferSource src,Operation<Void> original) {
        partCalls++;
        TableParts tree=(TableParts)trees.get(p);
        if (tree==null && trees.size()<128) {
            tree=new TableParts(p);
            trees.put(p,tree);
        }
        Writer w=tree!=null && tree.matches(p) && source(src) ? writer(out) : null;
        if (w!=null) {
            int slot=lookup(p,material,pose.last(),light,overlay,-1,ctx.ordinal());
            if (slot>=0 && replay(w,slot,dispatch==1 && ctx==ItemDisplayContext.NONE)) { partHits++; return; }
            if (slot==-2) {
                original.call(p,pose,ctx,out,light,overlay,r,g,b,a,src);
                return;
            }
            int[] saved=key.clone();
            int first=w.opt$count(), start=w.opt$storage().opt$end();
            original.call(p,pose,ctx,out,light,overlay,r,g,b,a,src);
            capture(p,material,w,first,start,saved);
        } else original.call(p,pose,ctx,out,light,overlay,r,g,b,a,src);
    }
}
