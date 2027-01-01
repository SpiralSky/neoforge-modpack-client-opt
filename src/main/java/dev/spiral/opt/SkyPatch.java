package dev.spiral.opt;

import org.objectweb.asm.tree.*;
import static org.objectweb.asm.Opcodes.*;

/** Replace the captured lambda and sampler together, only in the pinned sky method. */
final class SkyPatch {
    static final String TARGET = "net.minecraft.client.multiplayer.ClientLevel";
    private static final String BODY = "48fa32d217de44076e71c8018d550a27909ee9998aee333fe1b11ff5dc2c4be2";
    private static final String VEC = "net/minecraft/world/phys/Vec3";

    static boolean apply(ClassNode node) {
        if (!TARGET.replace('.','/').equals(node.name)) return false;
        MethodNode sky=null, rgb=null;
        for (var m:node.methods) {
            if (m.name.equals("getSkyColor")) sky=m;
            if (m.name.equals("lambda$getSkyColor$12")) rgb=m;
        }
        if (sky==null || rgb==null) return false;
        try {
            if (!BODY.equals(CurioKeyPatch.fingerprint(sky,rgb))) return false;
        } catch (java.security.NoSuchAlgorithmException | RuntimeException invalid) {
            return false;
        }

        // In this exact body slot 6 holds only the convolution result. Its only
        // uses are x,y,z reads before the first weather callback.
        var code=sky.instructions;
        for (var n:code) if (n instanceof FrameNode frame && frame.type!=F_NEW) return false;
        for (var n:code.toArray()) {
            if (n instanceof InvokeDynamicInsnNode indy && indy.name.equals("fetch")) code.remove(n);
            if (n instanceof MethodInsnNode call && call.name.equals("gaussianSampleVec3"))
                code.set(n,new MethodInsnNode(INVOKESTATIC,"dev/spiral/opt/CubicSamplerFast","sky",
                    "(L"+VEC+";Lnet/minecraft/world/level/biome/BiomeManager;)[D",false));
            if (n instanceof FieldInsnNode field && field.owner.equals(VEC)
                    && n.getPrevious() instanceof VarInsnNode load && load.var==6) {
                code.insertBefore(n,new InsnNode(ICONST_0+"xyz".indexOf(field.name)));
                code.set(n,new InsnNode(DALOAD));
            }
            if (n instanceof FrameNode frame && frame.local.size()>6 && VEC.equals(frame.local.get(6)))
                frame.local.set(6,"[D");
        }
        if (sky.localVariables!=null)
            for (var local:sky.localVariables) if (local.index==6) local.desc="[D";
        return true;
    }
}
