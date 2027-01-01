package dev.spiral.opt;

import java.util.Arrays;
import org.objectweb.asm.tree.*;
import static org.objectweb.asm.Opcodes.*;

/** Validate all sites on the merged method before editing any instruction. */
public final class FramePacingPatch {
    private static final String PACING = "dev/spiral/opt/FramePacing";
    private static final String PROBE = "dev/spiral/opt/SpikeBudgetProbe";
    private static final String MC = "net/minecraft/client/Minecraft";
    private static final String GUI = "xaero/map/gui/GuiMap";

    enum Target {
        MAP("xaero", "xaero/map/MapWriter", "onRender",
                "(Lxaero/map/biome/BiomeColorCalculator;Lxaero/map/region/OverlayManager;)V"),
        MINI("minimap", "xaero/common/minimap/write/MinimapWriter", "onRender", "()V"),
        PROCESSOR("xaero", "xaero/map/MapProcessor", "onRenderProcess", "(L"+MC+";)V"),
        SODIUM("sodium", "net/caffeinemc/mods/sodium/client/render/chunk/RenderSectionManager",
                "updateChunks", "(Z)V");

        final String archive, owner, name, desc;
        Target(String archive, String owner, String name, String desc) {
            this.archive = archive;
            this.owner = owner;
            this.name = name;
            this.desc = desc;
        }

        MethodNode method(ClassNode c) {
            var matches = c.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(desc)).toList();
            if (matches.size()!=1) throw new IllegalStateException(owner+"."+name+desc);
            return matches.getFirst();
        }
    }

    private static MethodInsnNode call(String owner, String name, String desc) {
        return new MethodInsnNode(INVOKESTATIC, owner, name, desc, false);
    }

    private static InsnList guiCap(String name, String desc) {
        var list = new InsnList();
        list.add(call(MC,"getInstance","()L"+MC+";"));
        list.add(new FieldInsnNode(GETFIELD,MC,"screen","Lnet/minecraft/client/gui/screens/Screen;"));
        list.add(new TypeInsnNode(INSTANCEOF,GUI));
        list.add(call(PACING,name,desc));
        return list;
    }

    private static boolean invoke(AbstractInsnNode n, String owner, String name, String desc) {
        return n instanceof MethodInsnNode m && m.getOpcode()==INVOKESTATIC && !m.itf
                && owner.equals(m.owner) && name.equals(m.name) && desc.equals(m.desc);
    }

    private static boolean local(AbstractInsnNode n, int opcode, int slot) {
        return n instanceof VarInsnNode v && v.getOpcode()==opcode && v.var==slot;
    }

    private static void require(boolean ok, Target target) {
        if (!ok) throw new IllegalStateException("Unexpected frame budget in "+target.owner+"."+target.name);
    }

    private static int site(AbstractInsnNode[] ops, long value, Target target, int before, int after) {
        int found = -1;
        for (int i=0; i<ops.length; i++) {
            if (ops[i] instanceof LdcInsnNode l && Long.valueOf(value).equals(l.cst)) {
                require(found==-1,target);
                found=i;
            }
        }
        require(found>=before && found+after<ops.length,target);
        return found;
    }

    public static void apply(ClassNode c, boolean pace, boolean probe) {
        var t = Arrays.stream(Target.values()).filter(x -> x.owner.equals(c.name)).findFirst().orElseThrow();
        var m = t.method(c);
        var code = m.instructions;
        var ops = Arrays.stream(code.toArray()).filter(n -> n.getOpcode()>=0).toArray(AbstractInsnNode[]::new);
        for (var n : ops) if (n instanceof MethodInsnNode call)
            require(!PACING.equals(call.owner) && !PROBE.equals(call.owner),t);
        switch (t) {
            case MAP, MINI -> {
                boolean map = t==Target.MAP;
                int i = site(ops,86960,t,3,3);
                require(local(ops[i-3],LLOAD,map ? 26 : 28)
                        && ops[i-2] instanceof LdcInsnNode l && Long.valueOf(50).equals(l.cst)
                        && invoke(ops[i-1],"java/lang/Math","min","(JJ)J")
                        && ops[i+1].getOpcode()==LMUL && ops[i+2].getOpcode()==L2I
                        && local(ops[i+3],ISTORE,map ? 30 : 33),t);
                if (pace && map) code.insertBefore(ops[i+3],guiCap("capMapWriterBudgetNs","(IZ)I"));
                if (pace && !map) code.insertBefore(ops[i+3],call(PACING,"capMinimapWriterBudgetNs","(I)I"));
            }
            case PROCESSOR -> {
                int i = site(ops,3000000,t,0,5);
                int j = site(ops,1000000,t,0,18);
                require(local(ops[i+1],LLOAD,15) && local(ops[i+2],LLOAD,17) && ops[i+3].getOpcode()==LSUB
                        && invoke(ops[i+4],"java/lang/Math","max","(JJ)J") && local(ops[i+5],LSTORE,19)
                        && invoke(ops[j+1],MC,"getInstance","()L"+MC+";")
                        && ops[j+2] instanceof FieldInsnNode f && f.getOpcode()==GETFIELD && MC.equals(f.owner)
                        && f.name.equals("screen") && f.desc.equals("Lnet/minecraft/client/gui/screens/Screen;")
                        && ops[j+3] instanceof TypeInsnNode g && g.getOpcode()==INSTANCEOF && GUI.equals(g.desc)
                        && ops[j+4].getOpcode()==IFEQ && invoke(ops[j+16],"java/lang/Math","max","(JJ)J")
                        && local(ops[j+17],LSTORE,23),t);
                if (pace) {
                    code.insert(ops[i],guiCap("mapBaseFloorNs","(JZ)J"));
                    code.insert(ops[j],guiCap("mapUploadFloorNs","(JZ)J"));
                }
            }
            case SODIUM -> {
                int i = site(ops,2000000,t,0,1);
                require(invoke(ops[i+1],"java/lang/Math","max","(JJ)J"),t);
                if (pace) code.insert(ops[i],call(PACING,"sodiumUploadFloorNs","(J)J"));
            }
        }
        if (probe) TailPatch.wrap(m, PROBE, t.ordinal());
        m.maxStack++;
    }
}
