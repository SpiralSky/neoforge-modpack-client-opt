package dev.spiral.opt;

import java.lang.invoke.MethodHandles;
import java.util.Map;
import java.util.jar.JarFile;
import org.junit.Test;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.*;
import org.objectweb.asm.tree.*;
import static org.junit.Assert.*;
import static org.objectweb.asm.Opcodes.*;

/** Replay the archived pause checks and monitor with a CPU pixel sink. */
public class XaeroPreUploadTest {
    public static class Region {
        public final Object writerThreadPauseSync = new Object();
        boolean paused;
        public boolean isWritingPaused() { return paused; }
    }
    public static class Tile {
        boolean dirty, fail;
        TextureScan.Dirty storage;
        void mark(boolean value) {
            if (storage!=null) storage.opt$dirty(value);
            else dirty=value;
        }
        int discovery, pixel, calls;
        final Region region = new Region();
        public boolean getToUpdateBuffers() { return storage!=null ? storage.opt$dirty() : dirty; }
        public void updateBuffers(Region processor, Object tint, Object overlay, boolean debug,
                                  Object shape, Object config) {
            assertTrue(Thread.holdsLock(region.writerThreadPauseSync));
            if (fail) throw new IllegalStateException();
            calls++;
            pixel = discovery;
            mark(false);
        }
    }
    public abstract static class Leaf {
        public Tile tileChunk = new Tile();
        public abstract void preUpload(Region processor, Object tint, Object overlay,
                                       Region region, boolean debug, Object shape, Object config);
        void upload(Region processor) {
            preUpload(processor,null,null,tileChunk.region,false,null,null);
        }
    }

    private static Leaf replay(boolean optimized) throws Exception {
        String name = "xaero/map/region/texture/LeafRegionTexture";
        var node = new ClassNode();
        try (var jar = new JarFile(System.getProperty("flight.xaero"))) {
            new ClassReader(jar.getInputStream(jar.getJarEntry(name+".class")))
                    .accept(node,ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        var method = node.methods.stream().filter(m -> m.name.equals("preUpload")).findFirst().orElseThrow();
        var types = new SimpleRemapper(Map.of(
            name, Type.getInternalName(Leaf.class),
            "xaero/map/region/MapTileChunk", Type.getInternalName(Tile.class),
            "xaero/map/MapProcessor", Type.getInternalName(Region.class),
            "xaero/map/region/MapRegion", Type.getInternalName(Region.class),
            "xaero/map/region/LeveledRegion", Type.getInternalName(Region.class),
            "xaero/map/biome/BlockTintProvider", "java/lang/Object",
            "xaero/map/region/OverlayManager", "java/lang/Object",
            "xaero/map/cache/BlockStateShortShapeCache", "java/lang/Object",
            "xaero/map/region/MapUpdateFastConfig", "java/lang/Object"));
        var out = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        String parent = Type.getInternalName(Leaf.class);
        String generated=parent+(optimized?"Fast":"Stock");
        out.visit(V21,ACC_PUBLIC,generated,null,parent,optimized?
            new String[]{Type.getInternalName(TextureScan.Dirty.class)}:null);
        if (optimized) {
            // Execute the actual leaf handler in the archived preUpload body.
            var hook=new ClassNode();
            try (var input=Leaf.class.getResourceAsStream("/dev/spiral/opt/mixin/ScanLeaf.class")) {
                new ClassReader(input).accept(hook,ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            }
            var names=new SimpleRemapper(Map.of(hook.name,generated,
                "xaero/map/region/MapTileChunk",Type.getInternalName(Tile.class)));
            for (var f:hook.fields) f.accept(out);
            for (var m:hook.methods) if (m.name.startsWith("opt$"))
                m.accept(new MethodRemapper(out.visitMethod(ACC_PUBLIC,m.name,names.mapMethodDesc(m.desc),null,null),names));
            for (var ins:method.instructions) if (ins instanceof MethodInsnNode call &&
                    call.name.equals("getToUpdateBuffers")) {
                var receiver=new InsnList();
                receiver.add(new VarInsnNode(ALOAD,0));
                receiver.add(new InsnNode(SWAP));
                method.instructions.insertBefore(call,receiver);
                method.instructions.set(call,new MethodInsnNode(INVOKEVIRTUAL,generated,
                    "opt$pendingUpload","(Lxaero/map/region/MapTileChunk;)Z",false));
            }
        }
        var init = out.visitMethod(ACC_PUBLIC,"<init>","()V",null,null);
        init.visitCode();
        init.visitVarInsn(ALOAD,0);
        init.visitMethodInsn(INVOKESPECIAL,parent,"<init>","()V",false);
        init.visitInsn(RETURN);
        init.visitMaxs(0,0);
        init.visitEnd();
        method.accept(new MethodRemapper(out.visitMethod(ACC_PUBLIC,method.name,
                types.mapMethodDesc(method.desc),null,null),types));
        out.visitEnd();
        return (Leaf) MethodHandles.lookup().defineClass(out.toByteArray()).getConstructor().newInstance();
    }

    @Test public void archivedPauseFailureRetryAndCleanRead() throws Exception {
        for (boolean optimized:new boolean[]{false,true}) exercise(replay(optimized));
    }

    private void exercise(Leaf leaf) {
        Tile tile = leaf.tileChunk;
        Region processor = new Region();
        if (leaf instanceof TextureScan.Dirty dirty) {
            tile.mark(true);
            leaf.upload(processor); // Unbound alternate leaf uses owner's accessor.
            assertEquals(1,tile.calls);
            tile.calls=0;
            tile.storage=dirty;
            dirty.opt$bind();
        }
        for (int pixel : new int[]{31,55,99}) {
            tile.discovery = pixel;
            tile.mark(true);
        }
        processor.paused = true;
        leaf.upload(processor);
        processor.paused = false;
        tile.region.paused = true;
        leaf.upload(processor);
        assertEquals(0,tile.calls);
        tile.region.paused = false;
        tile.fail = true;
        assertThrows(IllegalStateException.class,()->leaf.upload(processor));
        assertFalse(Thread.holdsLock(tile.region.writerThreadPauseSync));
        assertTrue(tile.getToUpdateBuffers());
        tile.fail = false;
        leaf.upload(processor);
        leaf.upload(processor);
        assertEquals(99,tile.pixel);
        assertEquals(1,tile.calls);
        assertFalse(tile.getToUpdateBuffers());
    }
}
