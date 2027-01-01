package dev.spiral.opt;

import java.util.*;
import java.util.jar.JarFile;
import org.junit.Test;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.*;
import org.objectweb.asm.tree.*;
import static org.objectweb.asm.Opcodes.*;
import static org.junit.Assert.*;

public class SpriteWalkTest {
    static final String BASE="net/caffeinemc/mods/sodium/client/";
    static final String ROOT=BASE+"render/chunk/";
    static final String LIST=ROOT+"lists/ChunkRenderList", MANAGER=ROOT+"RenderSectionManager";
    static final String ITER=BASE+"util/iterator/", VIEW="dev/spiral/opt/SpriteWalk";
    static final List<Integer> trace=new ArrayList<>();
    static int constructions;
    public static void constructed() { constructions++; }
    public static class Lists extends ArrayList<Object> {}
    public record Sprite(int id) {}
    public interface Marker {
        Marker INSTANCE=s -> trace.add(1000+s.id());
        void markSpriteActive(Sprite s);
    }
    public record Section(int id) {
        public Sprite[] getAnimatedSprites() {
            var s=new Sprite(id);
            return id%7==0 ? null : id%11==0 ? new Sprite[0] : new Sprite[]{s,s,new Sprite(id+1)};
        }
    }
    public static class Region {
        public Section getSection(int i) {
            trace.add(i);
            return i%5==0 ? null : new Section(i);
        }
    }
    static ClassNode read(String name) throws Exception {
        var c=new ClassNode();
        try(var jar=new JarFile(System.getProperty("flight.sodium"))) {
            new ClassReader(jar.getInputStream(jar.getJarEntry(name+".class"))).accept(c,ClassReader.EXPAND_FRAMES);
        }
        return c;
    }
    @Test public void gatesAndMutations() throws Exception {
        var p=new Properties();
        p.load(new java.io.StringReader(Settings.DEFAULTS));
        for (String name:List.of(LIST,MANAGER)) {
            var hook=name.equals(LIST)?SpritePatch.LIST:SpritePatch.MANAGER;
            p.setProperty("excludedMods","");
            p.setProperty("enabled","true");
            assertFalse(hook.requested(p,hook.owner()));
            p.setProperty("spriteWalk","true");
            assertTrue(hook.requested(p,hook.owner()));
            p.setProperty("excludedMods","iris, sodium");
            assertFalse(hook.requested(p,hook.owner()));
            p.setProperty("excludedMods","");
            p.setProperty("enabled","false");
            assertFalse(hook.requested(p,hook.owner()));
            p.remove("spriteWalk");
            var c=read(name);
            hook.select(c).getFirst().instructions.insert(new InsnNode(NOP));
            assertFalse(SpritePatch.apply(c));
            assertFalse(c.interfaces.contains(VIEW));
        }
    }

    // Keep the actual archived iterator, list constructor, getter and tick body.
    // Substitute only the game-facing types and the outer collection.
    static class Fixture extends ClassLoader {
        final Map<String,byte[]> bytes=new HashMap<>();
        Fixture() { super(SpriteWalkTest.class.getClassLoader()); }
        void add(ClassNode c) {
            var w=new ClassWriter(0);
            c.accept(new ClassRemapper(w,new SimpleRemapper(Map.of(
                ROOT+"lists/SortedRenderLists",Type.getInternalName(Lists.class),
                ROOT+"region/RenderRegion",Type.getInternalName(Region.class),
                ROOT+"RenderSection",Type.getInternalName(Section.class),
                "net/minecraft/client/renderer/texture/TextureAtlasSprite",Type.getInternalName(Sprite.class),
                "net/caffeinemc/mods/sodium/api/texture/SpriteUtil",Type.getInternalName(Marker.class)))));
            bytes.put(c.name.replace('/','.'),w.toByteArray());
        }
        protected Class<?> loadClass(String name,boolean resolve) throws ClassNotFoundException {
            byte[] data=bytes.get(name);
            if (data==null) return super.loadClass(name,resolve);
            Class<?> c=findLoadedClass(name);
            if (c==null) c=defineClass(name,data,0,data.length);
            if (resolve) resolveClass(c);
            return c;
        }
        Class<?> type(String name) throws Exception { return loadClass(name.replace('/','.')); }
    }

