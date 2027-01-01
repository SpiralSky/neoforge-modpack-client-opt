package dev.spiral.opt;

import java.security.NoSuchAlgorithmException;
import net.minecraft.resources.ResourceLocation;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import static org.objectweb.asm.Opcodes.*;

public final class SbwResolverNoToStringPatch {
    static final String ENTITY = "nl.smartstreamlabs.sbwdroneconfig.SbwEntityResolver";
    static final String ITEM = "nl.smartstreamlabs.sbwdroneconfig.SbwItemResolver";
    static final String JAR = "411c61c05450249bbde15f0153a74ea075336ae4a2f459b19b3c01e4c995801c";

    private SbwResolverNoToStringPatch() {}

    public static boolean matchesId(ResourceLocation id, String expected) {
        if (HotCaches.COUNT) HotCaches.sbwResolverMatches.increment();
        String namespace = id.getNamespace();
        String path = id.getPath();
        int separator = namespace.length();
        return expected != null && expected.length() == separator + 1 + path.length()
                && expected.charAt(separator) == ':'
                && expected.startsWith(namespace) && expected.startsWith(path, separator + 1);
    }

    static boolean apply(ClassNode node) {
        boolean entity = node.name.equals(ENTITY.replace('.', '/'));
        if (!entity && !node.name.equals(ITEM.replace('.', '/'))) return false;
        String name = entity ? "entityTypeMatches" : "stackMatches";
        String type = entity ? "entity/Entity" : "item/ItemStack";
        String descriptor = "(Lnet/minecraft/world/" + type + ";Ljava/lang/String;)Z";
        String body = entity ? "3d51d293289a5a1f7ee584a8ab85f0ba677bf81490ff9c1ecc7231894bc2f1ab"
                             : "0d9bd79ce2e1905c568d46bb1300e9e4069e16a072a1c64b7ffdedb48b478666";
        var methods = node.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(descriptor)).toList();
        if (methods.size() != 1) return false;
        var method = methods.getFirst();
        try {
            if (!method.tryCatchBlocks.isEmpty() || !body.equals(CurioKeyPatch.fingerprint(method))) return false;
        } catch (NoSuchAlgorithmException | RuntimeException changed) {
            return false;
        }
        MethodInsnNode stringify = null;
        for (var instruction : method.instructions) {
            if (!(instruction instanceof MethodInsnNode call) || call.getOpcode() != INVOKEVIRTUAL) continue;
            if (call.owner.equals("net/minecraft/resources/ResourceLocation") && call.name.equals("toString")
                    && call.desc.equals("()Ljava/lang/String;")) stringify = call;
            if (stringify != null && call.owner.equals("java/lang/String") && call.name.equals("equals")
                    && call.desc.equals("(Ljava/lang/Object;)Z")) {
                method.instructions.remove(stringify);
                method.instructions.set(call, new MethodInsnNode(INVOKESTATIC,
                        "dev/spiral/opt/SbwResolverNoToStringPatch", "matchesId",
                        "(Lnet/minecraft/resources/ResourceLocation;Ljava/lang/String;)Z", false));
                return true;
            }
        }
        return false;
    }
}
