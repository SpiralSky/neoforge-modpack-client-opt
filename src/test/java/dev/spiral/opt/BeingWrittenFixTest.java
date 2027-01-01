package dev.spiral.opt;

import java.lang.invoke.MethodHandles;
import java.util.jar.JarFile;
import org.junit.Test;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import static org.junit.Assert.*;
import static org.objectweb.asm.Opcodes.*;

public class BeingWrittenFixTest {
    public static class Fixture implements RegionMemo.Owner {
        final RegionMemo memo = new RegionMemo(false);
        public RegionMemo opt$memo() { return memo; }
        byte state = 2;
        public byte getLoadState() { return state; }
        public long getLastVisited() { return 1; }
        public long getTimeSinceVisit() { return 10; }
    }

    @Test public void bridgeChecksGenerationAndUploadInsteadOfRegionFlag() throws Exception {
        var bridge = new ClassNode();
        try (var in = getClass().getResourceAsStream("MinimapFboBridge.class")) {
            new ClassReader(in).accept(bridge, ClassReader.SKIP_DEBUG);
        }
        var calls = new java.util.HashSet<String>();
        for (var method : bridge.methods) {
            for (var insn : method.instructions) {
                if (insn instanceof MethodInsnNode call) {
                    assertNotEquals("isBeingWritten", call.name);
                    if (method.name.equals("prepare")) calls.add(call.name);
                }
            }
        }
        assertTrue(calls.containsAll(java.util.Set.of("sample", "stable", "isUploaded", "stage")));
    }

    @Test public void replayPinnedFlagWithoutLosingCleanGeneration() throws Exception {
        var node = new ClassNode();
        try (var jar = new JarFile(System.getProperty("flight.xaero"))) {
            new ClassReader(jar.getInputStream(jar.getJarEntry("xaero/map/region/MapRegion.class")))
                    .accept(node, ClassReader.SKIP_DEBUG);
        }
        RegionPatch.apply(node);
        // Replay the transformed accessors without loading Minecraft.
        var out = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        String name = Type.getInternalName(getClass()) + "Flag";
        String base = Type.getInternalName(Fixture.class);
        out.visit(V21, ACC_PUBLIC, name, null, base, null);
        out.visitField(ACC_PRIVATE, "beingWritten", "Z", null, null).visitEnd();
        var init = out.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, base, "<init>", "()V", false);
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        for (var method : node.methods) {
            if (!method.name.equals("setBeingWritten") && !method.name.equals("isBeingWritten")) continue;
            for (var insn : method.instructions) {
                assertFalse(insn instanceof MethodInsnNode);
                if (insn instanceof FieldInsnNode field) field.owner = name;
            }
            method.accept(out);
        }
        // Exercise the real live guard, substituting just the game class.
        var loop = new ClassNode();
        try (var in = getClass().getResourceAsStream("RegionLoop.class")) {
            new ClassReader(in).accept(loop, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        for (var method : loop.methods) {
            if (!method.name.equals("lookup") && !method.name.equals("memo")) continue;
            for (var insn : method.instructions) {
                if (insn instanceof LdcInsnNode ldc && Type.getObjectType(node.name).equals(ldc.cst))
                    ldc.cst = Type.getObjectType(name);
                if (insn instanceof TypeInsnNode cast && cast.desc.equals(node.name)) cast.desc = name;
                if (insn instanceof MethodInsnNode call &&
                        (call.owner.equals(node.name) || call.owner.equals(loop.name))) call.owner = name;
            }
            method.accept(out);
        }
        out.visitEnd();
        var type = MethodHandles.lookup().defineClass(out.toByteArray());
        var region = type.getConstructor().newInstance();
        var set = type.getMethod("setBeingWritten", boolean.class);
        var get = type.getMethod("isBeingWritten");
        var lookup = type.getMethod("lookup", Object.class, boolean.class);
        var memo = ((Fixture)region).memo;
        memo.lookup(0, false);
        memo.remember(7);
        var cache = new MinimapFboCache();
        var key = MinimapFboCacheTest.baseKey();
        cache.remember(key, slots(region, memo));
        long before = RegionMemo.regionsInvalidated;
        for (int i = 0; i < 1000; i++) {
            set.invoke(region, i % 2 == 0);
            boolean writing = (boolean)get.invoke(region);
            assertEquals(i % 2 == 0, writing);
            assertEquals(7, lookup.invoke(null, region, false));
            assertTrue(cache.canReuse(key, slots(region, memo), false));
        }
        assertEquals(before, RegionMemo.regionsInvalidated);
        assertEquals(0, memo.sample());

        set.invoke(region, true);
        ((Fixture)region).state = 3;
        memo.remember(12);
        assertEquals(-1, lookup.invoke(null, region, false));
        assertEquals(12, lookup.invoke(null, region, true));
        for (String site : new String[]{"MapTileChunk.setToUpdateBuffers.toUpdateBuffers",
                "RegionTexture.setToUpload.toUpload", "MapRegion.setChunk.chunks"}) {
            for (boolean during : new boolean[]{true, false}) {
                lookup.invoke(null, region, false);
                memo.remember(7);
                cache.remember(key, slots(region, memo));
                assertEquals(7, lookup.invoke(null, region, false));
                assertTrue(cache.canReuse(key, slots(region, memo), false));
                memo.begin(site);
                if (!during) memo.end();
                assertEquals(-1, lookup.invoke(null, region, false));
                assertFalse(cache.canReuse(key, slots(region, memo), false));
                if (during) memo.end();
            }
        }
    }

    private MinimapFboCache.SlotSnapshot[] slots(Object region, RegionMemo memo) {
        long stamp = memo.sample();
        return new MinimapFboCache.SlotSnapshot[]{
                new MinimapFboCache.SlotSnapshot(region, this, 1, stamp, false, 0, false)};
    }
}
