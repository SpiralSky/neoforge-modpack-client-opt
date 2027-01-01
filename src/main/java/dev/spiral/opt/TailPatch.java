package dev.spiral.opt;

import java.util.*;
import org.objectweb.asm.tree.*;
import static org.objectweb.asm.Opcodes.*;

/** Pin before injections. Wrap the same MethodNode after pacing and sprite edits. */
final class TailPatch {
    static final String RUNTIME = "dev/spiral/opt/TailRuntime";
    static final int FRAME = 26, CLOSE = 27;
    record Site(int id, String owner, String name, String desc, String hash) {}
    static final List<Site> SITES = List.of(
        new Site(0, "xaero/map/MapWriter", "onRender",
                "(Lxaero/map/biome/BiomeColorCalculator;Lxaero/map/region/OverlayManager;)V",
                "e74495cb9f1f2f32be22e557a9f17190c397952fbb043bd869d3ddb1a0ec35c3"),
        new Site(1, "xaero/common/minimap/write/MinimapWriter", "onRender",
                "()V",
                "627bcc4da3d85f9bdd4ac0f96fde87bdbe8c2959aa15d6ba57762a2f4874ff07"),
        new Site(2, "xaero/map/MapProcessor", "onRenderProcess",
                "(Lnet/minecraft/client/Minecraft;)V",
                "a1ebbab18b4976398b66b81d45d54faf97b2f491c4568c233a290c69072beb7b"),
        new Site(3, "net/caffeinemc/mods/sodium/client/render/chunk/RenderSectionManager", "updateChunks",
                "(Z)V",
                "64c3df00b226d4b2f98be43f0ec0129551294933ec58b127092912665a092358"),
        new Site(4, "net/minecraft/client/Minecraft", "tick",
                "()V",
                "3a2855a3dbd586c3a444e6ce216aa43414fe75a947acef3c728e14bdc3ec0588"),
        new Site(5, "net/minecraft/client/renderer/GameRenderer", "render",
                "(Lnet/minecraft/client/DeltaTracker;Z)V",
                "6379de03ae5763425a0fe64a0f4104d6114875d6611fc2402fa4b479ff821e2a"),
        new Site(6, "net/minecraft/client/renderer/LevelRenderer", "renderLevel",
                "(Lnet/minecraft/client/DeltaTracker;ZLnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/GameRenderer;Lnet/minecraft/client/renderer/LightTexture;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;)V",
                "81b4c5d2f00c53d4c785d0e20730e1a7f5e586cda37dc5fb6f17aef05229a909"),
        new Site(7, "net/caffeinemc/mods/sodium/client/render/SodiumWorldRenderer", "drawChunkLayer",
                "(Lnet/minecraft/client/renderer/RenderType;Lnet/caffeinemc/mods/sodium/client/render/chunk/ChunkRenderMatrices;DDD)V",
                "e1fcacdb34ff231bf437f2ac8000b0f9b5ff1ff80e2a209f0bb81d7ac11fc2c5"),
        new Site(8, "foundry/veil/forge/impl/ForgeRenderTypeStageHandler", "onRenderLevelStageEnd",
                "(Lnet/neoforged/neoforge/client/event/RenderLevelStageEvent;)V",
                "5c64a9cc5ec3b60536fae1ff31c95e63385c64cf45c0240e86ce6f63994da7e1"),
        new Site(9, "foundry/veil/api/client/render/shader/ShaderManager", "getShader",
                "(Lnet/minecraft/resources/ResourceLocation;)Lfoundry/veil/api/client/render/shader/program/ShaderProgram;",
                "a14b052137eeccf4788f41d772231a4e1fbdaaee960071fbaa8aedfcec47c0ca"),
        new Site(10, "net/minecraft/client/multiplayer/ClientPacketListener", "getPlayerInfo",
                "(Ljava/util/UUID;)Lnet/minecraft/client/multiplayer/PlayerInfo;",
                "e709c389a91e9628b0f3aa79b9609186063127cc0f30752ea80baef849b17805"),
        new Site(11, "net/minecraft/core/MappedRegistry", "containsKey",
                "(Lnet/minecraft/resources/ResourceLocation;)Z",
                "54fda3191183ef6363cf9409fe1f3a260eb4db634001e9eb5711835580a6a5f7"),
        new Site(12, "com/mojang/blaze3d/systems/RenderSystem", "flipFrame",
                "(J)V",
                "83b776953c43e64cd686cb99af55d472a3cba5ac5532bc96475e7f4553df1269"),
        new Site(13, "net/caffeinemc/mods/sodium/client/render/chunk/RenderSectionManager", "tickVisibleRenders",
                "()V",
                "8ec50ffa522d4f60a0776f3fbab7bdccb0e9ac3674089b9c66f1681825e8f27b"),
        new Site(14, "net/minecraft/client/renderer/GameRenderer", "renderLevel",
                "(Lnet/minecraft/client/DeltaTracker;)V",
                "53a0c0cf8d6cbbea93ca5734c0bd372c265029f67c0829f0c65ee32dfa2ee4eb"),
        new Site(15, "net/minecraft/client/renderer/GameRenderer", "renderItemInHand",
                "(Lnet/minecraft/client/Camera;FLorg/joml/Matrix4f;)V",
                "e37c968877465597be018029123ac7e900ccc9e239eeb75b30e60e77bf03a164"),
        new Site(16, "net/minecraft/client/gui/Gui", "render",
                "(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/DeltaTracker;)V",
                "3e519dfa1276d4d50b17543d8e267b743ad3c4b2e308c03c43cb51c01bab7a3a"),
        new Site(17, "net/caffeinemc/mods/sodium/client/render/SodiumWorldRenderer", "setupTerrain",
                "(Lnet/minecraft/client/Camera;Lnet/caffeinemc/mods/sodium/client/render/viewport/Viewport;ZZ)V",
                "74ddf2ceb1e68314d4f13f229fbc9e9b77d3891ad76bf0ab5a68fb6f6b572675"),
        new Site(18, "net/minecraft/client/renderer/entity/EntityRenderDispatcher", "shouldRender",
                "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/client/renderer/culling/Frustum;DDD)Z",
                "05b6f81a65da5d91112ab39ef3fe1b55ea376853d2b65a8c824ca575c6e1e894"),
        new Site(19, "net/minecraft/client/renderer/LevelRenderer", "renderEntity",
                "(Lnet/minecraft/world/entity/Entity;DDDFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V",
                "02afabd07c2fcdb206eded4178caec6b8e4fd8777b74d5bc6f4eda6d2058429b"),
        new Site(20, "net/caffeinemc/mods/sodium/client/render/SodiumWorldRenderer", "renderBlockEntities",
                "(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/RenderBuffers;Lit/unimi/dsi/fastutil/longs/Long2ObjectMap;Lnet/minecraft/client/Camera;FLcom/llamalad7/mixinextras/sugar/ref/LocalBooleanRef;)V",
                "73d209e8e3aa126399397b26cbeded5f21b7fb38730ade1ed55c431a73d5cd96"),
        new Site(21, "net/minecraft/client/particle/ParticleEngine", "render",
                "(Lnet/minecraft/client/renderer/LightTexture;Lnet/minecraft/client/Camera;FLnet/minecraft/client/renderer/culling/Frustum;Ljava/util/function/Predicate;)V",
                "ba71176e5afe8eb65c198ec01d7e1072ac7857a593aef5d9abd03d4c1453bb41"),
        new Site(22, "net/minecraft/client/renderer/LevelRenderer", "renderSky",
                "(Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;FLnet/minecraft/client/Camera;ZLjava/lang/Runnable;)V",
                "1431738274dc503d8b878db11e908c662267e7caeaf611fad04afdb848f28f43"),
        new Site(23, "net/minecraft/client/renderer/LevelRenderer", "renderClouds",
                "(Lcom/mojang/blaze3d/vertex/PoseStack;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;FDDD)V",
                "8aab91e299bc9803d42b081b086399a9f67c9d53145c6e8b68a1f66538957a5a"),
        new Site(24, "net/minecraft/client/renderer/LevelRenderer", "renderSnowAndRain",
                "(Lnet/minecraft/client/renderer/LightTexture;FDDD)V",
                "065d7f9d556f9aeba0922e9a7119982140216526a12f6932091dc1f49dcca76c"),
        new Site(25, "net/neoforged/neoforge/client/ClientHooks", "dispatchRenderStage",
                "(Lnet/neoforged/neoforge/client/event/RenderLevelStageEvent$Stage;Lnet/minecraft/client/renderer/LevelRenderer;Lcom/mojang/blaze3d/vertex/PoseStack;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;ILnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/culling/Frustum;)V",
                "c363b17f6e18fa13e7ba7c5c3c1c9d09dac0ac70a82c894ee0beda84f05ef664"),
        new Site(FRAME, "net/minecraft/client/Minecraft", "runTick",
                "(Z)V",
                "751ac71488a12c606bfb3f197509829e95466121f315bb8389bac5fc1a9381ab"),
        new Site(CLOSE, "net/minecraft/client/Minecraft", "close",
                "()V",
                "e9f6f20b72ab5c4f22e1636950b00f45992843f33bc7a965eeb49c6df0689691"));

