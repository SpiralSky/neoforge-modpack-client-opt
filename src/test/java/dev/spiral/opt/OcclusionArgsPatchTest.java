package dev.spiral.opt;

import java.lang.invoke.MethodHandles;
import java.util.Arrays;
import java.util.Properties;
import java.util.zip.ZipFile;
import net.minecraft.core.SectionPos;
import org.junit.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;

import static org.junit.Assert.*;
import static org.objectweb.asm.Opcodes.*;

public class OcclusionArgsPatchTest {
    private static final String OWNER = OcclusionArgsPatch.OWNER;
    private static final String VISIT = OcclusionArgsPatch.VISIT;
    private static final String ARGS = "org/spongepowered/asm/synthetic/args/Args$41";
    private static final String MIXIN = "me/flashyreese/mods/sodiumextra/mixin/fog/MixinOcclusionCuller";
    private static final String STUB = Type.getInternalName(OcclusionArgsPatchTest.class);

    @Test public void flagsDefaultOffAndRespectExclusions() {
        var flags = new Properties();
        flags.setProperty("enabled", "true");
        assertFalse(OcclusionArgsPatch.requested(flags));
        flags.setProperty("sodiumExtraCullArgs", "true");
        assertTrue(OcclusionArgsPatch.requested(flags));
        for (String id : new String[] {" sodium_extra ", "sodium"}) {
            flags.setProperty("excludedMods", "other," + id);
            assertFalse(OcclusionArgsPatch.requested(flags));
        }
        flags.remove("excludedMods");
        flags.setProperty("enabled", "false");
        assertFalse(OcclusionArgsPatch.requested(flags));
    }

    @Test public void pinnedQueueLosesOnlyGeneratedPackAndUnpack() throws Exception {
        var owner = merged();
        var queue = method(owner, "processQueue");
        int stockSize = queue.instructions.size();
        assertTrue(OcclusionArgsPatch.apply(owner));
        assertEquals(stockSize - 13, queue.instructions.size());
        assertFalse(Arrays.stream(queue.instructions.toArray()).anyMatch(n -> n instanceof MethodInsnNode m
                && m.owner.equals(ARGS)));
        assertFalse(OcclusionArgsPatch.apply(owner));
    }

    @Test public void changedSlotOrMaskFailsWithoutEditing() throws Exception {
        var changedSlot = merged();
        var queue = method(changedSlot, "processQueue");
        var getter = Arrays.stream(queue.instructions.toArray()).filter(n -> n instanceof MethodInsnNode m
                && m.owner.equals(ARGS) && m.name.equals("$2")).map(MethodInsnNode.class::cast)
                .findFirst().orElseThrow();
        getter.name = "$3";
        unchangedOnReject(changedSlot, queue);

        var changedMask = merged();
        var handler = method(changedMask, "args$synthetic$sodiumExtra$allowExpandedCylindricalVerticalTraversal");
        for (var n : handler.instructions) if (n.getOpcode() == IOR) {
            handler.instructions.set(n, new InsnNode(IAND));
            break;
        }
        unchangedOnReject(changedMask, method(changedMask, "processQueue"));
    }

    @Test public void verifierAndInvocationPreserveNeighborArgumentsWithAndWithoutOrigin() throws Throwable {
        var owner = merged();
        assertTrue(OcclusionArgsPatch.apply(owner));
        var wrapper = method(owner, "opt$visitNeighborsPrimitive");
        wrapper.desc = "(Ljava/lang/Object;Ljava/lang/Object;II)V";
        for (var n : wrapper.instructions) {
            if (n instanceof FieldInsnNode field) {
                field.owner = STUB;
                field.name = "origin";
            }
            if (n instanceof MethodInsnNode call && call.owner.equals(OWNER)) {
                call.owner = STUB;
                if (call.name.equals("visitNeighbors")) call.desc = wrapper.desc;
                else {
                    call.name = "outwardVertical";
                    call.desc = "(Lnet/minecraft/core/SectionPos;Ljava/lang/Object;)I";
                }
            }
        }
        var writer = new ClassWriter(0);
        writer.visit(V21, ACC_FINAL, STUB + "$Wrapper", null, "java/lang/Object", null);
        wrapper.accept(writer);
        var hidden = MethodHandles.lookup().defineHiddenClass(writer.toByteArray(), true);
        var run = hidden.findStatic(hidden.lookupClass(), wrapper.name,
                java.lang.invoke.MethodType.methodType(void.class, Object.class, Object.class, int.class, int.class));
        var queue = new Object();
        var section = new Object();
        try {
            origin.remove();
            run.invokeExact(queue, section, 4, -12345);
            assertArrayEquals(new Object[] {queue, section, 4, -12345}, visits.get());
            assertNull(helperInputs.get());
            var camera = SectionPos.of(5, 6, 7);
            origin.set(camera);
            run.invokeExact(queue, section, 4, Integer.MAX_VALUE);
            assertArrayEquals(new Object[] {queue, section, 36, Integer.MAX_VALUE}, visits.get());
            assertArrayEquals(new Object[] {camera, section}, helperInputs.get());
        } finally {
            origin.remove();
            visits.remove();
            helperInputs.remove();
        }
    }

