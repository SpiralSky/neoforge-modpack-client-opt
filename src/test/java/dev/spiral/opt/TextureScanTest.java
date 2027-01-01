package dev.spiral.opt;

import java.nio.file.*;
import java.util.jar.JarFile;
import org.junit.Test;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import static org.junit.Assert.*;
import static org.objectweb.asm.Opcodes.*;

public class TextureScanTest {
    @Test public void everySlotUsesIdentityAndIsRegionLocal() {
        var scan=new TextureScan();
        var other=new TextureScan();
        var tile=new String("same");
        Object[] leaves=new Object[64];
        for(int i=0;i<64;i++) scan.remember(i,tile,leaves[i]=new Object());
        for(int i=63;i>=0;i--) {
            assertSame(leaves[i],scan.lookup(i,tile));
            assertNull(other.lookup(i,tile));
            var replacement=new String("same");
            assertNull(scan.lookup(i,replacement));
            scan.remember(i,replacement,new Object());
            assertNull(scan.lookup(i,tile));
        }
    }

    @Test public void exactJarOrStock() throws Exception {
        var jar=Path.of(System.getProperty("flight.xaero"));
        assertTrue(TextureScan.pinned(jar));
        var copy=Files.createTempFile(Path.of("."),"changed",".jar");
        try {
            Files.copy(jar,copy,StandardCopyOption.REPLACE_EXISTING);
            Files.write(copy,new byte[]{0},StandardOpenOption.APPEND);
            assertFalse(TextureScan.pinned(copy));
        } finally { Files.delete(copy); }
        assertFalse(TextureScan.pinned(copy));
    }

    @Test public void noUnredirectedFieldAccessOrLeafReplacement() throws Exception {
        var node=new ClassNode();
        try(var jar=new JarFile(System.getProperty("flight.xaero"))) {
            new ClassReader(jar.getInputStream(jar.getJarEntry("xaero/map/region/MapTileChunk.class")))
                .accept(node,0);
        }
        var sites=new java.util.ArrayList<String>();
        for(var method:node.methods) for(var ins:method.instructions)
            if(ins instanceof FieldInsnNode f && (f.name.equals("toUpdateBuffers")
                    || f.name.equals("leafTexture") && f.getOpcode()==PUTFIELD))
                sites.add(method.name+" "+f.name+" "+f.getOpcode());
        assertEquals(java.util.List.of("<init> leafTexture "+PUTFIELD,"updateBuffers toUpdateBuffers "+PUTFIELD,
            "clean toUpdateBuffers "+PUTFIELD,"getToUpdateBuffers toUpdateBuffers "+GETFIELD,
            "setToUpdateBuffers toUpdateBuffers "+PUTFIELD),sites);
    }
}
