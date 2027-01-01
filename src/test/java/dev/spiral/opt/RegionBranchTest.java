package dev.spiral.opt;

import java.lang.invoke.MethodHandles;
import java.util.jar.JarFile;
import org.junit.Test;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import static org.junit.Assert.*;
import static org.objectweb.asm.Opcodes.*;

/** Execute the injected branch and original outer loop with a counting slot sink. */
public class RegionBranchTest {
    private static int result, reads, publishes;
    public static int lookup(Object region, boolean blocked) { return result; }
    public static void remember(Object region, int a, int b, int c, int d) {
        assertEquals(7,pack(a,b,c,d));
        publishes++;
    }
    public static int pack(int a, int b, int c, int d) {
        return a + 2*b + 4*c + 8*d;
    }
    public static void read() { reads++; }

    @Test public void actualLoopEdges() throws Exception {
        var node = new ClassNode();
        try (var jar = new JarFile(System.getProperty("flight.xaero"))) {
            new ClassReader(jar.getInputStream(jar.getJarEntry("xaero/map/MapProcessor.class")))
                    .accept(node,ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        RegionPatch.apply(node);
        var original = node.methods.stream().filter(m -> m.name.equals("onRenderProcess")).findFirst().orElseThrow();
        String sink = Type.getInternalName(RegionBranchTest.class);
        var writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        writer.visit(V21,ACC_PUBLIC,sink+"Replay",null,"java/lang/Object",null);
        var out = writer.visitMethod(ACC_PUBLIC|ACC_STATIC,"run","()I",null,null);
        out.visitCode();
        out.visitInsn(ACONST_NULL);
        out.visitVarInsn(ASTORE,32);
        out.visitInsn(ICONST_0);
        boolean copying = false, slot = false, published = false;
        for (var n : original.instructions) {
            if (n instanceof MethodInsnNode f && f.name.equals("cleanAndCacheRequestsBlocked")) {
                copying = true;
                continue;
            }
            if (!copying) continue;
            if (n instanceof IincInsnNode inc && inc.var == 40) slot = false;
            if (slot) continue;
            if (n instanceof MethodInsnNode f) {
                if (f.name.equals("getTexture")) {
                    out.visitInsn(POP2);
                    out.visitInsn(POP);
                    out.visitMethodInsn(INVOKESTATIC,sink,"read","()V",false);
                    slot = true;
                    continue;
                }
                if (f.name.equals("remember")) published = true;
                f.owner = sink;
            }
            if (published && n instanceof VarInsnNode v && v.var == 38 && v.getOpcode() == ILOAD) {
                for (int i=35; i<=38; i++) out.visitVarInsn(ILOAD,i);
                out.visitMethodInsn(INVOKESTATIC,sink,"pack","(IIII)I",false);
                out.visitInsn(IRETURN);
                break;
            }
            n.accept(out);
        }
        out.visitMaxs(0,0);
        out.visitEnd();
        writer.visitEnd();
        var run = MethodHandles.lookup().defineHiddenClass(writer.toByteArray(),true).lookupClass().getMethod("run");
        for (result=-1; result<16; result++) {
            reads = publishes = 0;
            assertEquals(result < 0 ? 7 : result,run.invoke(null));
            assertEquals(result < 0 ? 64 : 0,reads);
            assertEquals(result < 0 ? 1 : 0,publishes);
        }
    }
}
