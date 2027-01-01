package dev.spiral.opt;

import dev.spiral.opt.kitd.TailPhaseProbe;
import java.lang.reflect.InvocationTargetException;
import org.junit.Test;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import static org.junit.Assert.*;

public class TailPatchTest {
    public static class Fixture {
        public static int work(int mode, RuntimeException failure) {
            if (mode == 2) return Integer.parseInt("invalid");
            try {
                if (mode == 1) throw failure;
                if (mode == 3) throw new IllegalArgumentException();
            } catch (IllegalArgumentException caught) {
                return 27;
            }
            return 42;
        }
    }

    @Test public void transformedExceptionsAndReturns() throws Exception {
        assertTrue(Settings.DEFAULTS.contains("tailPhaseProbe=false"));
        for (boolean legacy : new boolean[]{false,true}) {
            var c = new ClassNode();
            new ClassReader(Fixture.class.getName()).accept(c, ClassReader.EXPAND_FRAMES);
            var method = c.methods.stream().filter(m -> m.name.equals("work")).findFirst().orElseThrow();
            TailPatch.wrap(method, legacy ? "dev/spiral/opt/SpikeBudgetProbe" : TailPatch.RUNTIME, legacy ? 0 : 4);
            var out = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            c.accept(out);
            var bytes = out.toByteArray();
            var fixture = new ClassLoader(getClass().getClassLoader()) {
                Class<?> load() { return defineClass(null, bytes, 0, bytes.length); }
            }.load().getMethod("work", int.class, RuntimeException.class);
            var failure = new RuntimeException();
            long now = System.nanoTime();
            if (legacy) SpikeBudgetProbe.beginFrame(now);
            else TailRuntime.PROBE.beginFrame(now);
            assertSame(failure, assertThrows(InvocationTargetException.class,
                    () -> fixture.invoke(null, 1, failure)).getCause());
            assertTrue(assertThrows(InvocationTargetException.class,
                    () -> fixture.invoke(null, 2, failure)).getCause() instanceof NumberFormatException);
            assertEquals(27, fixture.invoke(null, 3, failure));
            assertEquals(42, fixture.invoke(null, 0, failure));
            long end = System.nanoTime() + 5_000_000;
            if (legacy) assertNotNull(SpikeBudgetProbe.endFrame(end));
            else {
                assertTrue(TailRuntime.PROBE.endFrame(end));
                assertEquals(4, TailRuntime.PROBE.drain()[0].tickCount);
            }
        }
    }

    @Test public void pinsAccessTransformedLevelRendererAndRejectsChangedBody() throws Exception {
        final String owner = "net/minecraft/client/renderer/LevelRenderer";
        for (int mode = 0; mode < 3; mode++) {
            var node = new ClassNode();
            try (var jar = new java.util.jar.JarFile(System.getProperty("kit.client"))) {
                new ClassReader(jar.getInputStream(jar.getJarEntry(owner + ".class"))).accept(node, ClassReader.EXPAND_FRAMES);
            }
            var entity = node.methods.stream().filter(m -> m.name.equals("renderEntity")).findFirst().orElseThrow();
            if (mode > 0) entity.access = (entity.access & ~(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL)) | Opcodes.ACC_PUBLIC;
            if (mode == 2) entity.instructions.insert(new InsnNode(Opcodes.NOP));
            var patch = new TailPatch();
            patch.pin(node);
            patch.apply(node);
            var ids = new java.util.TreeSet<Integer>();
            for (var method : node.methods) {
                for (var instruction : method.instructions) {
                    if (instruction instanceof MethodInsnNode call && call.owner.equals(TailPatch.RUNTIME)
                            && call.name.equals("enter")) ids.add(((IntInsnNode) call.getPrevious()).operand);
                }
            }
            assertEquals(mode == 2 ? java.util.Set.of() : java.util.Set.of(6, 19, 22, 23, 24), ids);
        }
    }

    @Test public void runtimeIdsMatchDrainColumns() {
        assertEquals(TailPhaseProbe.MAX_SITES, TailPatch.FRAME);
        assertEquals(TailPatch.FRAME + 1, TailPatch.CLOSE);
        assertEquals(TailPatch.CLOSE + 1, TailPatch.SITES.size());
        for (int i = 0; i < TailPatch.SITES.size(); i++) assertEquals(i, TailPatch.SITES.get(i).id());
        assertEquals("runTick", TailPatch.SITES.get(TailPatch.FRAME).name());
        assertEquals("close", TailPatch.SITES.get(TailPatch.CLOSE).name());
    }

    @Test public void renderChildrenAreExclusiveAndScoped() {
        var p = new TailPhaseProbe(0, 1);
        p.beginFrame(0);
        assertEquals(-1, p.enter(18, 1));
        int game = p.enter(5, 2);
        int bridge = p.enter(14, 3);
        int level = p.enter(6, 4);
        int stage = p.enter(25, 5);
        int veil = p.enter(8, 6);
        p.exitTo(veil, 8);
        p.exitTo(stage, 10);
        p.exitTo(level, 11);
        p.exitTo(bridge, 12);
        int hud = p.enter(16, 13);
        p.exitTo(hud, 17);
        p.exitTo(game, 18);
        assertTrue(p.endFrame(20));
        var sample = p.drain()[0];
        assertEquals(26, sample.siteNs.length);
        assertEquals(3, sample.siteNs[5]);
        assertEquals(2, sample.siteNs[14]);
        assertEquals(2, sample.siteNs[6]);
        assertEquals(3, sample.siteNs[25]);
        assertEquals(2, sample.siteNs[8]);
        assertEquals(4, sample.siteNs[16]);
        assertEquals(4, sample.residualNs());
    }

    private static void frames() {
        for (int i=0; i<20_000; i++) {
            TailRuntime.begin();
            int game = TailRuntime.enter(5);
            for (int site=0; site<TailPhaseProbe.MAX_SITES; site++) TailRuntime.exitTo(TailRuntime.enter(site));
            TailRuntime.exitTo(game);
            TailRuntime.PROBE.endFrame(System.nanoTime() + 5_000_000);
        }
    }

    @Test public void hotPathAllocatesNoBytesAfterWarmup() {
        var bean = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        frames();
        frames();
        long start = bean.getCurrentThreadAllocatedBytes();
        frames();
        long bytes = bean.getCurrentThreadAllocatedBytes() - start;
        assertEquals(0, bytes);
        assertEquals(256, TailRuntime.PROBE.drain().length);
    }
}
