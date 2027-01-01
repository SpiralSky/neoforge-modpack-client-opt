package dev.spiral.opt;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.*;
import net.minecraft.client.renderer.*;
import net.caffeinemc.mods.sodium.api.vertex.buffer.VertexBufferWriter;
import net.irisshaders.iris.api.v0.IrisApi;
import org.joml.Matrix4f;
import org.lwjgl.system.*;
import java.util.IdentityHashMap;
import net.caffeinemc.mods.sodium.client.model.quad.ModelQuadView;
import net.caffeinemc.mods.sodium.api.math.MatrixHelper;
import net.caffeinemc.mods.sodium.api.util.ColorMixer;
import net.caffeinemc.mods.sodium.api.vertex.format.common.EntityVertex;
import org.joml.Vector3f;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

/** Render-thread admission. Keep the producer's actual builder and every
 * original flush. The only retained inputs are asset, material and values. */
public final class Retained {
    public interface Writer { long opt$reserve(int count); int opt$count(); Storage opt$storage(); }
    public interface Storage { long opt$address(); int opt$end(); }
    static final boolean ENABLED=Boolean.getBoolean("opt.retained") && Settings.INSTANCE.compiled();
    static final boolean GPU=Boolean.getBoolean("opt.resident");
    static final boolean TABLE=!"false".equals(System.getProperty("opt.table")) && Settings.INSTANCE.compileFor("tacz");
    static final boolean CUBE=!"false".equals(System.getProperty("opt.cube")) && Settings.INSTANCE.compileFor("mekanism");
    static final Resident resident=new Resident(1536,14<<20);
    static final Matrix4f projection=new Matrix4f();
    static final int[] key=new int[32];
    static final float[] matrix=new float[25];
    static final IdentityHashMap<Object,Object> trees=new IdentityHashMap<>();
    static RetainedScene scene;
    static int views,dispatch;
    static boolean main;
    static long berHits,entityHits,modelHits,bakedHits,berCalls,entityCalls;
    static Object table;
    static RenderType material;
    static long entered,accepted,unsupported,compiled,replayed,vertices,packNs,originalVertices,overflow,viewsSeen;
    static long cubeCalls,cubeHits,partCalls,partHits,tableCalls;
    static int frame, lastCompilation, replayFrame=-1;

    private static final SortCache orders=new SortCache();
    private static long depthHits,sortNs,sortHits,sortMiss,directQuads,dropQuads,normalSkips;
    public static int[] order(VertexSorting sorter,Vector3f[] centers,Operation<int[]> original) {
        if (!GPU || replayFrame!=frame || centers.length<32 || centers.length>InstancePages.LIMIT ||
                sorter!=VertexSorting.DISTANCE_TO_ORIGIN || !active() ||
                !(sorter instanceof net.caffeinemc.mods.sodium.client.util.sorting.VertexSortingExtended metric)
                || !Settings.INSTANCE.compileFor("sodium"))
            return original.call(sorter,centers);
        long start=System.nanoTime();
        int[] keys=orders.keys(centers.length);
        for (int i=0;i<keys.length;i++)
            keys[i]=~net.caffeinemc.mods.sodium.client.util.MathUtil.floatToComparableInt(metric.applyMetric(centers[i]));
        int[] cached=orders.order(keys);
        sortNs+=System.nanoTime()-start;
        if (cached!=null) { sortHits++; return cached; }
        sortMiss++;
        return original.call(sorter,centers);
    }

