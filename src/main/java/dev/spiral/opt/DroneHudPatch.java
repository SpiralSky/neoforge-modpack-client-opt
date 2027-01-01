package dev.spiral.opt;

import java.security.NoSuchAlgorithmException;
import net.minecraft.resources.ResourceLocation;
import org.objectweb.asm.tree.*;
import static org.objectweb.asm.Opcodes.*;

public final class DroneHudPatch {
    static final String TARGET = "com.mrakula.superbwarfaredronehud.client.overlay.FPVOverlayRenderer";
    static final String JAR = "9bb0d64a672a104f43aefec64fe0f13fad4197d7fc468a14c8c408ce483d44c7";
    private static final String BODY = "c721e5efe084ec98c82530b36584bf729a387c5c67ef48c8b7f827a0d046245b";

    public static boolean isMonitor(ResourceLocation id) {
        return id.getPath().equals("monitor") && id.getNamespace().equals("superbwarfare");
    }

    static boolean apply(ClassNode node) {
        if (!TARGET.replace('.', '/').equals(node.name)) return false;
        var methods = node.methods.stream().filter(m -> m.name.equals("isInFPV") && m.desc.equals("()Z")).toList();
        if (methods.size() != 1) return false;
        var method = methods.getFirst();
        try {
            if (!method.tryCatchBlocks.isEmpty() || !BODY.equals(CurioKeyPatch.fingerprint(method))) return false;
        } catch (NoSuchAlgorithmException | RuntimeException changed) {
            return false;
        }
        var instructions = method.instructions;
        var code = java.util.Arrays.stream(instructions.toArray()).filter(n -> n.getOpcode() >= 0).toList();
        // The pinned range starts at ResourceLocation.toString() and ends at
        // Intrinsics.areEqual(). Preserve the registry lookup, branch and tag tests.
        int first = 17, last = 24;
        var compare = code.get(first);
        if (!(compare instanceof MethodInsnNode c && c.name.equals("toString"))
                || !(code.get(last) instanceof MethodInsnNode eq && eq.name.equals("areEqual"))) return false;
        instructions.set(compare, new MethodInsnNode(INVOKESTATIC, "dev/spiral/opt/DroneHudPatch",
                "isMonitor", "(Lnet/minecraft/resources/ResourceLocation;)Z", false));
        for (int i = first + 1; i <= last; i++) instructions.remove(code.get(i));
        // Kotlin's eliminated String local has a debug scope but no slot value now.
        if (method.localVariables != null) method.localVariables.removeIf(local -> local.index == 3);
        return true;
    }
}
