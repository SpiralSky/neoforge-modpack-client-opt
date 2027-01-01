package dev.spiral.opt;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.*;

import com.mojang.blaze3d.vertex.*;
import java.util.List;
import net.minecraft.client.*;
import net.minecraft.client.color.item.ItemColors;
import net.minecraft.client.particle.*;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.FastColor.ARGB32;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;

public final class Pipeline {
    public interface Indexed { Presence opt$presence(); }
    public interface Renderer {}
    public static final int BLOCK = 48, ENTITY = 96, EFFECT = 64;

    public static boolean empty(ClientLevel level, Iterable<?> all, int kind, String id) {
        return Settings.INSTANCE.compileFor(id) && RenderSystem.isOnRenderThread()
            && level instanceof Indexed index && index.opt$presence().empty(all,kind);
    }

    /** Only query the frustum and optional occlusion provider outside the protected radius. */
    public static boolean skip(Object target, AABB box, Vec3 camera, Frustum frustum, int range) {
        double distance = box.distanceToSqr(camera);
        if (!(distance > 1024) || !Double.isFinite(distance)) return false;
        return Budget.CLIENT.skip(distance,range,false)
            || (frustum != null && !frustum.isVisible(box))
            || (target != null && Occlusion.hidden(target));
    }

    private static final QuadScratch SCRATCH = new QuadScratch();

    /** Replay in source order. Only the geometry and tint indices survive this call. */
    public static boolean submit(PoseStack.Pose pose, VertexConsumer out, List<BakedQuad> list,
                                 ItemColors colors, ItemStack item, float r, float g, float b,
                                 int light, int overlay) {
        var batch = Draws.compile(list);
        if (batch == null) return false;
        boolean isItem = item != null;
        int[] saved=null;
        Retained.Writer capture=null;
        int first=0,start=0;
        if (Retained.ENABLED && out.getClass()==BufferBuilder.class && out instanceof Retained.Writer w
                && w.opt$storage()!=null && Retained.active() && untinted(batch)) {
            int slot=Retained.lookup(batch,DefaultVertexFormat.NEW_ENTITY,pose,light,overlay,isItem ? 1 : 0,1);
            if (slot>=0 && Retained.draw(out,slot)) {
                Retained.bakedHits++;
                return true;
            }
            if (slot==-1) {
                saved=Retained.key.clone();
                capture=w;
                first=w.opt$count();
                start=w.opt$storage().opt$end();
            }
        }
        boolean color = isItem && !item.isEmpty();
        r = Mth.clamp(r,0,1);
        g = Mth.clamp(g,0,1);
        b = Mth.clamp(b,0,1);
        // NeoForge's scalar item overload expands to two four-element arrays.
        // Preserve scalar overrides on wrappers, mod consumers and recursive draws.
        boolean fast = isItem && out.getClass() == BufferBuilder.class && SCRATCH.acquire(light);
        try {
            for (int i=0; i<batch.geometry().length; i++) {
                var quad = batch.geometry()[i];
                int tint = batch.tints()[i];
                if (!isItem) {
                    out.putBulkData(pose,quad,tint == -1 ? 1 : r,tint == -1 ? 1 : g,
                                    tint == -1 ? 1 : b,1,light,overlay);
                    continue;
                }
                int c = color && tint != -1 ? colors.getColor(item,tint) : -1;
                float red = ARGB32.red(c)/255f, green = ARGB32.green(c)/255f;
                float blue = ARGB32.blue(c)/255f, alpha = ARGB32.alpha(c)/255f;
                if (fast)
                    out.putBulkData(pose,quad,SCRATCH.brightness,red,green,blue,alpha,SCRATCH.lights,overlay,true);
                else out.putBulkData(pose,quad,red,green,blue,alpha,light,overlay,true);
            }
        } finally {
            if (fast) SCRATCH.release();
        }
        if (capture!=null) Retained.capture(batch,DefaultVertexFormat.NEW_ENTITY,capture,first,start,saved);
        return true;
    }

    private static boolean untinted(DrawRegistry.Batch<BakedQuad> batch) {
        for (int tint:batch.tints()) if (tint!=-1) return false;
        return true;
    }

    public static boolean entity(boolean visible, Entity e, double x, double y, double z) {
        if (!visible || !Settings.INSTANCE.adaptive() || e.noCulling ||
                !DrawRegistry.supports(BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getNamespace()))
            return visible;
        var mc = Minecraft.getInstance();
        var camera = mc.gameRenderer.getMainCamera().getPosition();
        if (camera.x != x || camera.y != y || camera.z != z || mc.level != e.level() || e.hasCustomName()
                || e.isVehicle() || e.isPassenger() || mc.shouldEntityAppearGlowing(e) || Occlusion.shadowPass())
            return true;
        // Keep the renderer's own frustum decision, including extended models and leashes.
        return !Pipeline.skip(e,e.getBoundingBoxForCulling(),camera,null,Pipeline.ENTITY);
    }

    public static boolean block(boolean visible, BlockEntity be, Camera camera, BlockEntityRenderer<BlockEntity> renderer) {
        if (!visible || !Settings.INSTANCE.adaptive() || !(renderer instanceof Pipeline.Renderer)) return visible;
        var mc = Minecraft.getInstance();
        if (mc.level != be.getLevel() || camera != mc.gameRenderer.getMainCamera()
                || !DrawRegistry.supports(BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(be.getType()).getNamespace())
                || renderer.shouldRenderOffScreen(be) || Occlusion.shadowPass()) return true;
        var frustum = mc.levelRenderer.getFrustum();
        return frustum == null || !Pipeline.skip(be,renderer.getRenderBoundingBox(be),
            camera.getPosition(),frustum,Pipeline.BLOCK);
    }

    public static boolean particle(Particle p, Camera camera, float delta) {
        return !Settings.INSTANCE.particles() || !Budget.CLIENT.busy() || !(p instanceof TextureSheetParticle)
            || Occlusion.shadowPass() || !skip(null,p.getRenderBoundingBox(delta),camera.getPosition(),null,EFFECT);
    }

    public static boolean trail(Vec3 start, Vec3 end) {
        if (!Settings.INSTANCE.lights() || !Budget.CLIENT.busy() || !DrawRegistry.supports("tacz")
                || Settings.INSTANCE.excluded().contains("tacz_x_guns_lights_addon")) return true;
        var mc = Minecraft.getInstance();
        if (mc.level == null || !mc.isSameThread() || Occlusion.shadowPass()) return true;
        var eye = mc.gameRenderer.getMainCamera().getPosition();
        double x = Budget.axis(start.x,end.x,eye.x), y = Budget.axis(start.y,end.y,eye.y);
        double z = Budget.axis(start.z,end.z,eye.z), distance = x*x+y*y+z*z;
        return !Double.isFinite(distance) || !Budget.CLIENT.skip(distance,EFFECT,false);
    }
}
