package dev.spiral.opt;

import java.nio.file.*;
import java.util.*;
import java.util.function.*;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import org.junit.Test;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;
import static org.junit.Assert.*;

public class CurioKeyPatchTest {
    private static final String ITEM="superbwarfare:parachute";
    private static final Path JAR=Path.of(System.getProperty("flight.curios"));

    @Test public void optInAndExclusions() throws Exception {
        Path file=Files.createTempFile(Path.of("."),"curio-flags",".properties");
        try {
            for (String flags:List.of(Settings.DEFAULTS,"curioKey=true","enabled=false\ncurioKey=true",
                    "enabled=true\ncurioKey=true\nexcludedMods=other, curios",
                    "enabled=true\ncurioKey=true\nexcludedMods=superbwarfare,other")) {
                Files.writeString(file,flags);
                assertFalse(CurioKeyPatch.requested(HotCaches.flags(file)));
            }
            Files.writeString(file,"enabled=true\ncurioKey=true\nexcludedMods=other");
            assertTrue(CurioKeyPatch.requested(HotCaches.flags(file)));
            assertFalse(TextureScan.pinned(file,CurioKeyPatch.JAR));
            assertTrue(TextureScan.pinned(JAR,CurioKeyPatch.JAR));
        } finally { Files.delete(file); }
    }

    private static ClassNode read(int flags) throws Exception {
        var node=new ClassNode();
        try (var jar=new JarFile(JAR.toFile())) {
            new ClassReader(jar.getInputStream(jar.getJarEntry(CurioKeyPatch.OWNER+".class"))).accept(node,flags);
        }
        return node;
    }

    private static byte[] bytes(ClassNode node) {
        var out=new ClassWriter(0);
        node.accept(out);
        return out.toByteArray();
    }

    private static void reject(ClassNode node) {
        byte[] before=bytes(node);
        assertFalse(CurioKeyPatch.apply(node));
        assertArrayEquals(before,bytes(node));
    }

    @Test public void mergedBytecodeMustMatch() throws Exception {
        for (int flags:new int[]{0,ClassReader.EXPAND_FRAMES,ClassReader.SKIP_DEBUG}) {
            var node=read(flags);
            assertTrue(CurioKeyPatch.apply(node));
            var method=node.methods.stream().filter(m -> m.name.equals("itemCacheKey")).findFirst().orElseThrow();
            new Analyzer<>(new BasicVerifier()).analyze(node.name,method);
            reject(node);
        }
        var node=read(0);
        var reducer=node.methods.stream().filter(m -> m.name.equals("lambda$itemCacheKey$3")).findFirst().orElseThrow();
        for (var n:reducer.instructions) if (n instanceof InvokeDynamicInsnNode indy)
            indy.bsmArgs=new Object[]{"\1,\1"};
        reject(node);
        node=read(0);
        var key=node.methods.stream().filter(m -> m.name.equals("itemCacheKey")).findFirst().orElseThrow();
        key.instructions.insert(new InsnNode(Opcodes.NOP));
        reject(node);
        node=read(0);
        node.methods.removeIf(m -> m.name.equals("itemCacheKey"));
        reject(node);
        node=read(0);
        node.name="unexpected";
        reject(node);
    }

    @Test public void formattingAndFallback() {
        BinaryOperator<String> stock=(a,b)->a+"|"+b;
        assertEquals("otherOptional[a|b]",CurioKey.assemble("other",Stream.of("a","b"),stock));
        assertEquals(ITEM+"Optional[a|b]",CurioKey.assemble(ITEM,Stream.of("a","b").parallel(),stock));
        @SuppressWarnings("unchecked")
        var custom=(Stream<String>)java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{Stream.class},(proxy,method,args) -> {
                    assertEquals("reduce",method.getName());
                    assertSame(stock,args[0]);
                    return Optional.of("custom");
                });
        assertEquals(ITEM+"Optional[custom]",CurioKey.assemble(ITEM,custom,stock));
        assertEquals(ITEM+"Optional.empty",CurioKey.assemble(ITEM,Stream.empty(),stock));
        assertEquals(ITEM+"Optional[]",CurioKey.assemble(ITEM,Stream.of(""),stock));
        assertEquals(ITEM+"Optional[雪]🍂]",CurioKey.assemble(ITEM,Stream.of("","雪","]🍂"),stock));
        assertThrows(NullPointerException.class,()->CurioKey.assemble(ITEM,Stream.of((String)null),stock));
        assertEquals(ITEM+"Optional[nullb]",CurioKey.assemble(ITEM,Stream.of(null,"b"),stock));
        var marker=new IllegalStateException("callback");
        var calls=new ArrayList<String>();
        var stream=Stream.of("a","b","c").map(s -> {
            calls.add(s);
            if ("b".equals(s)) throw marker;
            return CurioKey.assemble(ITEM,Stream.of("x","y"),stock);
        });
        assertSame(marker,assertThrows(IllegalStateException.class,()->CurioKey.assemble(ITEM,stream,stock)));
        assertEquals(List.of("a","b"),calls);
        assertEquals(ITEM+"Optional[ax"+ITEM+"Optional[xy]]",CurioKey.assemble(ITEM,
                Stream.of("a","x","b").map(s -> s.equals("b") ? CurioKey.assemble(ITEM,Stream.of("x","y"),stock) : s),stock));
    }
}
