package dev.spiral.opt;

import java.io.File;
import java.net.URL;
import java.nio.file.*;
import java.util.*;
import java.util.jar.JarFile;
import org.junit.Test;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import static org.junit.Assert.*;

public class KitPatchTest {
    @Test public void mtrLookup() throws Exception { verify("MtrClientLookupMixin",2); }
    @Test public void mtrLight() throws Exception { verify("MtrRenderVehiclesMixin",1); }
    @Test public void create() throws Exception { verify("CreateKineticRendererMixin",1); }
    @Test public void irisLabels() throws Exception { verify("IrisPhaseOpt",2); }
    @Test public void irisLists() throws Exception { verify("IrisShadowOpt",0); }
    @Test public void curiosLayer() throws Exception { verify("CuriosLayerOpt",1); }
    @Test public void curiosRegistry() throws Exception { verify("CuriosRendererAccessor",0); }
    @Test public void warfare() throws Exception { verify("SbwClientOpt",2); }
    @Test public void emi() throws Exception { verify("EmiSearchOpt",1); }

    private static void verify(String name,int expectedCalls) throws Exception {
        var hook=KitPatch.HOOKS.get(name);
        var urls=new ArrayList<URL>();
        urls.add(KitPatch.class.getProtectionDomain().getCodeSource().getLocation());
        Path fixture=null;
        for (String part:System.getProperty("flight.verifyClasspath").split(File.pathSeparator)) {
            var path=Path.of(part);
            urls.add(path.toUri().toURL());
            if (path.getParent().equals(Path.of(System.getProperty("kit.roster")))
                    && path.getFileName().toString().toLowerCase(Locale.ROOT).startsWith(hook.mod()+"-")
                    && TextureScan.pinned(path,KitPatch.PINS.get(hook.mod()))) fixture=path;
        }
        assertNotNull(hook.mod(),fixture);
        urls.add(fixture.getParent().resolve("geckolib-neoforge-1.21.1-4.9.6.jar").toUri().toURL());
        // Resolve transitive interface and signature types without initializing mods.
        try (var files=Files.walk(fixture.getParent().getParent().resolve(".cache/jij").toRealPath(),2)) {
            for (var p:files.filter(f -> f.getFileName().toString().matches("(ponder-neoforge-1.0.82|flywheel-neoforge-1.21.1-1.0.6|kotlin-stdlib-2.5.0|Registrate-MC1.21-1.3.0).*jar")).sorted(Comparator.reverseOrder()).toList())
                urls.add(p.toUri().toURL());
        }
        var node=new ClassNode();
        try (var jar=new JarFile(fixture.toFile())) {
            var entry=jar.getJarEntry(hook.owner().replace('.','/')+".class");
            new ClassReader(jar.getInputStream(entry)).accept(node,ClassReader.EXPAND_FRAMES);
        }
        var target=hook.select(node).getFirst();
        var drift=new InsnNode(Opcodes.NOP);
        target.instructions.insert(drift);
        assertFalse(KitPatch.apply(name,node));
        target.instructions.remove(drift);
        assertTrue(KitPatch.apply(name,node));
        if (!name.equals("CuriosRendererAccessor")) assertFalse(KitPatch.apply(name,node));
        if (name.equals("SbwClientOpt")) {
            var prone=hook.select(node).get(0);
            var tick=hook.select(node).get(1);
            var thermal=hook.select(node).get(2);
            assertTrue(firstCall(prone,"isSwimming")<firstCall(prone,"isCrouching"));
            assertTrue(firstCall(prone,"isCrouching")<firstCall(prone,"getLookAngle"));
            assertEquals(2,countCalls(prone,"getBlockState"));
            assertEquals(0,countCalls(tick,"isProne"));
            assertEquals(0,countCalls(thermal,"map"));
        }
        if (name.equals("IrisShadowOpt")) {
            int writes=0;
            for (var n:target.instructions)
                if (n instanceof FieldInsnNode f && f.getOpcode()==Opcodes.PUTSTATIC
                        && f.name.equals("visibleBlockEntities")) writes++;
            assertEquals(2,writes); // fresh list and original teardown
        }
        if (name.equals("CuriosRendererAccessor")) {
            var accessor=new ClassNode();
            try (var in=KitPatchTest.class.getResourceAsStream("mixin/CuriosRendererAccessor.class")) {
                new ClassReader(in).accept(accessor,0);
            }
            var getter=accessor.methods.stream().filter(m -> m.name.equals("opt$getRenderers")).findFirst().orElseThrow();
            assertEquals("()Ljava/util/Map;",getter.desc);
            assertTrue((getter.access & Opcodes.ACC_STATIC)!=0);
            assertTrue(getter.visibleAnnotations.stream().anyMatch(a -> a.desc.endsWith("/Accessor;")
                    && a.values.contains("RENDERERS")));
        }
        try (var loader=new MinimapFboPatchTest.Fixture(urls.toArray(URL[]::new))) {
            int calls=0;
            for (var method:hook.select(node)) {
                new Analyzer<>(new BasicVerifier()).analyze(node.name,method);
                for (var n:method.instructions) {
                    if (n instanceof MethodInsnNode call && call.owner.startsWith("dev/spiral/opt/")) {
                        var helper=loader.loadClass(call.owner.replace('/','.'));
                        assertTrue(call.name+call.desc,Arrays.stream(helper.getDeclaredMethods()).anyMatch(m ->
                                m.getName().equals(call.name) && Type.getMethodDescriptor(m).equals(call.desc)
                                && java.lang.reflect.Modifier.isStatic(m.getModifiers())));
                        calls++;
                    }
                }
            }
            assertEquals(expectedCalls,calls);
            var writer=new ClassWriter(0);
            node.accept(writer);
            assertEquals(hook.owner(),loader.verify(writer.toByteArray()).getName());
        }
    }

    private static int countCalls(MethodNode m,String name) {
        int count=0;
        for (var n:m.instructions) if (n instanceof MethodInsnNode call && call.name.equals(name)) count++;
        return count;
    }

    private static int firstCall(MethodNode m,String name) {
        for (var n:m.instructions) if (n instanceof MethodInsnNode call && call.name.equals(name))
            return m.instructions.indexOf(n);
        throw new AssertionError(name);
    }

    @Test public void switches() throws Exception {
        for (var h:KitPatch.HOOKS.values()) {
            Properties p=new Properties();
            p.load(new java.io.StringReader(Settings.DEFAULTS));
            assertFalse(h.requested(p,h.owner()));
            p.setProperty(h.flag(),"true");
            assertTrue(h.requested(p,h.owner()));
            assertFalse(h.requested(p,"wrong.Target"));
            for (String id:h.dependencies()) {
                p.setProperty("excludedMods","other, "+id);
                assertFalse(h.requested(p,h.owner()));
            }
            p.clear();
            p.setProperty(h.flag(),"true");
            assertFalse(h.requested(p,h.owner()));
        }
    }
}
