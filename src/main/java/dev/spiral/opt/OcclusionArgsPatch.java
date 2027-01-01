package dev.spiral.opt;

import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;

import static org.objectweb.asm.Opcodes.*;

/** Replace only Sodium Extra's generated argument adapter at the neighbor visit. */
final class OcclusionArgsPatch {
    static final String OWNER = "net/caffeinemc/mods/sodium/client/render/chunk/occlusion/OcclusionCuller";
    static final String TARGET = OWNER.replace('/', '.');
    static final String EXTRA_JAR = "87813933edd3779fbce43784e855f464586ae876d3984290a106eb11dbdf41b8";
    static final String SODIUM_JAR = "2cb5842101f43d21ebeaa03dc0cf3cd5c88e3893306d00431f276ddfa599bb9a";
    static final String SODIUM_NESTED_JAR = "a65961b7aba6bb67af3fb3c0c9055f5bbcd77f84a9a6105ece7b6f34be557db1";
    private static final String HANDLER_HASH = "54617ddc9c11e6908a658ec2d2101f18ce1d1883cb4f7ed4e9d3089bde4bcace";
    private static final String ARGS = "org/spongepowered/asm/mixin/injection/invoke/arg/Args";
    private static final String SYNTHETIC_ARGS = "org/spongepowered/asm/synthetic/args/Args$";
    private static final String HANDLER = "sodiumExtra$allowExpandedCylindricalVerticalTraversal";
    private static final String WRAPPER = "opt$visitNeighborsPrimitive";
    private static final String SODIUM = "net/caffeinemc/mods/sodium/client/";
    private static final String ORIGIN = "net/minecraft/core/SectionPos";
    static final String QUEUE = "(L" + SODIUM + "render/chunk/lists/RenderSectionVisitor;L" + SODIUM
            + "render/viewport/Viewport;FZIL" + SODIUM + "util/collections/ReadQueue;L" + SODIUM
            + "util/collections/WriteQueue;)V";
    static final String VISIT = "(L" + SODIUM + "util/collections/WriteQueue;L" + SODIUM
            + "render/chunk/RenderSection;II)V";

    static boolean requested(Properties flags) {
        return Boolean.parseBoolean(flags.getProperty("enabled"))
                && Boolean.parseBoolean(flags.getProperty("sodiumExtraCullArgs"))
                && Arrays.stream(flags.getProperty("excludedMods", "").split(","))
                         .map(String::strip).noneMatch(id -> id.equals("sodium") || id.equals("sodium_extra"));
    }

    static boolean apply(ClassNode owner) {
        if (!OWNER.equals(owner.name) || owner.methods.stream().anyMatch(m -> m.name.equals(WRAPPER))) return false;
        var queues = owner.methods.stream().filter(m -> m.name.equals("processQueue") && m.desc.equals(QUEUE)).toList();
        if (queues.size() != 1 || (queues.getFirst().access & ACC_STATIC) == 0) return false;
        var queue = queues.getFirst();
        var visits = Arrays.stream(queue.instructions.toArray())
                .filter(n -> call(n, INVOKESTATIC, OWNER, "visitNeighbors", VISIT)).toList();
        if (visits.size() != 1) return false;
        var visit = visits.getFirst();
        var pack = visit;
        // of, dup, handler, then dup/get/swap for the first three slots and get for the last.
        for (int i = 0; i < 13; i++) {
            pack = pack.getPrevious();
            if (pack == null) return false;
        }
        if (!(pack instanceof MethodInsnNode factory) || !factory.owner.startsWith(SYNTHETIC_ARGS)
                || !call(pack, INVOKESTATIC, factory.owner, "of",
                         Type.getMethodDescriptor(Type.getObjectType(factory.owner), Type.getArgumentTypes(VISIT)))) return false;
        var dup = pack.getNext();
        if (dup.getOpcode() != DUP || !(dup.getNext() instanceof MethodInsnNode invoke)
                || !invoke.name.endsWith("$" + HANDLER)
                || !call(invoke, INVOKESTATIC, OWNER, invoke.name, "(L" + ARGS + ";)V")) return false;
        var cursor = invoke.getNext();
        var types = Type.getArgumentTypes(VISIT);
        for (int slot = 0; slot < types.length; slot++) {
            boolean last = slot == types.length - 1;
            if (!last) {
                if (cursor.getOpcode() != DUP) return false;
                cursor = cursor.getNext();
            }
            if (!call(cursor, INVOKEVIRTUAL, factory.owner, "$" + slot, "()" + types[slot].getDescriptor())) return false;
            cursor = cursor.getNext();
            if (!last) {
                if (cursor.getOpcode() != SWAP) return false;
                cursor = cursor.getNext();
            }
        }
        if (cursor != visit) return false;

        var handlers = owner.methods.stream().filter(m -> m.name.equals(invoke.name) && m.desc.equals(invoke.desc)).toList();
        if (handlers.size() != 1) return false;
        var handler = handlers.getFirst();
        if ((handler.access & (ACC_PRIVATE | ACC_STATIC)) != (ACC_PRIVATE | ACC_STATIC)
                || !handler.tryCatchBlocks.isEmpty()) return false;
        try {
            if (!HANDLER_HASH.equals(handlerFingerprint(owner.name, handler))) return false;
        } catch (NoSuchAlgorithmException | RuntimeException changed) {
            return false;
        }
        var body = Arrays.stream(handler.instructions.toArray()).filter(n -> n.getOpcode() >= 0).toList();
        var field = (FieldInsnNode) body.getFirst();
        var vertical = (MethodInsnNode) body.get(12);
        owner.methods.add(wrapper(field, vertical));
        for (var n = pack; n != visit; ) {
            var next = n.getNext();
            queue.instructions.remove(n);
            n = next;
        }
        queue.instructions.set(visit, new MethodInsnNode(INVOKESTATIC, OWNER, WRAPPER, VISIT, false));
        return true;
    }

