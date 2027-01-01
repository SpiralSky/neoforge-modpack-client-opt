package dev.spiral.opt;

import java.io.*;
import java.net.URL;
import java.nio.file.Path;
import java.util.*;
import java.util.jar.JarFile;
import org.junit.Test;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import org.objectweb.asm.util.CheckClassAdapter;
import static org.junit.Assert.*;

public class FramePacingTest {
    @Test public void budgets() {
        FramePacing.configure(true, true);
        try {
            assertEquals(450000, FramePacing.capMapWriterBudgetNs(4348000,false));
            assertEquals(4348000, FramePacing.capMapWriterBudgetNs(4348000,true));
            assertEquals(1, FramePacing.capMinimapWriterBudgetNs(1));
            assertEquals(450000, FramePacing.capMinimapWriterBudgetNs(4348000));
            assertEquals(3000000, FramePacing.mapBaseFloorNs(3000000,true));
            assertEquals(1000000, FramePacing.mapUploadFloorNs(1000000,true));
            assertEquals(1000000, FramePacing.mapBaseFloorNs(3000000,false));
            assertEquals(350000, FramePacing.mapUploadFloorNs(1000000,false));
            assertEquals(500000, FramePacing.sodiumUploadFloorNs(2000000));
        } finally { FramePacing.configure(false,false); }
        assertEquals(2000000, FramePacing.sodiumUploadFloorNs(2000000));
        assertEquals(4348000, FramePacing.capMapWriterBudgetNs(4348000,false));
    }

    @Test public void probeIgnoresIncompleteFramesAndResets() {
        SpikeBudgetProbe.beginFrame(1);
        assertNull(SpikeBudgetProbe.endFrame(4170001));
        SpikeBudgetProbe.beginFrame(System.nanoTime());
        SpikeBudgetProbe.enter(2);
        assertNull(SpikeBudgetProbe.endFrame(System.nanoTime()+5000000));
        SpikeBudgetProbe.beginFrame(1);
        assertEquals("SPIKE ns=4170001 mapW=0 miniW=0 mapP=0 sodU=0 other=4170001",
                SpikeBudgetProbe.endFrame(4170002));
        assertNull(SpikeBudgetProbe.endFrame(9000000));
    }

    @Test public void archivedTargets() throws Exception {
        var paths = new ArrayList<URL>();
        paths.add(FramePacing.class.getProtectionDomain().getCodeSource().getLocation());
        for (String p : System.getProperty("flight.verifyClasspath").split(File.pathSeparator))
            paths.add(Path.of(p).toUri().toURL());
        for (var target : FramePacingPatch.Target.values()) {
            try (var jar = new JarFile(System.getProperty("flight."+target.archive))) {
                byte[] raw = jar.getInputStream(jar.getJarEntry(target.owner+".class")).readAllBytes();
                for (int mode=1; mode<=3; mode++) {
                    var c = new ClassNode();
                    new ClassReader(raw).accept(c, ClassReader.EXPAND_FRAMES);
                    FramePacingPatch.apply(c, (mode&1)!=0, (mode&2)!=0);
                    var m = target.method(c);
                    new Analyzer<>(new BasicVerifier()).analyze(c.name,m);
                    int caps=0, probes=0;
                    for (var n : m.instructions) if (n instanceof MethodInsnNode call) {
                        if (call.owner.endsWith("/FramePacing")) caps++;
                        if (call.owner.endsWith("/SpikeBudgetProbe") && call.name.equals("enter")) probes++;
                    }
                    assertEquals((mode&1)==0 ? 0 : target==FramePacingPatch.Target.PROCESSOR ? 2 : 1,caps);
                    assertEquals(mode>>1,probes);
                    try (var loader = new MinimapFboPatchTest.Fixture(paths.toArray(URL[]::new))) {
                        var output = new ClassWriter(ClassWriter.COMPUTE_FRAMES) {
                            @Override protected ClassLoader getClassLoader() { return loader; }
                        };
                        c.accept(output);
                        byte[] bytes = output.toByteArray();
                        assertEquals(c.name.replace('/','.'),loader.verify(bytes).getName());
                        var diagnostics = new StringWriter();
                        CheckClassAdapter.verify(new ClassReader(bytes),loader,false,new PrintWriter(diagnostics));
                        assertEquals("",diagnostics.toString());
                    }
                    assertThrows(IllegalStateException.class, () -> FramePacingPatch.apply(c,true,true));
                }
                var broken = new ClassNode();
                new ClassReader(raw).accept(broken,0);
                for (var n : target.method(broken).instructions)
                    if (n instanceof LdcInsnNode ldc && ldc.cst instanceof Long) ldc.cst = -1L;
                assertThrows(IllegalStateException.class, () -> FramePacingPatch.apply(broken,true,false));
            }
        }
    }
}