    static List<Integer> replay(boolean manager,boolean list,boolean subclass) throws Exception {
        var loader=new Fixture();
        var view=new ClassNode();
        new ClassReader(VIEW).accept(view,ClassReader.EXPAND_FRAMES);
        loader.add(view);
        loader.add(read(ITER+"ByteIterator"));
        var iter=read(ITER+"ByteArrayIterator");
        for (var m:iter.methods) if (m.name.equals("<init>"))
            m.instructions.insert(new MethodInsnNode(INVOKESTATIC,Type.getInternalName(SpriteWalkTest.class),"constructed","()V",false));
        loader.add(iter);
        var l=read(LIST);
        l.methods.removeIf(m -> !Set.of("<init>","getRegion","sectionsWithSpritesIterator").contains(m.name));
        if (list) assertTrue(SpritePatch.apply(l));
        loader.add(l);
        var c=read(MANAGER);
        c.interfaces.clear();
        c.superName="java/lang/Object";
        c.fields.removeIf(f -> !f.name.equals("renderLists"));
        c.fields.getFirst().access=ACC_PUBLIC;
        c.methods.removeIf(m -> !m.name.equals("tickVisibleRenders"));
        if (manager) assertTrue(SpritePatch.apply(c));
        var init=c.visitMethod(ACC_PUBLIC,"<init>","()V",null,null);
        init.visitCode();
        init.visitVarInsn(ALOAD,0);
        init.visitMethodInsn(INVOKESPECIAL,c.superName,"<init>","()V",false);
        init.visitInsn(RETURN);
        init.visitMaxs(1,1);
        init.visitEnd();
        loader.add(c);
        var base=loader.type(LIST);
        var type=base;
        if (subclass) {
            var sub=new ClassNode();
            sub.visit(V21,ACC_PUBLIC,LIST+"Override",null,LIST,null);
            var ctor=sub.visitMethod(ACC_PUBLIC,"<init>","(L"+ROOT+"region/RenderRegion;)V",null,null);
            ctor.visitCode();
            ctor.visitVarInsn(ALOAD,0);
            ctor.visitVarInsn(ALOAD,1);
            ctor.visitMethodInsn(INVOKESPECIAL,LIST,"<init>","(L"+ROOT+"region/RenderRegion;)V",false);
            ctor.visitInsn(RETURN);
            ctor.visitMaxs(2,2);
            ctor.visitEnd();
            var override=sub.visitMethod(ACC_PUBLIC,"sectionsWithSpritesIterator","()L"+ITER+"ByteIterator;",null,null);
            override.visitCode();
            override.visitInsn(ACONST_NULL);
            override.visitInsn(ARETURN);
            override.visitMaxs(1,1);
            override.visitEnd();
            loader.add(sub);
            type=loader.type(sub.name);
        }
        var receiver=loader.type(MANAGER).getConstructor().newInstance();
        var lists=new Lists();
        receiver.getClass().getField("renderLists").set(receiver,lists);
        var count=base.getDeclaredField("sectionsWithSpritesCount");
        var data=base.getDeclaredField("sectionsWithSprites");
        count.setAccessible(true);
        data.setAccessible(true);
        for (int size=0;size<=256;size++) {
            var obj=type.getConstructor(Region.class).newInstance(new Region());
            count.setInt(obj,size);
            byte[] ids=(byte[])data.get(obj);
            for (int i=0;i<size;i++) ids[i]=(byte)(size-i-1);
            if (size==2) ids[0]=ids[1]=43;
            lists.add(obj);
        }
        constructions=0;
        trace.clear();
        receiver.getClass().getMethod("tickVisibleRenders").invoke(receiver);
        assertEquals(subclass || manager && list ? 0 : 256,constructions);
        return List.copyOf(trace);
    }

    @Test public void archivedLoopAndFallbacks() throws Exception {
        var stock=replay(false,false,false);
        assertTrue(stock.contains(255));
        assertEquals(List.of(0,43,1043,1043,1044,43,1043,1043,1044),stock.subList(0,9));
        assertEquals(stock,replay(true,true,false));
        assertEquals(stock,replay(true,false,false));
        assertEquals(stock,replay(false,true,false));
        assertTrue(replay(true,true,true).isEmpty());
    }
}
