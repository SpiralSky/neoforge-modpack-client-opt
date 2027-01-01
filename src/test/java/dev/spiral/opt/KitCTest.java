package dev.spiral.opt;

import com.sun.management.ThreadMXBean;
import dev.tr7zw.entityculling.access.Cullable;
import java.io.File;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.nio.file.Path;
import java.util.*;
import java.util.jar.JarFile;
import net.minecraft.util.CubicSampler;
import net.minecraft.world.phys.Vec3;
import org.junit.Test;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import static org.junit.Assert.*;

public class KitCTest {
    private static final CubicSamplerFast.Rgb24Fetcher<int[]> RGB =
        (seed,x,y,z) -> seed[0] ^ x*1789111 ^ y*382733 ^ z*7352377;

    @Test public void channelsMatchVanillaEvenWhenSourceChanges() {
        var random=new Random(597);
        int[] seed={0};
        double[] out=new double[3];
        for (int i=0;i<512;i++) {
            var pos=i<8 ? new Vec3(-2,0,0.5) : new Vec3(random.nextDouble(-7500000,7500000),
                random.nextDouble(-64,128),random.nextDouble(-7500000,7500000));
            seed[0]=random.nextInt();
            Vec3 ref=CubicSampler.gaussianSampleVec3(pos,(x,y,z)->Vec3.fromRGB24(RGB.fetchRgb24(seed,x,y,z)));
            assertSame(out,CubicSamplerFast.sampleRgb24ExactDiv(pos.x,pos.y,pos.z,seed,RGB,out));
            assertEquals(Double.doubleToRawLongBits(ref.x),Double.doubleToRawLongBits(out[0]));
            assertEquals(Double.doubleToRawLongBits(ref.y),Double.doubleToRawLongBits(out[1]));
            assertEquals(Double.doubleToRawLongBits(ref.z),Double.doubleToRawLongBits(out[2]));
        }
    }

    private static volatile double sink;
    private static long measure(ThreadMXBean bean, boolean fast) {
        int[] seed={0};
        double[] out=new double[3];
        var pos=new Vec3(-4.3,0.2,17);
        CubicSampler.Vec3Fetcher fetch=(x,y,z)->Vec3.fromRGB24(RGB.fetchRgb24(seed,x,y,z));
        long before=bean.getCurrentThreadAllocatedBytes();
        for (int i=0;i<10000;i++) {
            seed[0]=i;
            if (fast) {
                CubicSamplerFast.sampleRgb24ExactDiv(pos.x,pos.y,pos.z,seed,RGB,out);
                sink=out[0]+out[1]+out[2];
            } else {
                var v=CubicSampler.gaussianSampleVec3(pos,fetch);
                sink=v.x+v.y+v.z;
            }
        }
        return bean.getCurrentThreadAllocatedBytes()-before;
    }

    @Test public void steadyStateAllocation() {
        var bean=(ThreadMXBean)ManagementFactory.getThreadMXBean();
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        measure(bean,false);
        measure(bean,true);
        long vanilla=measure(bean,false), fast=measure(bean,true);
        System.out.println("Allocated bytes per 10000 calls vanilla="+vanilla+" fast="+fast);
        assertTrue(vanilla>0);
        assertEquals(0,fast);
    }

    @Test public void skyBindingRejectsDriftAndVerifies() throws Exception {
        assertTrue(Settings.DEFAULTS.contains("cubicSamplerFast=false"));
        var node=new ClassNode();
        try (var jar=new JarFile(System.getProperty("kit.client"))) {
            new ClassReader(jar.getInputStream(jar.getJarEntry(SkyPatch.TARGET.replace('.','/')+".class")))
                .accept(node,ClassReader.EXPAND_FRAMES);
        }
        var sky=node.methods.stream().filter(m->m.name.equals("getSkyColor")).findFirst().orElseThrow();
        for (var m:node.methods) if (m==sky || m.name.startsWith("lambda$getSkyColor")) {
            var nop=new InsnNode(Opcodes.NOP);
            m.instructions.insert(nop);
            assertFalse(SkyPatch.apply(node));
            m.instructions.remove(nop);
        }
        assertTrue(SkyPatch.apply(node));
        assertFalse(SkyPatch.apply(node));
        new Analyzer<>(new BasicVerifier()).analyze(node.name,sky);
        var urls=new ArrayList<URL>();
        for (String part:System.getProperty("flight.verifyClasspath").split(File.pathSeparator))
            urls.add(Path.of(part).toUri().toURL());
        try (var loader=new MinimapFboPatchTest.Fixture(urls.toArray(URL[]::new))) {
            var writer=new ClassWriter(0);
            node.accept(writer);
            assertEquals(SkyPatch.TARGET,loader.verify(writer.toByteArray()).getName());
        }
    }

    private static Cullable target(java.lang.reflect.InvocationHandler handler) {
        return (Cullable)Proxy.newProxyInstance(Cullable.class.getClassLoader(),new Class[]{Cullable.class},handler);
    }

    @Test public void archivedCullable() {
        assertFalse(Occlusion.hidden(null));
        assertFalse(Occlusion.hidden(new Object()));
        for (int state=0;state<4;state++) {
            boolean hidden=(state&1)!=0, forced=(state&2)!=0;
            assertEquals(hidden && !forced,Occlusion.hidden(target((o,m,a)->switch(m.getName()) {
                case "isCulled" -> hidden;
                case "isForcedVisible" -> { assertTrue(hidden); yield forced; }
                default -> throw new AssertionError(m);
            })));
        }
        assertFalse(Occlusion.hidden(target((o,m,a)->{throw new LinkageError();})));
        assertFalse(Occlusion.hidden(target((o,m,a)->{throw new IllegalStateException();})));
        assertThrows(AssertionError.class,()->Occlusion.hidden(target((o,m,a)->{throw new AssertionError();})));
    }

    @Test public void everyTileOriginAndStrideReplacement() throws Throwable {
        var valid=QuartCache.class.getDeclaredField("valid");
        valid.setAccessible(true);
        // Translation by any multiple of eight preserves the slot on each axis.
        for (int origin=0;origin<512;origin++) {
            var cache=new QuartCache();
            int x=(origin&7)-7, y=((origin>>3)&7)-4, z=(origin>>6)-2;
            for (int i=0;i<512;i++)
                cache.distance(1,x+(i&7),y+((i>>3)&7),z+(i>>6),0,0,0);
            for (boolean used:(boolean[])valid.get(cache)) assertTrue(used);
        }
        var cache=new QuartCache();
        for (int k=0;k<64;k++) {
            double ref=(double)FlightMicro.REFERENCE.invokeExact(1L,17*k,-k,0,0.0,0.0,0.0);
            assertEquals(ref,cache.distance(1,17*k,-k,0,0,0,0),0);
            int slots=0;
            for (boolean used:(boolean[])valid.get(cache)) if (used) slots++;
            assertEquals(Math.min(8,k+1),slots);
        }
    }
}