    // Mixin renames the handler and can rename its private field/helper. Canonicalize
    // the owner and just those names, keeping descriptors, branch targets and operations.
    static String handlerFingerprint(String owner, MethodNode method) throws NoSuchAlgorithmException {
        var normalized = new MethodNode(ACC_PRIVATE | ACC_STATIC, HANDLER, method.desc, null, null);
        Map<LabelNode, LabelNode> targets = new HashMap<>();
        for (var n : method.instructions)
            if (n instanceof JumpInsnNode jump) targets.put(jump.label, new LabelNode());
        for (var n : method.instructions) {
            if (n instanceof LabelNode label) {
                if (targets.containsKey(label)) normalized.instructions.add(targets.get(label));
            } else if (n.getOpcode() >= 0) {
                var copy = n.clone(targets);
                if (copy instanceof FieldInsnNode field && field.owner.equals(owner)
                        && field.name.contains("SODIUM_EXTRA$EXPANDED_CYLINDRICAL_ORIGIN")) {
                    field.owner = OWNER;
                    field.name = "origin";
                }
                if (copy instanceof MethodInsnNode call && call.owner.equals(owner)
                        && call.name.contains("sodiumExtra$getOutwardVerticalDirections")) {
                    call.owner = OWNER;
                    call.name = "outwardVertical";
                }
                normalized.instructions.add(copy);
            }
        }
        return CurioKeyPatch.fingerprint(normalized);
    }

    private static MethodNode wrapper(FieldInsnNode field, MethodInsnNode vertical) {
        var m = new MethodNode(ACC_PRIVATE | ACC_STATIC | ACC_SYNTHETIC, WRAPPER, VISIT, null, null);
        var stockVisit = new LabelNode();
        m.visitFieldInsn(GETSTATIC, field.owner, field.name, field.desc);
        m.visitMethodInsn(INVOKEVIRTUAL, "java/lang/ThreadLocal", "get", "()Ljava/lang/Object;", false);
        m.visitTypeInsn(CHECKCAST, ORIGIN);
        m.visitVarInsn(ASTORE, 4);
        m.visitVarInsn(ALOAD, 4);
        m.instructions.add(new JumpInsnNode(IFNULL, stockVisit));
        m.visitVarInsn(ILOAD, 2);
        m.visitVarInsn(ALOAD, 4);
        m.visitVarInsn(ALOAD, 1);
        m.visitMethodInsn(INVOKESTATIC, vertical.owner, vertical.name, vertical.desc, false);
        m.visitInsn(IOR);
        m.visitVarInsn(ISTORE, 2);
        m.instructions.add(stockVisit);
        m.visitFrame(F_APPEND, 1, new Object[] {ORIGIN}, 0, null);
        m.visitMethodInsn(INVOKESTATIC, "dev/spiral/opt/HotCaches", "countCullArgs", "()V", false);
        m.visitVarInsn(ALOAD, 0);
        m.visitVarInsn(ALOAD, 1);
        m.visitVarInsn(ILOAD, 2);
        m.visitVarInsn(ILOAD, 3);
        m.visitMethodInsn(INVOKESTATIC, OWNER, "visitNeighbors", VISIT, false);
        m.visitInsn(RETURN);
        m.visitMaxs(4, 5);
        return m;
    }

    private static boolean call(AbstractInsnNode n, int opcode, String owner, String name, String desc) {
        return n instanceof MethodInsnNode m && m.getOpcode() == opcode && !m.itf
                && m.owner.equals(owner) && m.name.equals(name) && m.desc.equals(desc);
    }
}