    // The launcher's access transformer promotes this method before any Mixin callbacks.
    private static final String PUBLIC_RENDER_ENTITY =
            "d599cf8ae51cd155ef869a431cec0a99ad171b4bbf63f0e89d92bd6ea98e400a";

    private final Map<ClassNode, Map<MethodNode, Integer>> pending = new IdentityHashMap<>();

    // Mixin runs all preApply callbacks first. Only defer if the pinned
    // SpriteLists mixin actually participates, never just because of a flag.
    private final Set<ClassNode> awaitingSprite = Collections.newSetFromMap(new IdentityHashMap<>());

    synchronized void expectSprite(ClassNode node) { awaitingSprite.add(node); }

    synchronized void spriteFinished(ClassNode node) {
        if (awaitingSprite.remove(node)) apply(node);
    }

    static boolean targets(String name) {
        return SITES.stream().anyMatch(s -> s.owner.equals(name.replace('.', '/')));
    }

    synchronized void pin(ClassNode node) {
        var selected = new IdentityHashMap<MethodNode, Integer>();
        for (var s : SITES) {
            if (!node.name.equals(s.owner)) continue;
            var methods = node.methods.stream().filter(m -> m.name.equals(s.name) && m.desc.equals(s.desc)).toList();
            try {
                if (methods.size() == 1) {
                    var method = methods.getFirst();
                    String hash = CurioKeyPatch.fingerprint(method);
                    if (s.hash.equals(hash) || s.id == 19 && PUBLIC_RENDER_ENTITY.equals(hash)) {
                        selected.put(method, s.id);
                        continue;
                    }
                }
            } catch (java.security.NoSuchAlgorithmException | RuntimeException invalid) {
                // Fail closed on unknown bytecode.
            }
            System.err.println("OPT skipped changed TailHooks " + node.name + "." + s.name);
            return;
        }
        pending.put(node, selected);
    }

