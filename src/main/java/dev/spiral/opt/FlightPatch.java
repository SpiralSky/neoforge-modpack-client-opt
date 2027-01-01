package dev.spiral.opt;

import java.util.*;
import org.objectweb.asm.tree.*;
import static org.objectweb.asm.Opcodes.*;

/** Match before editing. Neither path retains world state or changes buffer ownership. */
final class FlightPatch {
    private static InsnList count(String field) {
        var code = new InsnList();
        if (Boolean.getBoolean("opt.diagnostics")) {
            String owner = "dev/spiral/opt/HotCaches";
            code.add(new FieldInsnNode(GETSTATIC,owner,field,"J"));
            code.add(new InsnNode(LCONST_1));
            code.add(new InsnNode(LADD));
            code.add(new FieldInsnNode(PUTSTATIC,owner,field,"J"));
        }
        return code;
    }

    // MTR 4.1.0-beta.2 stores biome effects in local 5 before deciding whether
    // the block even needs a tint. Move the producer to each exclusive use.
    static boolean colors(ClassNode node) {
        for (var m : node.methods) {
            if (!m.name.equals("getBlockColor") || !m.desc.equals("(Lnet/minecraft/core/BlockPos;)Ljava/awt/Color;")) continue;
            var code=m.instructions;
            var reads=new ArrayList<VarInsnNode>();
            VarInsnNode store=null;
            AbstractInsnNode plain=null;
            for (var n : code) {
                if (n instanceof VarInsnNode v && v.var==5) {
                    if (v.getOpcode()==ALOAD) reads.add(v);
                    else if (v.getOpcode()==ASTORE && store==null) store=v;
                    else return false;
                }
                if (n.getOpcode()==ARETURN) plain=n;
            }
            if (reads.size()!=4 || store==null || plain==null) return false;
            var expr=new LinkedList<AbstractInsnNode>();
            var cursor=store.getPrevious();
            for (int op : new int[]{INVOKEVIRTUAL,CHECKCAST,INVOKEINTERFACE,INVOKEVIRTUAL,ALOAD,GETFIELD,ALOAD}) {
                if (cursor==null || cursor.getOpcode()!=op) return false;
                expr.addFirst(cursor);
                cursor=cursor.getPrevious();
            }
            if (!((MethodInsnNode)expr.get(3)).name.equals("getBiome")
                || !((MethodInsnNode)expr.getLast()).name.equals("getSpecialEffects")
                || ((VarInsnNode)expr.getFirst()).var!=0 || ((VarInsnNode)expr.get(2)).var!=1) return false;
            for (var read : reads) {
                for (var n : expr) code.insertBefore(read,n.clone(null));
                code.remove(read);
            }
            expr.forEach(code::remove);
            code.remove(store);
            code.insertBefore(plain,count("plain"));
            return true;
        }
        return false;
    }

    // Sodium Extra's ModifyArgs handler immediately returns for a null origin.
    // Branch around the entire pack/modify/unpack sequence with the very same
    // four operands still on the stack. Expanded fog keeps the original handler.
    static boolean fog(ClassNode node) {
        for (var m : node.methods) {
            if (!m.name.equals("processQueue")) continue;
            for (var n : m.instructions) {
                if (!(n instanceof MethodInsnNode pack) || !pack.name.equals("of")
                    || !pack.owner.startsWith("org/spongepowered/asm/synthetic/args/Args$")) continue;
                var dup=n.getNext();
                if (dup.getOpcode()!=DUP || !(dup.getNext() instanceof MethodInsnNode handler)
                    || !handler.owner.equals(node.name) || !handler.name.endsWith("sodiumExtra$allowExpandedCylindricalVerticalTraversal")) continue;
                var origin=origin(node,handler);
                if (origin==null) return false;
                var cursor=handler.getNext();
                for (int i=0;i<4;i++) {
                    if (i<3) {
                        if (cursor.getOpcode()!=DUP) return false;
                        cursor=cursor.getNext();
                    }
                    if (!(cursor instanceof MethodInsnNode arg) || !arg.owner.equals(pack.owner) || !arg.name.equals("$"+i)) return false;
                    cursor=cursor.getNext();
                    if (i<3) {
                        if (cursor.getOpcode()!=SWAP) return false;
                        cursor=cursor.getNext();
                    }
                }
                if (!(cursor instanceof MethodInsnNode visit) || !visit.owner.equals(node.name)
                    || !visit.name.equals("visitNeighbors") || !pack.desc.startsWith(visit.desc.substring(0,visit.desc.length()-1))) return false;
                var guard=new InsnList();
                var expanded=new LabelNode();
                var unchanged=new LabelNode();
                guard.add(origin.clone(null));
                guard.add(new MethodInsnNode(INVOKEVIRTUAL,"java/lang/ThreadLocal","get","()Ljava/lang/Object;",false));
                guard.add(new JumpInsnNode(IFNONNULL,expanded));
                guard.add(count("unboxed"));
                guard.add(new JumpInsnNode(GOTO,unchanged));
                guard.add(expanded);
                m.instructions.insertBefore(pack,guard);
                m.instructions.insertBefore(visit,unchanged);
                return true;
            }
        }
        return false;
    }

    private static FieldInsnNode origin(ClassNode node, MethodInsnNode handler) {
        for (var method : node.methods) {
            if (!method.name.equals(handler.name) || !method.desc.equals(handler.desc)) continue;
            for (var n : method.instructions) {
                if (n.getOpcode()<0) continue;
                if (n instanceof FieldInsnNode f && f.getOpcode()==GETSTATIC && f.owner.equals(node.name)
                    && f.name.contains("EXPANDED_CYLINDRICAL_ORIGIN") && f.desc.equals("Ljava/lang/ThreadLocal;")) return f;
                break;
            }
        }
        return null;
    }
}
