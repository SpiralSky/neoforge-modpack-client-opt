package dev.spiral.opt;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.Properties;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.*;

import static org.objectweb.asm.Opcodes.*;

/** Validate the merged Curios method and its reducer before changing either instruction. */
public final class CurioKeyPatch {
    static final String OWNER = "top/theillusivec4/curios/Curios";
    static final String JAR = "84188457b9ef22e74113f1856fca7ffeb1195445627bfdf976f2e3006f0f3f5b";
    private static final String BODY = "5e49d2b482c39b6c5a4c456ea01abd369f76f6c9f52d8d5eeeca437086ae7c83";
    private static final String KEY = "(Lnet/minecraft/world/item/ItemStack;)Ljava/lang/String;";
    private static final String CONCAT = "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;";

    static boolean requested(Properties flags) {
        if (!Boolean.parseBoolean(flags.getProperty("enabled"))
                || !Boolean.parseBoolean(flags.getProperty("curioKey"))) return false;
        for (String excluded : flags.getProperty("excludedMods","").split(",")) {
            if (excluded.strip().equals("curios") || excluded.strip().equals("superbwarfare")) return false;
        }
        return true;
    }

    private static MethodNode unique(ClassNode owner, String name, String desc) {
        MethodNode found=null;
        for (MethodNode m:owner.methods) if (name.equals(m.name) && desc.equals(m.desc)) {
            if (found!=null || m.tryCatchBlocks==null || !m.tryCatchBlocks.isEmpty()) return null;
            found=m;
        }
        return found;
    }

    // Stable across debug tables and expanded frames. Clone labels so fingerprinting
    // never resolves a live Mixin label. Includes jumps, indy bootstrap args and recipes.
    static String fingerprint(MethodNode... pair) throws NoSuchAlgorithmException {
        var out=new ClassWriter(0);
        out.visit(V21,ACC_PUBLIC,OWNER,null,"java/lang/Object",null);
        for (var m:pair) {
            var target=out.visitMethod(m.access,m.name,m.desc,null,null);
            var labels=new IdentityHashMap<LabelNode,LabelNode>();
            for (var n:m.instructions) if (n instanceof LabelNode l) labels.put(l,new LabelNode());
            target.visitCode();
            for (var n:m.instructions) if (n.getOpcode()>=0 || n instanceof LabelNode)
                n.clone(labels).accept(target);
            target.visitMaxs(0,0);
            target.visitEnd();
        }
        out.visitEnd();
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(out.toByteArray()));
    }

    public static boolean apply(ClassNode owner) {
        if (!OWNER.equals(owner.name)) return false;
        var key=unique(owner,"itemCacheKey",KEY);
        var concat=unique(owner,"lambda$itemCacheKey$3",CONCAT);
        if (key==null || concat==null) return false;
        try {
            if (!BODY.equals(fingerprint(key,concat))) return false;
        } catch (NoSuchAlgorithmException | RuntimeException incompatible) {
            return false;
        }
        for (var n:key.instructions) {
            if (!(n instanceof MethodInsnNode call) || !call.name.equals("reduce")) continue;
            var jump=n.getNext();
            while (jump!=null && jump.getOpcode()<0) jump=jump.getNext();
            if (jump==null || jump.getOpcode()!=GOTO) return false;
            // At reduce, the stack already contains id, mapped stream and reducer.
            // Return the finished key directly. The empty-map branch keeps its join.
            key.instructions.set(n,new MethodInsnNode(INVOKESTATIC,"dev/spiral/opt/CurioKey","assemble",
                    "(Ljava/lang/String;Ljava/util/stream/Stream;Ljava/util/function/BinaryOperator;)Ljava/lang/String;",false));
            key.instructions.set(jump,new InsnNode(ARETURN));
            return true;
        }
        return false;
    }
}