    // Pinned Sodium scalar path. Keep tint, normals, light and pose live.
    // Only the vanilla array-backed quad can be read without reentering the writer.
    public static boolean baked(VertexBufferWriter out,PoseStack.Pose pose,ModelQuadView q,
            int color,int light,int overlay,boolean multiply,boolean trusted) {
        if (!GPU || ((Object)out).getClass()!=BufferBuilder.class ||
                ((Object)q).getClass()!=net.minecraft.client.renderer.block.model.BakedQuad.class ||
                !(out instanceof Writer w) || w.opt$storage()==null ||
                !Settings.INSTANCE.compileFor("sodium") || !active()) return false;
        var m=pose.pose();
        long dst=w.opt$reserve(4);
        float lastZ=0,zx=0,zy=0,zz=0;
        int prev=0,normal=0;
        for (int i=0;i<4;i++) {
            int packed=q.sodium$getAccurateNormal(i);
            if (i==0 || prev!=packed)
                normal=MatrixHelper.transformNormal(pose.normal(),trusted,packed);
            else normalSkips++;
            prev=packed;
            float x=q.sodium$getX(i),y=q.sodium$getY(i),z=q.sodium$getZ(i);
            if (i==0 || !Positions.sameDepth(lastZ,z)) {
                zx=m.m20()*z+m.m30();
                zy=m.m21()*z+m.m31();
                zz=m.m22()*z+m.m32();
                lastZ=z;
            } else depthHits++;
            int l=q.sodium$getLight(i);
            int merged=Math.max(l&65535,light&65535)|(Math.max(l>>>16,light>>>16)<<16);
            EntityVertex.write(dst+36L*i,Positions.finish(x,y,m.m00(),m.m10(),zx),
                Positions.finish(x,y,m.m01(),m.m11(),zy),Positions.finish(x,y,m.m02(),m.m12(),zz),
                multiply ? ColorMixer.mulComponentWise(color,q.sodium$getColor(i)) : color,
                q.sodium$getTexU(i),q.sodium$getTexV(i),overlay,merged,normal);
        }
        directQuads++;
        if ((dispatch&3)==3) dropQuads++;
        return true;
    }

    public static void enter(Camera camera,Matrix4f p) {
        if (!ENABLED || ++views!=1) return;
        viewsSeen++;
        frame++;
        main=false;
        if (!RenderSystem.isOnRenderThread() || camera!=Minecraft.getInstance().gameRenderer.getMainCamera()
                || !Supported.OK) return;
        var iris=IrisApi.getInstance();
        if (iris.isShaderPackInUse() || iris.isRenderingShadowPass()) return;
        projection.set(p);
        if (scene==null) scene=new RetainedScene(12288,12<<20);
        dispatch=0;
        main=true;
    }
    public static void leave() {
        if (ENABLED && --views==0) main=false;
    }
    static boolean source(MultiBufferSource src) {
        return src!=null && src.getClass().getName().equals("net.irisshaders.batchedentityrendering.impl.FullyBufferedMultiBufferSource");
    }
    // Attribution only. The dispatcher does not decide eligibility.
    private static boolean boundedCow;
    public static void push(int kind) { push(kind,false); }
    public static void push(int kind,boolean cow) {
        if (ENABLED && main && RenderSystem.isOnRenderThread()) {
            if (dispatch==0) boundedCow=cow;
            dispatch=(dispatch<<2)|kind;
            if (kind==1) berCalls++;
            if (kind>=2) entityCalls++;
        }
    }
    public static void pop() {
        if (ENABLED && main && RenderSystem.isOnRenderThread()) dispatch>>>=2;
    }
    static boolean active() {
        return ENABLED && main && views==1 && RenderSystem.isOnRenderThread()
            && projection.equals(RenderSystem.getProjectionMatrix()) && !Occlusion.shadowPass();
    }
    public static Object beginTable(Object model,RenderType type) {
        Object previous=table;
        table=null;
        if (previous==null && TABLE && active()) {
            tableCalls++;
            table=model;
            material=type;
        }
        return previous;
    }
    public static void endTable(Object previous) {
        table=previous;
        if (previous==null) material=null;
    }
    public static boolean tableActive(Object model) { return model==table && active(); }
    public static boolean cubeActive(MultiBufferSource src) {
        return CUBE && active() && source(src);
    }

    static int lookup(Object asset,Object type,PoseStack.Pose pose,int light,int overlay,int variant,int context) {
        entered++;
        pose.pose().get(matrix);
        pose.normal().get(matrix,16);
        for (int i=0;i<25;i++) key[i]=Float.floatToRawIntBits(matrix[i]);
        key[25]=light;
        key[26]=overlay;
        key[27]=variant;
        key[28]=context;
        int slot=scene.find(asset,type,key);
        if (slot<0 && !scene.recurring(asset,type,key)) return -2;
        return slot;
    }

