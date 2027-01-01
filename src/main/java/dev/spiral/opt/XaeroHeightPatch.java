package dev.spiral.opt;

import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import org.objectweb.asm.tree.*;
import static org.objectweb.asm.Opcodes.*;

final class XaeroHeightPatch {
    static final String TARGET = "xaero.map.region.texture.RegionTexture";
    private static final String BITS = "xaero/map/misc/ConsistentBitArray";
    private static final String LAZY = "dev/spiral/opt/LazyXaeroHeights";
    private static final String BODY = "914e8ffdf706a6b2acfe1adae13cf32ceea7b5ee4db48e2a5377a296398d560e";

    static boolean apply(ClassNode node) {
        if (!TARGET.replace('.', '/').equals(node.name)) return false;
        var methods = node.methods.stream().filter(m -> m.name.equals("<init>")
                && m.desc.equals("(Lxaero/map/region/LeveledRegion;)V")).toList();
        if (methods.size() != 1) return false;
        var constructor = methods.getFirst();
        try {
            if (!constructor.tryCatchBlocks.isEmpty() || !BODY.equals(CurioKeyPatch.fingerprint(constructor))) return false;
        } catch (NoSuchAlgorithmException | RuntimeException changed) {
            return false;
        }
        var calls = new ArrayList<MethodInsnNode>();
        var allocations = new ArrayList<TypeInsnNode>();
        for (var n : constructor.instructions) {
            if (n instanceof MethodInsnNode call && call.owner.equals(BITS) && call.name.equals("<init>")
                    && call.desc.equals("(II)V")) calls.add(call);
            if (n instanceof TypeInsnNode type && type.getOpcode() == NEW && type.desc.equals(BITS)) allocations.add(type);
        }
        if (calls.size() != 2 || allocations.size() != 2) return false;
        for (var call : calls) {
            var size = call.getPrevious();
            var bits = size.getPrevious();
            // Both dimensions are constants in the pinned constructor.
            constructor.instructions.remove(size);
            constructor.instructions.remove(bits);
            call.owner = LAZY;
            call.desc = "()V";
        }
        for (var allocation : allocations) allocation.desc = LAZY;
        return true;
    }
}
