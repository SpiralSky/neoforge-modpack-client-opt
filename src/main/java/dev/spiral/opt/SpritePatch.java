package dev.spiral.opt;

import org.objectweb.asm.tree.*;
import static org.objectweb.asm.Opcodes.*;

final class SpritePatch {
    private static final String ROOT="net.caffeinemc.mods.sodium.client.render.chunk.";
    private static final String VIEW="dev/spiral/opt/SpriteWalk";
    static final KitPatch.Hook LIST=new KitPatch.Hook("spriteWalk","sodium",ROOT+"lists.ChunkRenderList",
        "sectionsWithSpritesIterator","6f17ab14c704999c02e4e72b5b73d2acb2123f9cbc8993bfacd072e5e9a2f509");
    static final KitPatch.Hook MANAGER=new KitPatch.Hook("spriteWalk","sodium",ROOT+"RenderSectionManager",
        "tickVisibleRenders","8ec50ffa522d4f60a0776f3fbab7bdccb0e9ac3674089b9c66f1681825e8f27b");

    static boolean apply(ClassNode node) {
        String name=node.name.replace('/','.');
        var hook=name.equals(LIST.owner()) ? LIST : MANAGER;
        if (!name.equals(hook.owner())) return false;
        var methods=hook.select(node);
        if (methods.size()!=1 || !methods.getFirst().tryCatchBlocks.isEmpty()) return false;
        var method=methods.getFirst();
        try {
            if (!hook.hash().equals(CurioKeyPatch.fingerprint(method))) return false;
        } catch (java.security.NoSuchAlgorithmException | RuntimeException invalid) { return false; }

        if (hook==LIST) {
            if (node.interfaces.contains(VIEW) || node.methods.stream().anyMatch(m->m.name.startsWith("opt$sprite")))
                return false;
            node.interfaces.add(VIEW);
            getter(node,"Count","sectionsWithSpritesCount","I",IRETURN);
            getter(node,"Indices","sectionsWithSprites","[B",ARETURN);
            return true;
        }
        // BCI 31 has saved the region. Rejoin the existing outer loop at BCI 8
        // on success. The entire stock iterator path remains the fallthrough.
        LabelNode outer=null;
        for (var n:method.instructions) {
            if (n instanceof JumpInsnNode jump && n.getOpcode()==GOTO) { outer=jump.label; break; }
        }
        if (outer==null) return false;
        for (var n:method.instructions) {
            if (n instanceof VarInsnNode store && store.getOpcode()==ASTORE && store.var==3) {
                var fast=new InsnList();
                fast.add(new VarInsnNode(ALOAD,2));
                fast.add(new VarInsnNode(ALOAD,3));
                fast.add(new MethodInsnNode(INVOKESTATIC,VIEW,"tick",
                    ("(L"+LIST.owner()+";L"+ROOT+"region.RenderRegion;)Z").replace('.','/'),true));
                fast.add(new JumpInsnNode(IFNE,outer));
                method.instructions.insert(store,fast);
                return true;
            }
        }
        return false;
    }

    private static void getter(ClassNode node,String suffix,String field,String type,int ret) {
        var m=node.visitMethod(ACC_PUBLIC|ACC_SYNTHETIC,"opt$sprite"+suffix,"()"+type,null,null);
        m.visitCode();
        m.visitVarInsn(ALOAD,0);
        m.visitFieldInsn(GETFIELD,node.name,field,type);
        m.visitInsn(ret);
        m.visitMaxs(1,1);
        m.visitEnd();
    }
}