    static final ThreadLocal<SectionPos> origin = new ThreadLocal<>();
    private static final ThreadLocal<Object[]> visits = new ThreadLocal<>();
    private static final ThreadLocal<Object[]> helperInputs = new ThreadLocal<>();

    static int outwardVertical(SectionPos camera, Object section) {
        helperInputs.set(new Object[] {camera, section});
        return 32;
    }

    static void visitNeighbors(Object queue, Object section, int mask, int frame) {
        visits.set(new Object[] {queue, section, mask, frame});
    }

    private static void unchangedOnReject(ClassNode owner, MethodNode queue) throws Exception {
        var before = CurioKeyPatch.fingerprint(queue);
        int methods = owner.methods.size();
        assertFalse(OcclusionArgsPatch.apply(owner));
        assertEquals(before, CurioKeyPatch.fingerprint(queue));
        assertEquals(methods, owner.methods.size());
    }

    private static ClassNode merged() throws Exception {
        var owner = read("flight.sodium", OWNER);
        var source = read("wave6.sodiumExtra", MIXIN);
        var handler = method(source, "sodiumExtra$allowExpandedCylindricalVerticalTraversal");
        handler.name = "args$synthetic$" + handler.name;
        for (var n : handler.instructions) {
            if (n instanceof FieldInsnNode field && field.owner.equals(MIXIN)) field.owner = OWNER;
            if (n instanceof MethodInsnNode call && call.owner.equals(MIXIN)) call.owner = OWNER;
        }
        owner.methods.add(handler);
        var queue = method(owner, "processQueue");
        assertEquals(OcclusionArgsPatch.QUEUE, queue.desc);
        var visit = Arrays.stream(queue.instructions.toArray()).filter(n -> n instanceof MethodInsnNode m
                && m.name.equals("visitNeighbors") && m.desc.equals(VISIT)).findFirst().orElseThrow();
        var adapter = new InsnList();
        var slots = Type.getArgumentTypes(VISIT);
        adapter.add(new MethodInsnNode(INVOKESTATIC, ARGS, "of",
                Type.getMethodDescriptor(Type.getObjectType(ARGS), slots), false));
        adapter.add(new InsnNode(DUP));
        adapter.add(new MethodInsnNode(INVOKESTATIC, OWNER, handler.name, handler.desc, false));
        for (int i = 0; i < slots.length; i++) {
            boolean last = i == slots.length - 1;
            if (!last) adapter.add(new InsnNode(DUP));
            adapter.add(new MethodInsnNode(INVOKEVIRTUAL, ARGS, "$" + i, "()" + slots[i], false));
            if (!last) adapter.add(new InsnNode(SWAP));
        }
        queue.instructions.insertBefore(visit, adapter);
        return owner;
    }

    private static ClassNode read(String property, String name) throws Exception {
        try (var jar = new ZipFile(System.getProperty(property));
                var in = jar.getInputStream(jar.getEntry(name + ".class"))) {
            var node = new ClassNode();
            new ClassReader(in).accept(node, 0);
            return node;
        }
    }

    private static MethodNode method(ClassNode owner, String name) {
        return owner.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow();
    }
}
