package dev.spiral.opt;

import java.nio.file.*;
import java.util.*;
import java.util.jar.JarFile;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/** Invoke the packaged plugin on raw archived classes, without booting the game. */
public class KitBinding {
    public static void main(String[] args) throws Exception {
        boolean enabled=Boolean.parseBoolean(args[0]);
        var plugin=new Adapters();
        tailBindings(plugin, enabled, args);
        if (!Adapters.flag("enabled") || !Adapters.flag("frameVisibility")
                || Adapters.flag("frameGeneration")!=enabled) throw new AssertionError("wrong properties");
        for (var entry:KitPatch.HOOKS.entrySet()) {
            var hook=entry.getValue();
            if (Adapters.flag(hook.flag())!=enabled) throw new AssertionError(hook.flag());
            var node=new ClassNode();
            try (var files=Files.list(Path.of(args[1]))) {
                Path path=files.filter(f -> f.getFileName().toString().toLowerCase(Locale.ROOT).startsWith(hook.mod()+"-"))
                        .filter(f -> TextureScan.pinned(f,KitPatch.PINS.get(hook.mod()))).findFirst().orElseThrow();
                try (var jar=new JarFile(path.toFile())) {
                    var file=jar.getJarEntry(hook.owner().replace('.','/')+".class");
                    new ClassReader(jar.getInputStream(file)).accept(node,ClassReader.EXPAND_FRAMES);
                }
            }
            var methods=hook.select(node).toArray(MethodNode[]::new);
            if (!hook.hash().equals(CurioKeyPatch.fingerprint(methods))) throw new AssertionError(entry.getKey());
            String marker="dev.spiral.opt.mixin."+entry.getKey();
            if (entry.getKey().equals("IrisShadowOpt"))
                lifecycle(plugin,node,marker,methods[0],"readyUp",enabled);
            else plugin.postApply(hook.owner(),node,marker,null);
            boolean changed=!hook.hash().equals(CurioKeyPatch.fingerprint(methods));
            if (changed!=(enabled && !entry.getKey().equals("CuriosRendererAccessor")))
                throw new AssertionError(entry.getKey());
        }
        if (Adapters.flag("spriteWalk")!=enabled || !TextureScan.pinned(Path.of(args[3]),
                "a65961b7aba6bb67af3fb3c0c9055f5bbcd77f84a9a6105ece7b6f34be557db1"))
            throw new AssertionError("Sodium configuration or fixture");
        if (enabled) spriteComposition(plugin, args[3]);
        try (var jar=new JarFile(args[3])) {
            for (var hook:List.of(SpritePatch.MANAGER,SpritePatch.LIST)) {
                var node=new ClassNode();
                new ClassReader(jar.getInputStream(jar.getJarEntry(hook.owner().replace('.','/')+".class")))
                    .accept(node,ClassReader.EXPAND_FRAMES);
                plugin.postApply(hook.owner(),node,"dev.spiral.opt.mixin.SpriteLists",null);
                boolean changed=hook==SpritePatch.LIST ? node.interfaces.contains("dev/spiral/opt/SpriteWalk")
                    : !hook.hash().equals(CurioKeyPatch.fingerprint(hook.select(node).getFirst()));
                if (changed!=enabled) throw new AssertionError(hook.owner());
            }
        }
        String marker="dev.spiral.opt.mixin.SkySampler";
        if (plugin.shouldApplyMixin(SkyPatch.TARGET,marker)!=enabled
                || plugin.shouldApplyMixin("net.minecraft.client.renderer.FogRenderer",marker)
                || plugin.shouldApplyMixin("net.minecraft.world.level.biome.BiomeManager",
                    "dev.spiral.opt.mixin.BiomeCorners")!=enabled) throw new AssertionError("Kit C gates");
        var client=new ClassNode();
        try (var jar=new JarFile(args[2])) {
            new ClassReader(jar.getInputStream(jar.getJarEntry(SkyPatch.TARGET.replace('.','/')+".class")))
                .accept(client,ClassReader.EXPAND_FRAMES);
        }
        var sky=client.methods.stream().filter(m->m.name.equals("getSkyColor")).findFirst().orElseThrow();
        lifecycle(plugin,client,marker,sky,null,enabled);
        int samples=0;
        for (var method:client.methods) for (var n:method.instructions)
            if (n instanceof MethodInsnNode call && call.owner.equals("dev/spiral/opt/CubicSamplerFast")
                    && call.name.equals("sky")) samples++;
        if (samples!=(enabled ? 1 : 0)) throw new AssertionError("sky sampling");
        var redirect=new ClassNode();
        try (var in=KitBinding.class.getResourceAsStream("mixin/FlywheelVisibility.class")) {
            new ClassReader(in).accept(redirect,0);
        }
        plugin.postApply("dev.engine_room.flywheel.impl.visualization.VisualizationManagerImpl$LateInit",
                redirect,"dev.spiral.opt.mixin.FlywheelVisibility",null);
        int hits=0;
        for (var m:redirect.methods) for (var n:m.instructions)
            if (n instanceof MethodInsnNode call && call.owner.equals("dev/spiral/opt/FrameVisibility")
                    && call.name.equals(enabled ? "numbered" : "translated")) hits++;
        if (hits!=1) throw new AssertionError("Flywheel redirect");
        System.out.println("Kit postApply enabled="+enabled+" passed");
    }