    /** Sodium emits one complete, immutable model cuboid per call. Its
     * packed color, both matrices, light and overlay vary per instance. */
    public static void model(PoseStack.Pose pose,VertexBufferWriter out,Object asset,
                             int light,int overlay,int color,Operation<Void> original) {
        if (ENABLED && main && out instanceof VertexConsumer consumer && consumer.getClass()==BufferBuilder.class
                && out instanceof Writer w && w.opt$storage()!=null && active()) {
            int slot=lookup(asset,DefaultVertexFormat.NEW_ENTITY,pose,light,overlay,color,0);
            if (slot>=0 && replay(w,slot,dispatch==2 && boundedCow)) { modelHits++; return; }
            if (slot==-1) {
                int first=w.opt$count(),start=w.opt$storage().opt$end();
                int[] saved=key.clone();
                original.call(pose,out,asset,light,overlay,color);
                capture(asset,DefaultVertexFormat.NEW_ENTITY,w,first,start,saved);
                return;
            }
        }
        original.call(pose,out,asset,light,overlay,color);
    }

    static Writer writer(VertexConsumer out) {
        if (out.getClass()==BufferBuilder.class && out instanceof Writer w && w.opt$storage()!=null
                && VertexBufferWriter.tryOf(out)!=null) return w;
        unsupported++;
        return null;
    }
    static boolean draw(VertexConsumer out,int slot) {
        Writer w=writer(out);
        return w!=null && replay(w,slot);
    }
    private static final float[] planes=new float[24];
    private static final Matrix4f planeView=new Matrix4f(),combined=new Matrix4f();
    private static final org.joml.Vector4f plane=new org.joml.Vector4f();
    private static int planeFrame=-1;
    private static long clipped,skipped,skippedBytes;
    private static boolean outside(int slot) {
        var view=RenderSystem.getModelViewMatrix();
        if (planeFrame!=frame || !planeView.equals(view)) {
            planeFrame=-1;
            combined.set(projection).mul(view);
            for (int i=0;i<6;i++) {
                combined.frustumPlane(i,plane);
                if (!plane.isFinite()) return false;
                for (int j=0;j<4;j++) planes[i*4+j]=plane.get(j);
            }
            planeView.set(view);
            planeFrame=frame;
        }
        return !scene.intersects(slot,planes);
    }
    static boolean replay(Writer w,int slot) { return replay(w,slot,false); }
    static boolean replay(Writer w,int slot,boolean bounded) {
        long start=System.nanoTime();
        int count=scene.count(slot);
        if (bounded && GPU && outside(slot)) {
            clipped+=count/4;
        } else {
            // Exact NEW_ENTITY range. Keep builder order, count and last pointer live.
            long dst=w.opt$reserve(count);
            var stream=scene.stream(slot);
            // Iris may recycle a page at the same offset. Prove the contents,
            // never trust an address or a previous frame. All readers see full
            // bytes even when the eventual shader or index order changes.
            if (GPU && RetainedScene.unchanged(stream,MemoryUtil.memByteBuffer(dst,36*count))) {
                skipped++;
                skippedBytes+=36L*count;
            } else {
                MemoryUtil.memCopy(MemoryUtil.memAddress(stream),dst,36L*count);
                vertices+=count;
            }
        }
        replayFrame=frame;
        replayed++;
        if ((dispatch&3)==1) berHits++;
        if ((dispatch&3)>=2) entityHits++;
        packNs+=System.nanoTime()-start;
        return true;
    }

    static void capture(Object asset,Object type,Writer w,int first,int start,int[] capturedKey) {
        Storage storage=w.opt$storage();
        int count=w.opt$count()-first;
        if (storage==null || count<=0 || count%4!=0 || start<0 || storage.opt$address()==0 ||
            storage.opt$end()-start!=(long)count*RetainedScene.STRIDE) return;
        accepted++;
        originalVertices+=count;
        // Read only after emission, since reserve may have moved the backing page.
        var bytes=MemoryUtil.memByteBuffer(storage.opt$address()+start,storage.opt$end()-start);
        if (scene.add(asset,type,capturedKey,bytes)<0) overflow++;
        else { compiled++; lastCompilation=frame; }
    }

