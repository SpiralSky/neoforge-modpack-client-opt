package dev.spiral.opt;

import java.util.Set;
import org.objectweb.asm.tree.*;
import static org.objectweb.asm.Opcodes.*;

/** Applied by the mixin plugin after the pinned classes are selected. */
final class RegionPatch {
    private static final String ROOT = "xaero/map/region/";
    private static final String TILE = ROOT + "MapTileChunk";
    private static final String MAP = ROOT + "MapRegion";
    private static final String TEXTURE = ROOT + "texture/RegionTexture";
    private static final Set<String> REGION_FIELDS = Set.of("loadState", "hasHadTerrain",
            "isRefreshing", "pauseWriting", "version", "initialVersion", "reloadVersion");
    private static final Set<String> TILE_FIELDS = Set.of("loadState", "hasHadTerrain", "toUpdateBuffers");
    private static final Set<String> TEXTURE_FIELDS = Set.of("timer", "toUpload", "cachePrepared");

    private static MethodInsnNode call(String name, String desc) {
        return new MethodInsnNode(INVOKESTATIC, "dev/spiral/opt/RegionLoop", name, desc, false);
    }
    private static InsnList fence(String type, String site) {
        var code = new InsnList();
        code.add(new VarInsnNode(ALOAD, 0));
        if (type.equals(TILE)) code.add(new FieldInsnNode(GETFIELD, TILE, "inRegion", "L"+MAP+";"));
        if (type.equals(TEXTURE)) code.add(new FieldInsnNode(GETFIELD, TEXTURE, "region", "L"+ROOT+"LeveledRegion;"));
        if (site == null) code.add(call("end", "(Ljava/lang/Object;)V"));
        else {
            code.add(new LdcInsnNode(site));
            code.add(call("begin", "(Ljava/lang/Object;Ljava/lang/String;)V"));
        }
        return code;
    }

    static void apply(ClassNode c) {
        if (c.name.equals("xaero/map/MapProcessor")) {
            loop(c.methods.stream().filter(m -> m.name.equals("onRenderProcess")).findFirst().orElseThrow());
            return;
        }
        Set<String> fields = switch (c.name) {
            case MAP -> REGION_FIELDS;
            case TILE -> TILE_FIELDS;
            case TEXTURE -> TEXTURE_FIELDS;
            default -> throw new IllegalArgumentException(c.name);
        };
        int slots = 0, writes = 0;
        for (MethodNode m : c.methods) {
            if (m.name.equals("<init>")) continue;
            String site = c.name.substring(c.name.lastIndexOf('/') + 1) + "." + m.name + ".";
            var code = m.instructions;
            for (var n : code.toArray()) {
                if (n instanceof FieldInsnNode f && f.getOpcode() == PUTFIELD &&
                        f.owner.equals(c.name) && fields.contains(f.name)) {
                    // Pinned instance writes target this. Neither owner reference changes.
                    code.insertBefore(n, fence(c.name, site + f.name));
                    code.insert(n, fence(c.name, null));
                    writes++;
                }
                if (c.name.equals(MAP) && n.getOpcode() == AASTORE &&
                        Set.of("setChunk", "clean", "createTexture").contains(m.name)) {
                    code.insertBefore(n, new VarInsnNode(ALOAD, 0));
                    code.insertBefore(n, new LdcInsnNode(site + "chunks"));
                    code.set(n, call("store", "([L"+TILE+";IL"+TILE+";L"+MAP+";Ljava/lang/String;)V"));
                    slots++;
                }
            }
            m.maxStack += 2;
        }
        if (slots != (c.name.equals(MAP) ? 3 : 0) ||
                writes != (c.name.equals(TILE) ? 7 : c.name.equals(TEXTURE) ? 5 : 14))
            throw new IllegalStateException(c.name + " unexpected slots/writes " + slots + "/" + writes);
    }

    private static void loop(MethodNode m) {
        var code = m.instructions;
        var start = (AbstractInsnNode)null;
        JumpInsnNode exit = null;
        for (var n : code.toArray()) {
            if (n instanceof VarInsnNode v && v.var == 38 && v.getOpcode() == ISTORE &&
                    n.getPrevious().getOpcode() == ICONST_0) start = n.getPrevious();
            if (start != null && n.getOpcode() == IF_ICMPGE) {
                exit = (JumpInsnNode)n;
                break;
            }
        }
        if (exit == null) throw new IllegalStateException("Missing Xaero leaf loop");
        var resume = exit.label;
        var miss = new LabelNode();
        var fast = new InsnList();
        fast.add(new VarInsnNode(ALOAD, 32));
        fast.add(new VarInsnNode(ILOAD, 34));
        fast.add(call("lookup", "(Ljava/lang/Object;Z)I"));
        fast.add(new VarInsnNode(ISTORE, 39));
        fast.add(new VarInsnNode(ILOAD, 39));
        fast.add(new JumpInsnNode(IFLT, miss));
        for (int i = 0; i < 4; i++) {
            fast.add(new VarInsnNode(ILOAD, 39));
            fast.add(new InsnNode(ICONST_0 + i));
            fast.add(new InsnNode(IUSHR));
            fast.add(new InsnNode(ICONST_1));
            fast.add(new InsnNode(IAND));
            fast.add(new VarInsnNode(ISTORE, 35+i));
        }
        fast.add(new JumpInsnNode(GOTO, resume));
        fast.add(miss);
        code.insertBefore(start, fast);
        // Only a completed original scan may publish. Hits bypass this block.
        var publish = new InsnList();
        exit.label = new LabelNode();
        publish.add(exit.label);
        publish.add(new VarInsnNode(ALOAD, 32));
        for (int i = 35; i <= 38; i++) publish.add(new VarInsnNode(ILOAD, i));
        publish.add(call("remember", "(Ljava/lang/Object;IIII)V"));
        code.insertBefore(resume, publish);
        code.insert(call("report", "()V"));
    }
}