    // Model the applicator's intervening injection without loading a game.
    private static void lifecycle(Adapters plugin, ClassNode node, String marker,
                                  MethodNode method, String invoke, boolean enabled) throws Exception {
        String owner=node.name.replace('/','.');
        String raw=CurioKeyPatch.fingerprint(method);
        plugin.preApply(owner,node,marker,null);
        String before=CurioKeyPatch.fingerprint(method);
        if (raw.equals(before)==enabled) throw new AssertionError("preApply "+marker);
        var site=Arrays.stream(method.instructions.toArray()).filter(n -> invoke==null
            ? n.getOpcode()==Opcodes.ARETURN
            : n instanceof MethodInsnNode call && invoke.equals(call.name)).findFirst().orElseThrow();
        if (invoke!=null && Arrays.stream(method.instructions.toArray()).noneMatch(n ->
                n instanceof MethodInsnNode call && call.name.equals("endBatch")))
            throw new AssertionError("ImmediatelyFast injection site");
        var edit=new InsnNode(Opcodes.NOP);
        method.instructions.insertBefore(site,edit);
        String injected=CurioKeyPatch.fingerprint(method);
        plugin.postApply(owner,node,marker,null);
        if (!injected.equals(CurioKeyPatch.fingerprint(method))) throw new AssertionError(marker);
        method.instructions.remove(edit);
    }

    private static void spriteComposition(Adapters plugin, String sodium) throws Exception {
        String target = SpritePatch.MANAGER.owner();
        String sprite = "dev.spiral.opt.mixin.SpriteLists", tail = "dev.spiral.opt.mixin.TailHooks";
        try (var jar = new JarFile(sodium)) {
            for (boolean spriteFirst : List.of(false, true)) for (boolean changed : List.of(false, true)) {
                var c = new ClassNode();
                new ClassReader(jar.getInputStream(jar.getJarEntry(target.replace('.', '/')+".class")))
                        .accept(c, ClassReader.EXPAND_FRAMES);
                var m = SpritePatch.MANAGER.select(c).getFirst();
                String first = spriteFirst ? sprite : tail, last = spriteFirst ? tail : sprite;
                plugin.preApply(target,c,first,null);
                plugin.preApply(target,c,last,null);
                if (changed) m.instructions.insert(new InsnNode(Opcodes.NOP));
                plugin.postApply(target,c,first,null);
                plugin.postApply(target,c,last,null);
                var calls = new ArrayList<String>();
                for (var n : m.instructions) if (n instanceof MethodInsnNode call &&
                        (call.owner.equals(TailPatch.RUNTIME) || call.owner.equals("dev/spiral/opt/SpriteWalk")))
                    calls.add(call.name);
                var expected = new ArrayList<>(List.of("enter","exitTo","exitTo"));
                if (!changed) expected.add(1,"tick");
                if (!calls.equals(expected)) throw new AssertionError("sprite composition " + calls);
                new org.objectweb.asm.tree.analysis.Analyzer<>(new org.objectweb.asm.tree.analysis.BasicVerifier())
                        .analyze(c.name,m);
            }
        }
        System.out.println("Sprite + tail both orders and changed-method refusals passed");
    }

