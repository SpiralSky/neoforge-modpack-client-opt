package dev.spiral.opt;

import java.nio.file.Path;
import java.util.jar.JarFile;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.*;

/** Run the packaged plugin against bytes only. No FML initialization or game classes. */
public final class CurioBinding {
    public static void main(String[] args) throws Exception {
        boolean enabled=args[0].equals("treatment");
        var flags=HotCaches.flags(Path.of("config/iliekguns67-opt.properties"));
        if (!Adapters.flag("enabled") || Adapters.flag("curioKey")!=enabled
                || CurioKeyPatch.requested(flags)!=enabled
                || !TextureScan.pinned(Path.of(args[1]),CurioKeyPatch.JAR)
                || !TextureScan.pinned(Path.of(args[2]),"f1003f5e6b9d8a6c5e27592aa33df9b88c87b71ff3b5e623f4224222ae140535"))
            throw new IllegalStateException("Wrong flags or mod archive");
        var node=new ClassNode();
        try (var jar=new JarFile(args[1])) {
            new ClassReader(jar.getInputStream(jar.getJarEntry(CurioKeyPatch.OWNER+".class"))).accept(node,0);
        }
        new Adapters().postApply(node.name.replace('/','.'),node,"dev.spiral.opt.mixin.CurioKeyHooks",null);
        int calls=0;
        for (var m:node.methods) for (var n:m.instructions)
            if (n instanceof MethodInsnNode c && c.owner.equals("dev/spiral/opt/CurioKey")
                    && c.name.equals("assemble") && m.name.equals("itemCacheKey")) calls++;
        if (calls!=(enabled ? 1 : 0)) throw new IllegalStateException("CurioKey binding mismatch");
        System.out.println(args[0]+" assemble calls="+calls);
    }
}
