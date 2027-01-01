package dev.spiral.opt;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.jar.JarFile;
import org.junit.Test;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import org.objectweb.asm.util.CheckClassAdapter;
import static org.junit.Assert.*;
import static org.objectweb.asm.Opcodes.*;

public class MinimapFboPatchTest {
    static class Fixture extends URLClassLoader {
        Fixture(URL[] paths) { super(paths, ClassLoader.getPlatformClassLoader()); }
        Class<?> verify(byte[] bytes) {
            var type = defineClass(null, bytes, 0, bytes.length);
            resolveClass(type);
            type.getDeclaredMethods(); // trigger JVM verification, never initialize game classes
            return type;
        }
    }

    @Test public void usesRealDimensionId() throws Exception {
        var bridge = new ClassNode();
        try (var in = getClass().getResourceAsStream("MinimapFboBridge.class")) {
            new ClassReader(in).accept(bridge, 0);
        }
        var calls = new HashSet<String>();
        for (var method : bridge.methods) for (var n : method.instructions)
            if (n instanceof MethodInsnNode call && call.owner.equals("xaero/map/MapProcessor"))
                calls.add(call.name + call.desc);
        assertTrue(calls.contains("getCurrentDimId()Ljava/lang/String;"));
        assertFalse(calls.contains("getCurrentDimension()Ljava/lang/String;"));
    }

    @Test public void pinnedRenderer() throws Exception {
        var jar = Path.of(System.getProperty("flight.minimap"));
        assertTrue(TextureScan.pinned(jar, MinimapFboPatch.SHA));
        assertFalse(TextureScan.pinned(Path.of(System.getProperty("flight.xaero")), MinimapFboPatch.SHA));
        var c = new ClassNode();
        try (var file = new JarFile(jar.toFile())) {
            var entry = file.getJarEntry(MinimapFboPatch.RENDERER+".class");
            new ClassReader(file.getInputStream(entry)).accept(c, ClassReader.EXPAND_FRAMES);
        }
        MinimapFboPatch.apply(c);
        assertThrows(IllegalArgumentException.class, () -> MinimapFboPatch.apply(c));
        var paths = new ArrayList<URL>();
        paths.add(MinimapFboCache.class.getProtectionDomain().getCodeSource().getLocation());
        for (var path : System.getProperty("flight.verifyClasspath").split(File.pathSeparator))
            paths.add(Path.of(path).toUri().toURL());
        try (var loader = new Fixture(paths.toArray(URL[]::new))) {
            var output = new ClassWriter(ClassWriter.COMPUTE_FRAMES) {
                @Override protected ClassLoader getClassLoader() { return loader; }
            };
            c.accept(output);
            byte[] bytes = output.toByteArray();
            assertEquals(c.name.replace('/', '.'), loader.verify(bytes).getName());
            var diagnostics = new StringWriter();
            CheckClassAdapter.verify(new ClassReader(bytes), loader, false, new PrintWriter(diagnostics));
            assertEquals("", diagnostics.toString());
            Class<?> bridge = loader.loadClass("dev.spiral.opt.MinimapFboBridge");
            var descriptors = new HashSet<String>();
            for (var method : bridge.getDeclaredMethods())
                descriptors.add(method.getName()+Type.getMethodDescriptor(method));
            for (var m : c.methods) {
                for (var n : m.instructions)
                    if (n instanceof MethodInsnNode call && call.owner.endsWith("/MinimapFboBridge")
                            && !call.name.equals("<init>")) assertTrue(descriptors.contains(call.name+call.desc));
                if (m.name.equals("renderChunksToFBO")) verifyHit(c, m);
                if (m.name.equals("loadFrameBuffer") || m.name.equals("deleteFramebuffers"))
                    assertEquals("invalidate", ((MethodInsnNode)m.instructions.get(2)).name);
            }
            var min = bridge.getDeclaredMethod("min", int.class, double.class);
            var max = bridge.getDeclaredMethod("max", int.class, double.class);
            min.setAccessible(true);
            max.setAccessible(true);
            for (int x=-129; x<=129; x++) for (double span : new double[]{32, 63.5, 64, 128.25}) {
                assertEquals((int)Math.floor((x-span)/64), min.invoke(null, x, span));
                assertEquals((int)Math.floor((x+1+span)/64), max.invoke(null, x, span));
            }
        }
    }

    private static void verifyHit(ClassNode c, MethodNode m) throws AnalyzerException {
        var frames = new Analyzer<>(new BasicVerifier()).analyze(c.name, m);
        var calls = new ArrayList<String>();
        boolean hit = false;
        for (var n=m.instructions.getFirst(); n!=null; n=n.getNext()) {
            if (n instanceof MethodInsnNode call) {
                calls.add(call.name);
                if (call.name.equals("tryReuse")) hit = true;
                if (call.name.equals("remember")) {
                    var frame = frames[m.instructions.indexOf(n.getNext())];
                    assertEquals(0, frame.getStackSize());
                    for (int i : new int[]{0,2,4,5,6,9,12,14,16,20,21,22,23,40,41,43,45,46,47})
                        assertNotEquals("local "+i, BasicValue.UNINITIALIZED_VALUE, frame.getLocal(i));
                    break;
                }
            }
            if (hit && n instanceof JumpInsnNode j && j.getOpcode()!=IFEQ) n=j.label;
        }
        int pos = -1;
        for (String name : List.of("flush","triggerBatchingBuffersFlush","bindAsMainTarget","tryReuse",
                "setupForFlatItems","defaultOrtho","pushMatrix","identity","getRenderAngle",
                "getBetterPVPRenderTypeBuffers","disableBlend","endBatch","unbindWrite","remember")) {
            assertTrue(name, calls.indexOf(name)>pos);
            pos = calls.indexOf(name);
        }
        assertTrue(Collections.disjoint(calls, List.of("glClear","_clear","drawMinimap","getBuffer")));
    }
}