    synchronized void apply(ClassNode node) {
        if (awaitingSprite.contains(node)) return;
        var selected = pending.remove(node);
        if (selected == null || !node.methods.containsAll(selected.keySet())) return;
        selected.forEach((m, id) -> {
            if (id == CLOSE) m.instructions.insert(call(RUNTIME, "close", "()V"));
            else if (id == 12) {
                for (var n : m.instructions) if (n instanceof MethodInsnNode c && c.getOpcode() == INVOKESTATIC
                        && c.owner.equals("org/lwjgl/glfw/GLFW") && c.name.equals("glfwSwapBuffers")
                        && c.desc.equals("(J)V")) {
                    m.instructions.set(c, call(RUNTIME, "swap", "(J)V"));
                    return;
                }
                System.err.println("OPT skipped changed swap call");
            } else wrap(m, RUNTIME, id);
        });
    }

    private static MethodInsnNode call(String owner, String name, String desc) {
        return new MethodInsnNode(INVOKESTATIC, owner, name, desc, false);
    }

    private static InsnList finish(String owner, int slot) {
        var end = new InsnList();
        if (slot < 0) end.add(call(owner, "end", "()V"));
        else {
            end.add(new VarInsnNode(ILOAD, slot));
            end.add(call(owner, "exitTo", "(I)V"));
        }
        return end;
    }

    // Mixin recomputes frames. Last handler preserves local catches and also
    // unwinds exceptions propagated by callees without an explicit ATHROW.
    static void wrap(MethodNode m, String owner, int site) {
        int slot = site == FRAME ? -1 : m.maxLocals++;
        var start = new LabelNode();
        var handler = new LabelNode();
        var begin = new InsnList();
        if (slot < 0) begin.add(call(owner, "begin", "()V"));
        else {
            begin.add(new IntInsnNode(BIPUSH, site));
            begin.add(call(owner, "enter", "(I)I"));
            begin.add(new VarInsnNode(ISTORE, slot));
        }
        begin.add(start);
        m.instructions.insert(begin);
        for (var n : m.instructions.toArray())
            if (n.getOpcode() >= IRETURN && n.getOpcode() <= RETURN)
                m.instructions.insertBefore(n, finish(owner, slot));
        m.instructions.add(handler);
        m.instructions.add(finish(owner, slot));
        m.instructions.add(new InsnNode(ATHROW));
        m.tryCatchBlocks.add(new TryCatchBlockNode(start, handler, handler, null));
        m.maxStack = Math.max(2, m.maxStack + 1);
    }
}