    private static void tailBindings(Adapters plugin, boolean enabled, String[] args) throws Exception {
        String marker = "dev.spiral.opt.mixin.TailHooks";
        if (Adapters.flag("tailPhaseProbe") != enabled ||
                plugin.shouldApplyMixin("net.minecraft.client.Minecraft", "dev.spiral.opt.mixin.SpikeFrames"))
            throw new AssertionError("probe precedence");
        Path mods = Path.of(args[1]), libs = Path.of(args[4]);
        var archives = List.of(libs.resolve("net/neoforged/neoforge/21.1.269/neoforge-21.1.269-universal.jar"), Path.of(args[2]), Path.of(args[3]),
                libs.resolve("net/minecraft/client/1.21.1-20240808.144430/client-1.21.1-20240808.144430-srg.jar"),
                mods.resolve("xaeroworldmap-neoforge-1.21.1-1.47.0.jar"),
                mods.resolve("xaerominimap-neoforge-1.21.1-26.6.0.jar"),
                mods.resolveSibling(".cache/jij/c0a3ee1ac776a8fa1a2cde78722964265fd7bc51bb2d166d46b09765f9c9211d/veil-neoforge-1.21.1-4.6.0.jar"));
        var hashes = List.of(
                "a7414b8a50c3c6890a21794010a2154af15d6f89eab292a79f2966ce8c418c75",
                "d6a608be5639e3b630d3de9adc4cdb4c41c9ccbc793086731c4efdcd2d4927c8",
                "a65961b7aba6bb67af3fb3c0c9055f5bbcd77f84a9a6105ece7b6f34be557db1",
                "7ea8beb87964012a5af4e272ee247afeda6d5cbd7583d2e832f639fa7af68c42",
                "6a42b6f01bd96b496e5fcc07d4541bad1a699d9ec8ad58ad40d5dcfe23a7d4c7",
                "d3398221b2262abfe2d394b588122e5b3fd2e4d8c4bf66a5fd357352fcf51b2e",
                "c0a3ee1ac776a8fa1a2cde78722964265fd7bc51bb2d166d46b09765f9c9211d");
        var classes = new HashMap<String,ClassNode>();
        for (int i=0; i<archives.size(); i++) {
            if (!TextureScan.pinned(archives.get(i),hashes.get(i))) throw new AssertionError(archives.get(i));
            try (var jar = new JarFile(archives.get(i).toFile())) {
                for (var s : TailPatch.SITES) {
                    var file = jar.getJarEntry(s.owner()+".class");
                    if (file == null || classes.containsKey(s.owner())) continue;
                    var c = new ClassNode();
                    new ClassReader(jar.getInputStream(file)).accept(c,ClassReader.EXPAND_FRAMES);
                    classes.put(c.name,c);
                }
            }
        }
        var seen = new BitSet();
        for (var c : classes.values()) {
            String target = c.name.replace('/','.');
            if (plugin.shouldApplyMixin(target,marker) != enabled) throw new AssertionError(target);
            var methods = new LinkedHashMap<TailPatch.Site, MethodNode>();
            for (var s : TailPatch.SITES) if (s.owner().equals(c.name)) {
                var m = c.methods.stream().filter(x -> x.name.equals(s.name()) && x.desc.equals(s.desc())).findFirst().orElseThrow();
                if (!CurioKeyPatch.fingerprint(m).equals(s.hash())) throw new AssertionError(s);
                methods.put(s,m);
            }
            if (enabled && c.name.equals("net/minecraft/client/Minecraft")) {
                var m = methods.values().iterator().next();
                var edit = new InsnNode(Opcodes.NOP);
                m.instructions.insert(edit);
                String changed = CurioKeyPatch.fingerprint(m);
                plugin.preApply(target,c,marker,null);
                plugin.postApply(target,c,marker,null);
                if (!changed.equals(CurioKeyPatch.fingerprint(m))) throw new AssertionError("changed original");
                m.instructions.remove(edit);
            }
            plugin.preApply(target,c,marker,null);
            var edits = new HashMap<MethodNode,InsnNode>();
            for (var m : methods.values()) {
                var edit = new InsnNode(Opcodes.NOP);
                m.instructions.insert(edit);
                edits.put(m,edit);
            }
            plugin.postApply(target,c,marker,null);
            for (var entry : methods.entrySet()) {
                var s = entry.getKey();
                var m = entry.getValue();
                if (!m.instructions.contains(edits.get(m))) throw new AssertionError("lost injection");
                m.instructions.remove(edits.get(m));
                if (CurioKeyPatch.fingerprint(m).equals(s.hash()) == enabled) throw new AssertionError(s);
                var calls = new ArrayList<String>();
                for (var n : m.instructions) if (n instanceof MethodInsnNode call && call.owner.equals(TailPatch.RUNTIME))
                    calls.add(call.name);
                String first = switch (s.id()) { case 12 -> "swap"; case TailPatch.FRAME -> "begin"; case TailPatch.CLOSE -> "close"; default -> "enter"; };
                if (enabled && (!first.equals(calls.getFirst()) ||
                        first.equals("enter") && !calls.contains("exitTo") ||
                        first.equals("begin") && !calls.contains("end"))) throw new AssertionError(s);
                new org.objectweb.asm.tree.analysis.Analyzer<>(new org.objectweb.asm.tree.analysis.BasicVerifier())
                        .analyze(c.name,m);
                seen.set(s.id());
            }
        }
        if (seen.cardinality()!=28) throw new AssertionError(seen);
        System.out.println("Tail preApply/postApply enabled="+enabled+" verified 26 sites + runTick/close");
    }
}
