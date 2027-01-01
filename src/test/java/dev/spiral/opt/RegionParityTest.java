package dev.spiral.opt;

import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.util.*;
import java.util.jar.JarFile;
import org.junit.Test;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import static org.junit.Assert.*;
import static org.objectweb.asm.Opcodes.*;

/** Run both pinned loop bodies. Substitute only the clock, game objects and upload sink. */
public class RegionParityTest {
    private final RegionMemo memo = new RegionMemo(false);
    private final Tile[] tiles = new Tile[64];
    private final int[] pixels = new int[64];
    private final List<Integer> order = new ArrayList<>();
    private int reads;

    public final class Tile {
        final int index;
        int color, timer;
        boolean dirty;
        Tile(int index) { this.index = index; }
        public boolean canUpload() { return true; }
        public boolean hasSourceData() { return true; }
        public boolean shouldIncludeInCache() { return true; }
        public boolean isCachePrepared() { return !dirty; }
        public boolean isUploaded() { return !dirty; }
        public boolean shouldUpload() { return dirty; }
        public int getTimer() { return timer; }
        public void decTimer() { timer--; }
        public long uploadBuffer() {
            order.add(index);
            pixels[index] = color;
            dirty = false;
            return 1;
        }
    }

    public Tile getTexture(int x, int z) { reads++; return tiles[8*x+z]; }
    public static int lookup(Object region, boolean blocked) {
        var m = ((RegionParityTest)region).memo;
        return m.lookup(m.sample(),false);
    }
    public static void remember(Object region, int a, int b, int c, int d) {
        ((RegionParityTest)region).memo.remember(RegionBranchTest.pack(a,b,c,d));
    }
    private void edit(int index, int color, int timer) {
        memo.begin("edit");
        var tile = tiles[index] = new Tile(index);
        tile.color = color;
        tile.timer = timer;
        tile.dirty = true;
        memo.end();
    }

    private static Method replay(boolean patched) throws Exception {
        var node = new ClassNode();
        try (var jar = new JarFile(System.getProperty("flight.xaero"))) {
            new ClassReader(jar.getInputStream(jar.getJarEntry("xaero/map/MapProcessor.class")))
                    .accept(node,ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        if (patched) RegionPatch.apply(node);
        var loop = node.methods.stream().filter(m -> m.name.equals("onRenderProcess")).findFirst().orElseThrow();
        String sink = Type.getInternalName(RegionParityTest.class);
        var writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        writer.visit(V21,ACC_PUBLIC,sink+"Replay",null,"java/lang/Object",null);
        var out = writer.visitMethod(ACC_PUBLIC|ACC_STATIC,"run","(L"+sink+";JJ)J",null,null);
        out.visitCode();
        out.visitVarInsn(ALOAD,0); out.visitVarInsn(ASTORE,32);
        out.visitVarInsn(LLOAD,1); out.visitVarInsn(LSTORE,23); // budget
        out.visitVarInsn(LLOAD,3); out.visitVarInsn(LSTORE,21); // deadline
        for (int i : new int[]{8,12}) { out.visitInsn(ACONST_NULL); out.visitVarInsn(ASTORE,i); }
        for (int i : new int[]{11,25}) { out.visitInsn(ICONST_0); out.visitVarInsn(ISTORE,i); }
        out.visitInsn(ICONST_0);
        boolean copying = false, finished = false;
        for (var n : loop.instructions) {
            if (!copying) {
                copying = n instanceof MethodInsnNode f && f.name.equals("cleanAndCacheRequestsBlocked");
                continue;
            }
            if (patched ? n instanceof MethodInsnNode call && call.name.equals("remember")
                        : n instanceof IincInsnNode inc && inc.var == 39) finished = true;
            if (finished && n instanceof VarInsnNode v && v.var == 38 && v.getOpcode() == ILOAD) {
                for (int i=35; i<=38; i++) out.visitVarInsn(ILOAD,i);
                out.visitMethodInsn(INVOKESTATIC,Type.getInternalName(RegionBranchTest.class),"pack","(IIII)I",false);
                out.visitInsn(I2L);
                out.visitVarInsn(LLOAD,23); out.visitIntInsn(BIPUSH,8); out.visitInsn(LSHL);
                out.visitInsn(LOR); out.visitInsn(LRETURN);
                break;
            }
            if (n instanceof FieldInsnNode) {
                out.visitInsn(POP); out.visitInsn(ACONST_NULL);
            } else if (n instanceof MethodInsnNode f) {
                switch (f.name) {
                    case "lookup", "remember" -> out.visitMethodInsn(INVOKESTATIC,sink,f.name,f.desc,false);
                    case "nanoTime" -> out.visitInsn(LCONST_0);
                    case "getTexture" -> out.visitMethodInsn(INVOKEVIRTUAL,sink,f.name,"(II)L"+sink+"$Tile;",false);
                    case "preUpload", "postUpload", "uploadBuffer" -> {
                        for (var arg : Type.getArgumentTypes(f.desc)) {
                            assertEquals(1,arg.getSize());
                            out.visitInsn(POP);
                        }
                        if (f.name.equals("uploadBuffer"))
                            out.visitMethodInsn(INVOKEVIRTUAL,sink+"$Tile",f.name,"()J",false);
                        else out.visitInsn(POP); // prepared buffers, cleanup disabled
                    }
                    default -> out.visitMethodInsn(INVOKEVIRTUAL,sink+"$Tile",f.name,f.desc,false);
                }
            } else n.accept(out);
        }
        out.visitMaxs(0,0); out.visitEnd(); writer.visitEnd();
        return MethodHandles.lookup().defineHiddenClass(writer.toByteArray(),true).lookupClass()
                .getMethod("run",RegionParityTest.class,long.class,long.class);
    }

    @Test public void fixedCameraAndTerrainChange() throws Exception {
        var stock = replay(false);
        var fast = replay(true);
        var other = new RegionParityTest();
        for (int frame=0; frame<9; frame++) {
            for (var scene : List.of(this,other)) {
                scene.reads = 0;
                if (frame == 0) scene.edit(12,0xff112233,0);
                if (frame == 3) {
                    scene.edit(63,0xff334455,0);
                    scene.edit(12,0xff112234,1);
                    scene.edit(2,0xffabcdef,0);
                }
            }
            long deadline = frame == 3 ? 0 : 1;
            assertEquals(stock.invoke(null,this,1L,deadline),fast.invoke(null,other,1L,deadline));
            assertEquals(64,reads);
            if (frame == 2 || frame == 8) assertEquals(0,other.reads);
            assertEquals(order,other.order);
            assertArrayEquals(pixels,other.pixels);
            for (int i=0; i<64; i++) if (tiles[i] != null) {
                assertEquals(tiles[i].dirty,other.tiles[i].dirty);
                assertEquals(tiles[i].timer,other.tiles[i].timer);
            }
            if (frame == 3) assertEquals(List.of(12),order);
        }
        assertEquals(List.of(12,2,63,12),order);
        assertEquals(0xff112234,pixels[12]);
    }
}
