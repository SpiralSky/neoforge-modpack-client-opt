package dev.spiral.opt;

import java.io.*;
import java.util.*;
import java.util.jar.JarFile;
import net.minecraft.resources.ResourceLocation;
import org.junit.Test;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import xaero.map.misc.ConsistentBitArray;
import static org.junit.Assert.*;

public class HudAllocationPatchTest {
    @Test public void dronePatchBindsOnlyPinnedComparison() throws Exception {
        var node = read("flight.droneHud", DroneHudPatch.TARGET);
        var method = method(node, "isInFPV");
        rejectChanged(node, method, DroneHudPatch::apply);
        var oldCalls = calls(method);
        verify(node, method, DroneHudPatch::apply);
        var expected = new ArrayList<>(oldCalls);
        int compare = expected.indexOf("net/minecraft/resources/ResourceLocation.toString");
        expected.subList(compare, compare + 3).clear();
        expected.add(compare, "dev/spiral/opt/DroneHudPatch.isMonitor");
        assertEquals(expected, calls(method));
        for (String id : List.of("superbwarfare:monitor", "superbwarfare:monitor_old", "other:monitor",
                "superbwarfare:other", "minecraft:air")) {
            var location = ResourceLocation.parse(id);
            assertEquals(location.toString().equals("superbwarfare:monitor"), DroneHudPatch.isMonitor(location));
        }
        assertThrows(NullPointerException.class, () -> DroneHudPatch.isMonitor(null));
    }

    @Test public void xaeroPatchBindsOnlyTwoHeightAllocations() throws Exception {
        var node = read("flight.xaero", XaeroHeightPatch.TARGET);
        var constructor = method(node, "<init>");
        rejectChanged(node, constructor, XaeroHeightPatch::apply);
        var oldCalls = calls(constructor);
        verify(node, constructor, XaeroHeightPatch::apply);
        assertEquals(List.of("java/lang/Object.<init>", "dev/spiral/opt/LazyXaeroHeights.<init>",
                "dev/spiral/opt/LazyXaeroHeights.<init>"), calls(constructor));
        assertEquals(3, oldCalls.size());
        assertTrue(Settings.DEFAULTS.contains("xaeroLazyHeights=false"));
        assertTrue(Settings.DEFAULTS.contains("droneHudKey=false"));
    }

    @Test public void heightArraysKeepPackedFormatAndOwnership() throws Exception {
        var vanilla = new ConsistentBitArray(13, 4096);
        var first = new LazyXaeroHeights();
        var second = new LazyXaeroHeights();
        assertArrayEquals(serialized(vanilla), serialized(first));
        assertEquals(13, first.getBitsPerEntry());
        for (int i = 0; i < 4096; i++) {
            int value = Integer.rotateLeft(i * 2917, 7);
            vanilla.set(i, value);
            first.set(i, value);
            assertEquals(vanilla.get(i), first.get(i));
            assertEquals(0, second.get(i));
        }
        assertArrayEquals(serialized(vanilla), serialized(first));
        assertArrayEquals(vanilla.getData(), first.getData());
        assertNotSame(first.getData(), second.getData());
        Arrays.fill(first.getData(), 0);
        assertEquals(0, first.get(157));
        assertEquals(0, second.get(157));
        // A cache load installs the original array without first materializing an empty one.
        var loaded = new LazyXaeroHeights();
        loaded.setData(vanilla.getData());
        assertSame(vanilla.getData(), loaded.getData());
        assertArrayEquals(serialized(vanilla), serialized(loaded));
        assertThrows(ArrayIndexOutOfBoundsException.class, () -> loaded.get(4096));
    }

    private static byte[] serialized(ConsistentBitArray bits) throws IOException {
        var buffer = new ByteArrayOutputStream();
        bits.write(new DataOutputStream(buffer));
        return buffer.toByteArray();
    }

    private static ClassNode read(String property, String target) throws IOException {
        try (var jar = new JarFile(System.getProperty(property))) {
            var node = new ClassNode();
            new ClassReader(jar.getInputStream(jar.getJarEntry(target.replace('.', '/') + ".class")))
                    .accept(node, ClassReader.EXPAND_FRAMES);
            return node;
        }
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow();
    }

    private static List<String> calls(MethodNode method) {
        return Arrays.stream(method.instructions.toArray()).filter(n -> n instanceof MethodInsnNode)
                .map(n -> (MethodInsnNode) n).map(c -> c.owner + "." + c.name).toList();
    }

    private static void rejectChanged(ClassNode node, MethodNode method,
                                      java.util.function.Predicate<ClassNode> patch) throws Exception {
        var edit = new InsnNode(Opcodes.NOP);
        method.instructions.insert(edit);
        String before = CurioKeyPatch.fingerprint(method);
        assertFalse(patch.test(node));
        assertEquals(before, CurioKeyPatch.fingerprint(method));
        method.instructions.remove(edit);
    }

    private static void verify(ClassNode node, MethodNode method,
                               java.util.function.Predicate<ClassNode> patch) throws AnalyzerException {
        assertTrue(patch.test(node));
        new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
        assertFalse(patch.test(node));
    }
}