    // Diagnostics only. Record a mesh origin only on an exact same-frame address
    // match. Reallocation or a bucket collision may leave the origin unknown.
    private static final boolean TRACE=Boolean.getBoolean("opt.traceOrigin");
    private static final class Origins {
        static final long[] address=new long[262144];
        static final int[] stamp=new int[address.length],kind=new int[address.length];
        static final long[] calls=new long[4];
        static int index(long address) { return (int)((address>>>2)*2654435761L>>>14)&262143; }
    }
    public static void recordOrigin(long address) {
        if (!TRACE || !main || !RenderSystem.isOnRenderThread()) return;
        int i=Origins.index(address);
        Origins.address[i]=address;
        Origins.stamp[i]=frame;
        Origins.kind[i]=dispatch&3;
    }
    public static void snapshot() {
        HotCaches.snapshot();
        System.out.println("OPT flight "+HotCaches.plain+" "+HotCaches.unboxed+" "+TileUpload.deferred+" "+TileUpload.consumed);
        if (TRACE) System.out.println("OPT origins unknown/BER/entity/drop "+java.util.Arrays.toString(Origins.calls));
        System.out.println("OPT storage resident="+resident.bytes()+" mapped="+InstancePages.mappedBytes()+
            " scene="+(scene==null?0:scene.bytes()));
        System.out.println("OPT window entered="+entered+" admitted="+accepted+" deferred="+AtlasReload.deferred+" allowed="+AtlasReload.allowed+
            " tables="+tableCalls+" parts="+partCalls+" partHits="+partHits+" cubes="+cubeCalls+" cubeHits="+cubeHits+
            " rankReuses="+orders.reused+" radixPasses="+orders.passes+" sortHits="+sortHits+" sortMiss="+sortMiss+" directQuads="+directQuads+
            " depthHits="+depthHits+" sortNs="+sortNs+" replayNs="+packNs+" replayBytes="+(vertices*36)+
            " lookups="+resident.lookups+" fallbackLookups="+resident.fallbackLookups+" probes="+resident.probes+
            " matched="+resident.matched+" matchedBytes="+resident.compared+" copiedBytes="+resident.copied+
            " lookupNs="+resident.lookupNs+" prepared="+InstancePages.prepared+" empty="+InstancePages.empty+
            " fenceBusy="+InstancePages.fenceBusy+
            " dropQuads="+dropQuads+" normalSkips="+normalSkips+
            " compiled="+compiled+" overflow="+overflow+" unsupported="+unsupported+
            " berCalls="+berCalls+" entityCalls="+entityCalls+
            " berHits="+berHits+" entityHits="+entityHits+" modelHits="+modelHits+" bakedHits="+bakedHits+
            " clipped="+clipped+" skipped="+skipped+" skippedBytes="+skippedBytes+
            " replayed="+replayed +Instances.counters()+
            " gpuHits="+resident.hits+" uploads="+resident.uploads+" gpuMiss="+resident.misses);
    }

    public static void clear() {
        if (!ENABLED || !RenderSystem.isOnRenderThread()) return;
        if (viewsSeen>0) System.out.println("OPT retained views="+viewsSeen+" entered="+entered+" admitted="+accepted+
            " tables="+tableCalls+" parts="+partCalls+" partHits="+partHits+" cubes="+cubeCalls+" cubeHits="+cubeHits+
            " unsupported="+unsupported+" compiled="+compiled+" replayed="+replayed+" originalVertices="+originalVertices+
            " emitted="+vertices+" overflow="+overflow+" nativeUsed="+(scene==null?0:scene.bytes())+
            " packNs="+packNs+" gpuHits="+(resident.hits+InstancePages.reused)+" uploads="+resident.uploads+" gpuMiss="+resident.misses+
            " gpuBytes="+resident.gpuBytes()+" submitNs="+resident.nanos+" lastCompileFrame="+lastCompilation);
        resident.clear();
        if (scene!=null) scene.reset();
        trees.clear();
        orders.clear();
    }
}
